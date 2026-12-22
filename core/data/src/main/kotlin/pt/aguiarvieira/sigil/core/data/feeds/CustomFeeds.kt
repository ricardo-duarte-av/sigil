package pt.aguiarvieira.sigil.core.data.feeds

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A NIP-90 content-discovery service (a "DVM"), as its NIP-89 announcement (kind 31990) describes it. */
data class FeedProvider(
    val key: PublicKey,
    val d: String,
    val name: String,
    val about: String?,
    val picture: String?,
    /** It tailors the feed to whoever asks (by their follows, likes). */
    val personalized: Boolean,
    val createdAt: Long,
)

/** What a feed request came to: the notes' ids, in the order the service ranked them, or why not. */
sealed interface FeedResult {
    data class Notes(
        val ids: List<String>,
    ) : FeedResult

    /** The service wants paying first; Sigil doesn't pay for feeds. */
    data object PaymentRequired : FeedResult

    data class Failed(
        val reason: String?,
    ) : FeedResult

    /** Nothing came back in time. */
    data object NoAnswer : FeedResult
}

/**
 * Custom feeds from NIP-90 services: Sigil asks one for a feed (a signed kind-5300 job request)
 * and the service answers with the notes to show (kind 6300), or with feedback (kind 7000).
 */
@Singleton
class CustomFeeds
    @Inject
    constructor(
        private val sync: NostrSync,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        private val seen = ConcurrentHashMap<String, FeedProvider>()

        /** Services that announce content discovery, newest announcement first. */
        suspend fun providers(): List<FeedProvider> {
            val newest = mutableMapOf<String, FeedProvider>()
            val filter =
                Filter(kinds = listOf(KIND_HANDLER), tags = mapOf("k" to listOf("$KIND_REQUEST")), limit = LIMIT)
            sync.fetch(RELAYS, listOf(filter), ingest = false) { event ->
                val provider = parse(event) ?: return@fetch
                val key = "${provider.key.hex}:${provider.d}"
                if (provider.createdAt > (newest[key]?.createdAt ?: -1)) newest[key] = provider
            }
            seen.putAll(newest)
            return newest.values.distinctBy { it.key }.sortedByDescending { it.createdAt }
        }

        fun provider(
            key: String,
            d: String,
        ): FeedProvider? = seen["$key:$d"]

        /** Asks [provider] for a feed and waits for its answer. */
        suspend fun request(provider: FeedProvider): FeedResult {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags =
                arrayOf(
                    arrayOf("p", provider.key.hex),
                    arrayOf("relays") + RELAYS.map { it.value }.toTypedArray(),
                )
            val request = signer.sign<Event>(System.currentTimeMillis() / MILLIS, KIND_REQUEST, tags, "")
            val answers =
                Filter(
                    kinds = listOf(KIND_RESULT, KIND_FEEDBACK),
                    authors = listOf(provider.key.hex),
                    tags = mapOf("e" to listOf(request.id)),
                )
            return coroutineScope {
                // Listen first, so a quick answer isn't missed.
                val answer =
                    async {
                        withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
                            sync
                                .live(RELAYS, listOf(answers))
                                .mapNotNull { (it as? RelayMessage.Received)?.event?.let(::answer) }
                                .first()
                        }
                    }
                publisher.publishTo(request, RELAYS)
                answer.await() ?: FeedResult.NoAnswer
            }
        }

        companion object {
            const val KIND_REQUEST = 5300
            const val KIND_RESULT = 6300
            const val KIND_FEEDBACK = 7000
            private const val KIND_HANDLER = 31990
            private const val LIMIT = 100
            private const val MILLIS = 1000L
            private const val ANSWER_TIMEOUT_MS = 30_000L
            private val RELAYS = (DefaultRelays.starters + DefaultRelays.indexers).distinct()

            /** A result's ids, or a feedback that ends the wait; null for "still working". */
            fun answer(event: Event): FeedResult? =
                when (event.kind) {
                    KIND_RESULT -> {
                        FeedResult.Notes(
                            EventIngestor
                                .tagsFromJson(event.content)
                                .filter { it.size > 1 && it[0] == "e" && EventIngestor.isHexKey(it[1]) }
                                .map { it[1] }
                                .distinct(),
                        )
                    }

                    KIND_FEEDBACK -> {
                        val status = event.tags.firstOrNull { it.size > 1 && it[0] == "status" }
                        when (status?.get(1)) {
                            "payment-required" -> {
                                FeedResult.PaymentRequired
                            }

                            "error" -> {
                                FeedResult.Failed(
                                    status.getOrNull(2) ?: event.content.takeIf { it.isNotBlank() }
                                )
                            }

                            else -> {
                                null
                            }
                        }
                    }

                    else -> {
                        null
                    }
                }

            fun parse(event: Event): FeedProvider? {
                val key = PublicKey.parse(event.pubKey) ?: return null
                val d = event.tags.firstOrNull { it.size > 1 && it[0] == "d" }?.get(1) ?: return null
                val meta = runCatching { Json.parseToJsonElement(event.content) as? JsonObject }.getOrNull()

                fun field(name: String) =
                    (meta?.get(name) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                val name = field("name") ?: field("display_name") ?: return null
                return FeedProvider(
                    key = key,
                    d = d,
                    name = name,
                    about = field("about"),
                    picture = (field("picture") ?: field("image"))?.takeIf { it.startsWith("https://") },
                    personalized =
                        meta?.get("personalized")?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } ?: false,
                    createdAt = event.createdAt,
                )
            }
        }
    }
