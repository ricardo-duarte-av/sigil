package pt.aguiarvieira.sigil.core.data.dm

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import pt.aguiarvieira.sigil.core.database.RelayListEntity
import pt.aguiarvieira.sigil.core.nostr.RelayUrl

/**
 * NIP-04 direct messages (kind 4), from clients that don't speak NIP-17 yet: read, never sent.
 * Their text is encrypted, but relays see who talks to whom and when. They wait, still encrypted,
 * beside the gift wraps until the signer opens them; replies go out as NIP-17.
 */
object Nip04 {
    const val KIND_DM = 4

    /** How far back the first fetch reaches, per direction. */
    private const val HISTORY = 500

    /** Kind 4s to [me] and from [me], since [since] (the whole recent history when null). */
    fun filters(
        me: String,
        since: Long?,
    ): List<Filter> =
        listOf(
            Filter(kinds = listOf(KIND_DM), tags = mapOf("p" to listOf(me)), since = since, limit = HISTORY),
            Filter(kinds = listOf(KIND_DM), authors = listOf(me), since = since, limit = HISTORY),
        )

    /** Old clients send to the recipient's relays, or just their own: the inbox and both NIP-65 sides. */
    fun relays(
        inbox: List<RelayUrl>,
        own: RelayListEntity?,
    ): List<RelayUrl> =
        (inbox + (own?.read.orEmpty() + "\n" + own?.write.orEmpty()).lineSequence().mapNotNull(RelayUrl::parse))
            .distinct()

    /** Decrypts a kind 4 to or from [me] (the shared secret is with the other side either way). */
    suspend fun open(
        event: Event,
        signer: NostrSigner,
        me: String,
    ): OpenedMessage {
        if (event.kind != KIND_DM || !event.verify()) throw NotAMessageException("not a valid kind 4")
        val to = event.tags.firstOrNull { it.size > 1 && it[0] == "p" }?.get(1)
        val other =
            when (me) {
                event.pubKey -> to
                to -> event.pubKey
                else -> null
            } ?: throw NotAMessageException("not to or from this account")
        return OpenedMessage(
            id = event.id,
            sender = event.pubKey,
            recipients = setOf(checkNotNull(to)),
            createdAt = event.createdAt,
            content = signer.nip04Decrypt(event.content, other),
            replyTo = event.tags.firstOrNull { it.size > 1 && it[0] == "e" }?.get(1),
        )
    }
}
