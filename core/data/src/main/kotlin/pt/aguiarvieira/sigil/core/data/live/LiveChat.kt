package pt.aguiarvieira.sigil.core.data.live

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.data.zap.Lnurl
import pt.aguiarvieira.sigil.core.data.zap.ZapReceipts
import pt.aguiarvieira.sigil.core.data.zap.Zapper
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import javax.inject.Inject
import javax.inject.Singleton

/** A chat message under a stream, or a zap to its host ([msats] set; [author] null when anonymous). */
data class LiveChatItem(
    val id: String,
    val author: PublicKey?,
    val createdAt: Long,
    val content: String,
    val msats: Long? = null,
)

/**
 * A live stream's chat (NIP-53 kind 1311, `a` tag naming the stream) and the zaps sent to it.
 * Zaps count only when signed by the host's own lightning service, as everywhere in Sigil.
 */
@Singleton
class LiveChat
    @Inject
    constructor(
        private val sync: NostrSync,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
        private val zapper: Zapper,
        private val lnurl: Lnurl,
    ) {
        /** Who signs the host's zap receipts; null when they can't be zapped (zaps then don't show). */
        suspend fun zapSigner(stream: LiveStream): String? {
            val host = stream.host ?: return null
            return runCatching {
                zapper.address(host)?.let { lnurl.resolve(it).nostrPubkey?.lowercase() }
            }.getOrNull()
        }

        /** The latest messages and zaps, oldest first. */
        suspend fun history(
            stream: LiveStream,
            zapSigner: String?,
        ): List<LiveChatItem> {
            val items = mutableMapOf<String, LiveChatItem>()
            sync.fetch(relays(stream), listOf(filter(stream, since = null)), ingest = false) { event ->
                item(event, stream, zapSigner)?.let { items[it.id] = it }
            }
            return items.values.sortedBy { it.createdAt }
        }

        /** New messages and zaps as they come, while collected. */
        fun live(
            stream: LiveStream,
            since: Long,
            zapSigner: String?,
        ): Flow<LiveChatItem> =
            sync
                .live(relays(stream), listOf(filter(stream, since)))
                .mapNotNull { message ->
                    (message as? RelayMessage.Received)?.event?.let { item(it, stream, zapSigner) }
                }

        suspend fun send(
            stream: LiveStream,
            content: String,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val hint = relays(stream).first().value
            val tags = arrayOf(arrayOf("a", stream.address, hint, "root"))
            val event = signer.sign<Event>(System.currentTimeMillis() / MILLIS, KIND_CHAT, tags, content.trim())
            return publisher.publishTo(event, relays(stream))
        }

        private fun item(
            event: Event,
            stream: LiveStream,
            zapSigner: String?,
        ): LiveChatItem? =
            when (event.kind) {
                KIND_CHAT -> {
                    PublicKey.parse(event.pubKey)?.let { LiveChatItem(event.id, it, event.createdAt, event.content) }
                }

                ZapReceipts.KIND -> {
                    ZapReceipts
                        .parse(event.id, event.createdAt, event.tags.map { it.toList() }, signer = event.pubKey)
                        ?.takeIf { zapSigner != null && event.pubKey == zapSigner && it.recipient == stream.host?.hex }
                        ?.let { zap ->
                            LiveChatItem(
                                id = zap.id,
                                author = zap.sender?.let(PublicKey::parse),
                                createdAt = zap.createdAt,
                                content = zap.comment,
                                msats = zap.msats,
                            )
                        }
                }

                else -> {
                    null
                }
            }

        companion object {
            const val KIND_CHAT = 1311
            private const val HISTORY = 200
            private const val MAX_RELAYS = 8
            private const val MILLIS = 1000L

            /** The stream's own relays first, then the starters, where most clients also post. */
            fun relays(stream: LiveStream): List<RelayUrl> =
                (stream.relays + DefaultRelays.starters).distinct().take(MAX_RELAYS)

            private fun filter(
                stream: LiveStream,
                since: Long?,
            ) = Filter(
                kinds = listOf(KIND_CHAT, ZapReceipts.KIND),
                tags = mapOf("a" to listOf(stream.address)),
                since = since,
                limit = HISTORY,
            )
        }
    }
