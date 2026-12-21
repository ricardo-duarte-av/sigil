package pt.aguiarvieira.sigil.core.data.sync

import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import javax.inject.Inject
import javax.inject.Singleton

/**
 * NIP-65 outbox routing: read each author from the relays they say they write to. Picks a small
 * set of relays that covers every author at least [PER_AUTHOR] times where possible (greedy, by how
 * many uncovered authors a relay serves), capped at [MAX_RELAYS] connections. Authors without a
 * known relay list, or whose relays didn't make the cut, are read from the fallback relays.
 */
@Singleton
class OutboxRouter
    @Inject
    constructor(
        private val dao: NostrDao,
    ) {
        suspend fun route(
            authors: Collection<String>,
            fallback: List<RelayUrl> = DefaultRelays.starters,
        ): Map<RelayUrl, List<String>> {
            val writeRelays = HashMap<String, List<RelayUrl>>()
            authors.chunked(QUERY_CHUNK).forEach { chunk ->
                dao.relayLists(chunk).forEach { list ->
                    writeRelays[list.pubkey] =
                        list.write
                            .lineSequence()
                            .mapNotNull(RelayUrl::parse)
                            .filterNot(::isLocal)
                            .toList()
                }
            }
            return route(authors, writeRelays, fallback)
        }

        companion object {
            const val PER_AUTHOR = 2
            const val MAX_RELAYS = 15
            private const val QUERY_CHUNK = 500

            /** The pure selection step, separated for testing. */
            fun route(
                authors: Collection<String>,
                writeRelays: Map<String, List<RelayUrl>>,
                fallback: List<RelayUrl>,
            ): Map<RelayUrl, List<String>> {
                val servedBy = HashMap<RelayUrl, MutableSet<String>>()
                authors.forEach { author ->
                    writeRelays[author].orEmpty().forEach { servedBy.getOrPut(it) { mutableSetOf() } += author }
                }
                val coverage = authors.associateWith { 0 }.toMutableMap()
                val chosen = LinkedHashMap<RelayUrl, MutableList<String>>()

                fun needsMore(author: String) = coverage.getValue(author) < PER_AUTHOR
                while (chosen.size < MAX_RELAYS) {
                    // The unchosen relay that serves the most authors still short of PER_AUTHOR relays.
                    val (relay, gain) =
                        servedBy
                            .filterKeys { it !in chosen }
                            .map { (relay, served) -> relay to served.filter(::needsMore) }
                            .maxByOrNull { (_, gain) -> gain.size }
                            ?.takeIf { (_, gain) -> gain.isNotEmpty() }
                            ?: break
                    chosen[relay] = gain.toMutableList()
                    gain.forEach { coverage[it] = coverage.getValue(it) + 1 }
                }
                val uncovered = authors.filter { coverage.getValue(it) == 0 }
                if (uncovered.isNotEmpty()) {
                    fallback.forEach { relay -> chosen.getOrPut(relay) { mutableListOf() } += uncovered }
                }
                return chosen
            }

            /** Relay lists sometimes advertise LAN or localhost relays nobody else can reach. */
            private fun isLocal(url: RelayUrl): Boolean {
                val host =
                    url.value
                        .substringAfter("://")
                        .substringBefore('/')
                        .substringBefore(':')
                return host == "localhost" || host.startsWith("127.") || host.startsWith("192.168.") ||
                    host.startsWith("10.") || host.endsWith(".local") || host.endsWith(".onion")
            }
        }
    }
