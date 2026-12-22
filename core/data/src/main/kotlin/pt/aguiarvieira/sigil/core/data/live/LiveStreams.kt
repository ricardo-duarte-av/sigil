package pt.aguiarvieira.sigil.core.data.live

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import javax.inject.Inject
import javax.inject.Singleton

/** A NIP-53 live event (kind 30311). */
data class LiveStream(
    /** Who published the event: often a streaming service rather than the streamer. */
    val owner: String,
    val d: String,
    val title: String,
    val summary: String?,
    val image: String?,
    /** The stream itself (usually HLS). */
    val streaming: String?,
    val status: Status,
    /** The streamer, from the `p` tag marked Host; else the owner. */
    val host: PublicKey?,
    val participants: Int?,
    val startedAt: Long?,
    val updatedAt: Long,
    /** Where its chat and zaps are published (`relays` tag). */
    val relays: List<RelayUrl> = emptyList(),
) {
    /** `30311:<owner>:<d>`, the `a` tag that chat messages and zaps name. */
    val address: String get() = "${LiveStreams.KIND_LIVE}:$owner:$d"

    enum class Status { Planned, Live, Ended }
}

/**
 * Live streams hosted by the people the account follows, and any one by its address. Services such
 * as zap.stream sign the event themselves and name the streamer with a `p` tag, so both authors
 * and `p` tags are searched.
 */
@Singleton
class LiveStreams
    @Inject
    constructor(
        private val sync: NostrSync,
        private val repository: NostrRepository,
        private val refresh: NostrRefresh,
    ) {
        /** Streams live now that someone [account] follows hosts or published, most watched first. */
        suspend fun followed(account: PublicKey): List<LiveStream> {
            val follows = repository.follows(account).first().toList()
            if (follows.isEmpty()) return emptyList()
            val since = System.currentTimeMillis() / MILLIS - RECENT_S
            val filters =
                follows.chunked(CHUNK).flatMap { chunk ->
                    listOf(
                        Filter(kinds = listOf(KIND_LIVE), authors = chunk, since = since),
                        Filter(kinds = listOf(KIND_LIVE), tags = mapOf("p" to chunk), since = since),
                    )
                }
            val found = fetch(filters)
            val followed = follows.toSet()
            return found
                .filter { it.status == LiveStream.Status.Live && (it.host?.hex in followed || it.owner in followed) }
                .sortedByDescending { it.participants ?: 0 }
                .also { streams -> runCatching { refresh.syncMissingProfiles(streams.mapNotNull { it.host?.hex }) } }
        }

        suspend fun stream(
            owner: String,
            d: String,
        ): LiveStream? =
            fetch(listOf(Filter(kinds = listOf(KIND_LIVE), authors = listOf(owner), tags = mapOf("d" to listOf(d)))))
                .firstOrNull()

        /** The newest version of each event the [filters] find. */
        private suspend fun fetch(filters: List<Filter>): List<LiveStream> {
            val newest = mutableMapOf<String, LiveStream>()
            sync.fetch(RELAYS, filters, ingest = false) { event ->
                val stream = parse(event) ?: return@fetch
                val key = "${stream.owner}:${stream.d}"
                if (stream.updatedAt > (newest[key]?.updatedAt ?: -1)) newest[key] = stream
            }
            return newest.values.toList()
        }

        companion object {
            const val KIND_LIVE = 30311
            private const val MILLIS = 1000L
            private const val RECENT_S = 24 * 60 * 60L
            private const val CHUNK = 200
            private val RELAYS = (DefaultRelays.indexers + DefaultRelays.starters).distinct()

            fun parse(event: Event): LiveStream? {
                fun tag(name: String) = event.tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)
                val d = tag("d") ?: return null
                val host =
                    event.tags
                        .firstOrNull { it.size > 3 && it[0] == "p" && it[3].equals("host", ignoreCase = true) }
                        ?.get(1)
                        ?.let(PublicKey::parse)
                return LiveStream(
                    owner = event.pubKey,
                    d = d,
                    title = tag("title")?.takeIf { it.isNotBlank() } ?: d,
                    summary = tag("summary")?.takeIf { it.isNotBlank() },
                    image = tag("image")?.takeIf { it.startsWith("https://") },
                    streaming = tag("streaming")?.takeIf { it.startsWith("https://") },
                    status =
                        when (tag("status")?.lowercase()) {
                            "live" -> LiveStream.Status.Live
                            "ended" -> LiveStream.Status.Ended
                            else -> LiveStream.Status.Planned
                        },
                    host = host ?: PublicKey.parse(event.pubKey),
                    participants = tag("current_participants")?.toIntOrNull(),
                    startedAt = tag("starts")?.toLongOrNull(),
                    updatedAt = event.createdAt,
                    relays =
                        event.tags
                            .filter { it.firstOrNull() == "relays" }
                            .flatMap { it.drop(1) }
                            .mapNotNull(RelayUrl::parse)
                            .distinct(),
                )
            }
        }
    }
