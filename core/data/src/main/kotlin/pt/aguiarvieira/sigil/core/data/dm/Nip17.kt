package pt.aguiarvieira.sigil.core.data.dm

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

/** A NIP-17 message opened from its gift wrap: who sent it, to whom, and what it says. */
data class OpenedMessage(
    val id: String,
    val sender: String,
    val recipients: Set<String>,
    val createdAt: Long,
    val content: String,
    val replyTo: String?,
    /** [Nip17.KIND_MESSAGE] (text), [Nip17.KIND_FILE] (an encrypted file) or [Nip17.KIND_REACTION]. */
    val kind: Int = Nip17.KIND_MESSAGE,
    val tags: List<List<String>> = emptyList(),
)

/** A message ready to send: the opened form (for the local copy) and one gift wrap per participant. */
data class OutgoingMessage(
    val message: OpenedMessage,
    val wraps: List<Pair<String, Event>>,
)

/** What a kind-15 message says about its encrypted file. */
class FileMessage(
    val url: String,
    val mime: String,
    val sha256: String,
    val originalSha256: String,
    val size: Long,
    val width: Int?,
    val height: Int?,
    val blurhash: String?,
    val key: ByteArray,
    val nonce: ByteArray,
)

/** Thrown when a gift wrap opens but its contents aren't a valid NIP-17 message. */
class NotAMessageException(
    reason: String,
) : IllegalStateException(reason)

/**
 * NIP-17 over NIP-59: a kind-14 rumor, sealed (kind 13, signed by the sender, encrypted to one
 * recipient) and gift-wrapped (kind 1059, a throwaway key) once per participant, the sender included.
 */
object Nip17 {
    const val KIND_MESSAGE = 14
    const val KIND_FILE = 15
    const val KIND_REACTION = 7
    private val OPENED_KINDS = setOf(KIND_MESSAGE, KIND_FILE, KIND_REACTION)
    const val KIND_GIFT_WRAP = 1059
    const val KIND_DM_RELAYS = 10050

    /** A conversation's key from [me]'s side: the other participants, sorted, or [me] for notes to self. */
    fun room(
        me: String,
        participants: Set<String>,
    ): String = (participants - me).sorted().joinToString(",").ifEmpty { me }

    /** The participants of a [room] key, [me] included. */
    fun participants(
        me: String,
        room: String,
    ): Set<String> = room.split(',').filter { it.isNotEmpty() }.toSet() + me

    /**
     * Opens [wrap] with [signer] (two decryptions). Throws on anything that isn't a message to us,
     * including a rumor that claims an author other than the seal's signer (an impersonation).
     */
    suspend fun open(
        wrap: Event,
        signer: NostrSigner,
    ): OpenedMessage {
        val gift = need(wrap as? GiftWrapEvent, "not a gift wrap")
        val seal = need(gift.unwrapThrowing(signer) as? SealEvent, "no seal inside")
        need(seal.takeIf { it.verify() }, "seal signature is invalid")
        val rumor = seal.unsealRumorThrowing(signer)
        need(rumor.takeIf { it.pubKey == null || it.pubKey == seal.pubKey }, "rumor author isn't the sealer")
        val event = need(seal.unsealed(rumor).takeIf { it.kind in OPENED_KINDS }, "not a chat message")
        return opened(event)
    }

    private fun <T : Any> need(
        value: T?,
        reason: String,
    ): T = value ?: throw NotAMessageException(reason)

    /** Builds [content] from [signer] to [to] (other participants), replying to [replyTo] if given. */
    suspend fun compose(
        content: String,
        to: Set<String>,
        signer: NostrSigner,
        replyTo: String? = null,
    ): OutgoingMessage {
        val template =
            ChatMessageEvent.build(content, to.map { PTag(it) }) {
                if (replyTo != null) add(arrayOf("e", replyTo))
            }
        val result = NIP17Factory().createMessageNIP17(template, signer)
        val wraps = result.wraps.mapNotNull { wrap -> wrap.recipientPubKey()?.let { it to wrap } }
        return OutgoingMessage(opened(result.msg), wraps)
    }

    /** An encrypted file [upload] to [to], as a kind-15 message. */
    suspend fun composeFile(
        upload: FileMessage,
        to: Set<String>,
        signer: NostrSigner,
    ): OutgoingMessage {
        val tags =
            buildList {
                to.forEach { add(listOf("p", it)) }
                add(listOf("file-type", upload.mime))
                add(listOf("encryption-algorithm", FileCipher.ALGORITHM))
                add(listOf("decryption-key", FileCipher.hex(upload.key)))
                add(listOf("decryption-nonce", FileCipher.hex(upload.nonce)))
                add(listOf("x", upload.sha256))
                add(listOf("ox", upload.originalSha256))
                add(listOf("size", upload.size.toString()))
                if (upload.width != null &&
                    upload.height != null
                ) {
                    add(listOf("dim", "${upload.width}x${upload.height}"))
                }
                upload.blurhash?.let { add(listOf("blurhash", it)) }
            }
        return wrap(KIND_FILE, upload.url, tags, to, signer)
    }

    /** A reaction ([emoji]) to the message [targetId] by [targetAuthor], sent to [to]. */
    suspend fun composeReaction(
        emoji: String,
        targetId: String,
        targetAuthor: String,
        targetKind: Int,
        to: Set<String>,
        signer: NostrSigner,
    ): OutgoingMessage {
        val tags =
            listOf(listOf("e", targetId), listOf("p", targetAuthor), listOf("k", targetKind.toString())) +
                (to - targetAuthor).map { listOf("p", it) }
        return wrap(KIND_REACTION, emoji, tags, to, signer)
    }

    /** Signs a rumor and gift-wraps it once per participant, the sender included. */
    private suspend fun wrap(
        kind: Int,
        content: String,
        tags: List<List<String>>,
        to: Set<String>,
        signer: NostrSigner,
    ): OutgoingMessage {
        val rumor =
            signer.sign<Event>(
                System.currentTimeMillis() / MILLIS,
                kind,
                tags.map { it.toTypedArray() }.toTypedArray(),
                content,
            )
        val factory = NIP17Factory()
        val seals = factory.createSeals(rumor, to + signer.pubKey, signer)
        val wraps = seals.seals.map { it.recipient to factory.wrapSeal(it, seals.expirationDelta) }
        return OutgoingMessage(opened(rumor), wraps)
    }

    private const val MILLIS = 1000L

    private fun opened(event: Event): OpenedMessage =
        OpenedMessage(
            id = event.id,
            sender = event.pubKey,
            recipients =
                event.tags
                    .filter { it.size > 1 && it[0] == "p" }
                    .map { it[1] }
                    .toSet(),
            createdAt = event.createdAt,
            content = event.content,
            replyTo = event.tags.firstOrNull { it.size > 1 && it[0] == "e" }?.get(1),
            kind = event.kind,
            tags = event.tags.map { it.toList() },
        )
}
