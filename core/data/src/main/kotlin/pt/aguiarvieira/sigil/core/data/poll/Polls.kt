package pt.aguiarvieira.sigil.core.data.poll

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A poll's count so far: voters per option, and what the account picked. */
data class PollResults(
    val counts: Map<String, Int> = emptyMap(),
    val voters: Int = 0,
    val mine: Set<String> = emptySet(),
)

/**
 * NIP-88 polls: tallies the responses (one per person, their newest, until the poll closes),
 * fetches them from the poll's relays, and votes.
 */
@Singleton
class Polls
    @Inject
    constructor(
        private val dao: NostrDao,
        private val sync: NostrSync,
        private val router: OutboxRouter,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        private val fetched = ConcurrentHashMap.newKeySet<String>()

        fun results(note: Note): Flow<PollResults> {
            val poll = note.poll ?: return flowOf(PollResults())
            return combine(dao.pollVotes(note.id, poll.endsAt ?: Long.MAX_VALUE), accounts.account) { votes, account ->
                val picks =
                    votes.associate { vote ->
                        val valid = vote.options.lines().filter { id -> poll.options.any { it.id == id } }
                        vote.pubkey to if (poll.multiple) valid.distinct() else valid.take(1)
                    }
                PollResults(
                    counts =
                        picks.values
                            .flatten()
                            .groupingBy { it }
                            .eachCount(),
                    voters = picks.values.count { it.isNotEmpty() },
                    mine =
                        account
                            ?.key
                            ?.hex
                            ?.let { picks[it] }
                            .orEmpty()
                            .toSet(),
                )
            }
        }

        /** The poll's responses, from its relays and its author's (once a session, unless [force]d). */
        suspend fun syncVotes(
            note: Note,
            force: Boolean = false,
        ) {
            if (!fetched.add(note.id) && !force) return
            val filter = Filter(kinds = listOf(NoteKinds.KIND_POLL_RESPONSE), tags = mapOf("e" to listOf(note.id)))
            sync.fetch(relays(note), listOf(filter))
        }

        /** Votes [options] on the poll [note], to its relays. */
        suspend fun vote(
            note: Note,
            options: List<String>,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags = listOf(arrayOf("e", note.id)) + options.distinct().map { arrayOf("response", it) }
            val event =
                signer.sign<Event>(
                    System.currentTimeMillis() / MILLIS,
                    NoteKinds.KIND_POLL_RESPONSE,
                    tags.toTypedArray(),
                    "",
                )
            return publisher.publish(event, extraRelays = relays(note))
        }

        private suspend fun relays(note: Note): List<RelayUrl> {
            val named =
                note.poll
                    ?.relays
                    .orEmpty()
                    .mapNotNull(RelayUrl::parse)
            val author = router.route(listOf(note.author.hex)).keys
            return (named + author + DefaultRelays.starters).distinct()
        }

        private companion object {
            const val MILLIS = 1000L
        }
    }
