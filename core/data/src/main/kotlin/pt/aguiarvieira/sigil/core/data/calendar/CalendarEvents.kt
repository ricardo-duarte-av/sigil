package pt.aguiarvieira.sigil.core.data.calendar

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** When a calendar event starts or ends: a whole day, or a moment (with the time zone it was set in). */
sealed interface CalendarTime {
    data class Day(
        val date: LocalDate,
    ) : CalendarTime

    data class Moment(
        val epochSeconds: Long,
        val zone: String?,
    ) : CalendarTime
}

/** A NIP-52 calendar event: date-based (kind 31922) or time-based (kind 31923). */
data class CalendarEvent(
    val kind: Int,
    val author: PublicKey,
    val d: String,
    val title: String,
    val summary: String?,
    val description: String,
    val image: String?,
    val start: CalendarTime,
    val end: CalendarTime?,
    val locations: List<String>,
    val participants: List<PublicKey>,
    val hashtags: List<String>,
    val links: List<String>,
) {
    /** `<kind>:<author>:<d>`, the `a` tag RSVPs name. */
    val address: String get() = "$kind:${author.hex}:$d"
}

/** Someone's answer to an invitation (kind 31925). */
enum class RsvpStatus(
    val tag: String,
) {
    Accepted("accepted"),
    Tentative("tentative"),
    Declined("declined"),
    ;

    companion object {
        fun of(tag: String?) = entries.firstOrNull { it.tag == tag?.lowercase() }
    }
}

/** Calendar events by address, who's coming, and the account's own answer. */
@Singleton
class CalendarEvents
    @Inject
    constructor(
        private val sync: NostrSync,
        private val router: OutboxRouter,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        suspend fun event(
            kind: Int,
            author: PublicKey,
            d: String,
        ): CalendarEvent? {
            var newest: Event? = null
            val filter = Filter(kinds = listOf(kind), authors = listOf(author.hex), tags = mapOf("d" to listOf(d)))
            sync.fetch(relays(author), listOf(filter), ingest = false) { event ->
                if (event.createdAt > (newest?.createdAt ?: -1)) newest = event
            }
            return newest?.let { parse(it.kind, it.pubKey, it.tags.map { tag -> tag.toList() }, it.content) }
        }

        /** Each person's newest answer to [event]. */
        suspend fun rsvps(event: CalendarEvent): Map<PublicKey, RsvpStatus> {
            val newest = mutableMapOf<String, Event>()
            val filter = Filter(kinds = listOf(KIND_RSVP), tags = mapOf("a" to listOf(event.address)))
            sync.fetch(relays(event.author), listOf(filter), ingest = false) { rsvp ->
                if (rsvp.createdAt > (newest[rsvp.pubKey]?.createdAt ?: -1)) newest[rsvp.pubKey] = rsvp
            }
            return newest.values
                .mapNotNull { rsvp ->
                    val status = RsvpStatus.of(rsvp.tags.firstOrNull { it.size > 1 && it[0] == "status" }?.get(1))
                    val key = PublicKey.parse(rsvp.pubKey)
                    if (status == null || key == null) null else key to status
                }.toMap()
        }

        /** Answers [event]; the `d` is the event's address, so a new answer replaces the old one. */
        suspend fun rsvp(
            event: CalendarEvent,
            status: RsvpStatus,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags =
                buildList {
                    add(arrayOf("d", event.address))
                    add(arrayOf("a", event.address))
                    add(arrayOf("status", status.tag))
                    if (status != RsvpStatus.Declined) add(arrayOf("fb", "busy"))
                    add(arrayOf("p", event.author.hex))
                }.toTypedArray()
            val rsvp = signer.sign<Event>(System.currentTimeMillis() / MILLIS, KIND_RSVP, tags, "")
            return publisher.publish(rsvp)
        }

        private suspend fun relays(author: PublicKey) =
            (router.route(listOf(author.hex)).keys + DefaultRelays.indexers + DefaultRelays.starters).distinct()

        companion object {
            const val KIND_DATE = 31922
            const val KIND_TIME = 31923
            const val KIND_RSVP = 31925
            val KINDS = setOf(KIND_DATE, KIND_TIME)
            private const val MILLIS = 1000L

            fun parse(
                kind: Int,
                pubkey: String,
                tags: List<List<String>>,
                content: String,
            ): CalendarEvent? {
                fun first(name: String) = tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)?.trim()

                fun all(name: String) = tags.filter { it.size > 1 && it[0] == name }.map { it[1].trim() }
                val author = PublicKey.parse(pubkey)
                val d = first("d")
                val start = time(kind, first("start"), first("start_tzid"))
                if (author == null || d == null || start == null) return null
                return CalendarEvent(
                    kind = kind,
                    author = author,
                    d = d,
                    title =
                        first(
                            "title"
                        )?.takeIf { it.isNotEmpty() } ?: first("name")?.takeIf { it.isNotEmpty() } ?: d,
                    summary = first("summary")?.takeIf { it.isNotEmpty() },
                    description = content.trim(),
                    image = first("image")?.takeIf { it.startsWith("https://") },
                    start = start,
                    end = time(kind, first("end"), first("end_tzid") ?: first("start_tzid")),
                    locations = all("location").filter { it.isNotEmpty() },
                    participants = all("p").mapNotNull(PublicKey::parse).distinct(),
                    hashtags = all("t").map { it.lowercase() }.distinct(),
                    links = all("r").filter { it.startsWith("https://") || it.startsWith("http://") },
                )
            }

            private fun time(
                kind: Int,
                value: String?,
                zone: String?,
            ): CalendarTime? =
                when (kind) {
                    KIND_DATE -> {
                        value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let(CalendarTime::Day)
                    }

                    KIND_TIME -> {
                        value?.toLongOrNull()?.let {
                            CalendarTime.Moment(
                                it,
                                zone?.takeIf(String::isNotBlank)
                            )
                        }
                    }

                    else -> {
                        null
                    }
                }
        }
    }
