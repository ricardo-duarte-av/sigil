package pt.aguiarvieira.sigil.core.data.follow

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A follow pack (NIP-51 kind 39089, "starter pack"): people someone recommends following together. */
data class FollowPack(
    val author: PublicKey,
    val d: String,
    val title: String,
    val description: String?,
    val image: String?,
    val members: List<PublicKey>,
    val createdAt: Long,
)

/** Follow packs to discover, from the indexers and starter relays, for accounts that follow nobody yet. */
@Singleton
class FollowPacks
    @Inject
    constructor(
        private val sync: NostrSync,
    ) {
        private val seen = ConcurrentHashMap<String, FollowPack>()

        /** Recent packs worth showing: titled, with a few people in them, newest first. */
        suspend fun discover(): List<FollowPack> {
            val found = fetch(Filter(kinds = listOf(KIND), limit = DISCOVER_LIMIT))
            return found
                .filter { it.members.size >= MIN_MEMBERS && it.title != it.d }
                .sortedByDescending { it.createdAt }
        }

        suspend fun pack(
            author: PublicKey,
            d: String,
        ): FollowPack? =
            seen["${author.hex}:$d"]
                ?: fetch(Filter(kinds = listOf(KIND), authors = listOf(author.hex), tags = mapOf("d" to listOf(d))))
                    .firstOrNull()

        private suspend fun fetch(filter: Filter): List<FollowPack> {
            val newest = mutableMapOf<String, FollowPack>()
            sync.fetch(RELAYS, listOf(filter), ingest = false) { event ->
                val pack = parse(event) ?: return@fetch
                val key = "${pack.author.hex}:${pack.d}"
                if (pack.createdAt > (newest[key]?.createdAt ?: -1)) newest[key] = pack
            }
            seen.putAll(newest)
            return newest.values.toList()
        }

        companion object {
            const val KIND = 39089
            private const val DISCOVER_LIMIT = 100
            private const val MIN_MEMBERS = 5
            private const val MAX_MEMBERS = 500
            private val RELAYS = (DefaultRelays.indexers + DefaultRelays.starters).distinct()

            fun parse(event: Event): FollowPack? {
                fun tag(name: String) =
                    event.tags
                        .firstOrNull { it.size > 1 && it[0] == name }
                        ?.get(1)
                        ?.trim()
                val author = PublicKey.parse(event.pubKey) ?: return null
                val d = tag("d") ?: return null
                val members =
                    event.tags
                        .filter { it.size > 1 && it[0] == "p" }
                        .mapNotNull { PublicKey.parse(it[1]) }
                        .distinct()
                        .take(MAX_MEMBERS)
                return FollowPack(
                    author = author,
                    d = d,
                    title = tag("title")?.takeIf { it.isNotEmpty() } ?: d,
                    description = tag("description")?.takeIf { it.isNotEmpty() },
                    image = tag("image")?.takeIf { it.startsWith("https://") },
                    members = members,
                    createdAt = event.createdAt,
                )
            }
        }
    }
