package pt.aguiarvieira.sigil.core.data.badges

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/** A NIP-58 badge (its kind-30009 definition), as someone shows it on their profile. */
data class Badge(
    val issuer: PublicKey,
    val d: String,
    val name: String,
    val description: String?,
    val image: String?,
    /** A smaller picture for lists, when the issuer gave one. */
    val thumb: String?,
)

/**
 * The badges a profile chose to show (kind 30008, `profile_badges`). Each must come with an award
 * (kind 8) signed by the badge's issuer and naming the profile, or anyone could claim any badge.
 */
@Singleton
class Badges
    @Inject
    constructor(
        private val sync: NostrSync,
        private val router: OutboxRouter,
    ) {
        suspend fun of(key: PublicKey): List<Badge> {
            val shown = shown(key)
            if (shown.isEmpty()) return emptyList()
            val issuers = shown.mapNotNull { issuerOf(it.first) }.distinct()
            val relays = (router.route(listOf(key.hex) + issuers).keys + DefaultRelays.indexers).distinct()
            val awards = mutableMapOf<String, Event>()
            val definitions = mutableMapOf<String, Event>()
            val filters =
                listOf(
                    Filter(ids = shown.map { it.second }.distinct(), kinds = listOf(KIND_AWARD)),
                    Filter(
                        kinds = listOf(KIND_DEFINITION),
                        authors = issuers,
                        tags = mapOf("d" to shown.map { it.first.substringAfter(':').substringAfter(':') }.distinct()),
                    ),
                )
            sync.fetch(relays, filters, ingest = false) { event ->
                when (event.kind) {
                    KIND_AWARD -> {
                        awards[event.id] = event
                    }

                    KIND_DEFINITION -> {
                        val address = "$KIND_DEFINITION:${event.pubKey}:${tag(event, "d")}"
                        if (event.createdAt > (definitions[address]?.createdAt ?: -1)) definitions[address] = event
                    }
                }
            }
            return shown
                .mapNotNull { (address, awardId) ->
                    val award = awards[awardId] ?: return@mapNotNull null
                    val valid =
                        award.pubKey == issuerOf(address) &&
                            award.tags.any { it.size > 1 && it[0] == "a" && it[1] == address } &&
                            award.tags.any { it.size > 1 && it[0] == "p" && it[1] == key.hex }
                    if (valid) definitions[address]?.let(::badge) else null
                }.distinctBy { "${it.issuer.hex}:${it.d}" }
        }

        /** The newest `profile_badges` list's (badge address, award id) pairs. */
        private suspend fun shown(key: PublicKey): List<Pair<String, String>> {
            var newest: Event? = null
            val relays = (router.route(listOf(key.hex)).keys + DefaultRelays.indexers).distinct()
            val filter =
                Filter(kinds = listOf(KIND_PROFILE), authors = listOf(key.hex), tags = mapOf("d" to listOf(PROFILE_D)))
            sync.fetch(relays, listOf(filter), ingest = false) { event ->
                if (event.createdAt > (newest?.createdAt ?: -1)) newest = event
            }
            return pairs(newest?.tags?.map { it.toList() }.orEmpty())
        }

        companion object {
            const val KIND_AWARD = 8
            const val KIND_PROFILE = 30008
            const val KIND_DEFINITION = 30009
            private const val PROFILE_D = "profile_badges"
            private const val MAX = 30
            private val HEX = Regex("^[0-9a-f]{64}$")

            /** Each `a` tag naming a badge definition, paired with the `e` tag (its award) right after it. */
            fun pairs(tags: List<List<String>>): List<Pair<String, String>> =
                tags
                    .zipWithNext()
                    .filter { (a, e) ->
                        a.size > 1 && a[0] == "a" && a[1].startsWith("$KIND_DEFINITION:") &&
                            e.size > 1 && e[0] == "e" && HEX.matches(e[1])
                    }.map { (a, e) -> a[1] to e[1] }
                    .distinctBy { it.first }
                    .take(MAX)

            private fun issuerOf(address: String) = address.split(':').getOrNull(1)?.takeIf(HEX::matches)

            private fun tag(
                event: Event,
                name: String,
            ) = event.tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)

            private fun badge(event: Event): Badge? {
                val issuer = PublicKey.parse(event.pubKey) ?: return null
                val d = tag(event, "d") ?: return null
                return Badge(
                    issuer = issuer,
                    d = d,
                    name = tag(event, "name")?.takeIf { it.isNotBlank() } ?: d,
                    description = tag(event, "description")?.takeIf { it.isNotBlank() },
                    image = tag(event, "image")?.takeIf { it.startsWith("https://") },
                    thumb = tag(event, "thumb")?.takeIf { it.startsWith("https://") },
                )
            }
        }
    }
