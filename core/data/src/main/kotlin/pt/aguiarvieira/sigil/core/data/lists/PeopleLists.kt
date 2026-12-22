package pt.aguiarvieira.sigil.core.data.lists

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.write.NoteTags
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.PeopleListEntity
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A named list of people (NIP-51 follow set): a feed of its own on Home. */
data class PeopleList(
    val d: String,
    val title: String,
    /** Member keys (hex), in list order. */
    val members: List<String>,
)

/**
 * The account's NIP-51 follow sets (kind 30000): read with the account's other lists, and edited
 * here. Every edit re-signs the whole list, keeping the tags Sigil doesn't show.
 */
@Singleton
class PeopleLists
    @Inject
    constructor(
        private val dao: NostrDao,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
        private val refresh: NostrRefresh,
    ) {
        /** [account]'s lists, by title. */
        fun lists(account: PublicKey?): Flow<List<PeopleList>> =
            if (account == null) flowOf(emptyList()) else dao.peopleLists(account.hex).map { it.map(::toList) }

        /** A new list called [title], holding [members]. */
        suspend fun create(
            title: String,
            members: List<String> = emptyList(),
        ): PublishOutcome {
            val d = UUID.randomUUID().toString()
            val tags =
                listOf(listOf("d", d), listOf("title", title.trim())) + members.distinct().map { listOf("p", it) }
            return publish(tags, "")
        }

        /** Adds [member] (hex) to the list [d], or takes them out when [add] is false. */
        suspend fun edit(
            d: String,
            member: String,
            add: Boolean,
        ): PublishOutcome =
            change(d) { tags ->
                val others = tags.filterNot { it.size > 1 && it[0] == "p" && it[1] == member }
                if (add) others + listOf(listOf("p", member)) else others
            }

        suspend fun rename(
            d: String,
            title: String,
        ): PublishOutcome =
            change(d) { tags -> tags.filterNot { it.firstOrNull() == "title" } + listOf(listOf("title", title.trim())) }

        /** NIP-09 for an addressable event: a kind 5 naming `30000:<me>:<d>`. */
        suspend fun delete(d: String): PublishOutcome {
            val me = me()
            val address = "$KIND_FOLLOW_SET:${me.hex}:$d"
            val outcome = sign(KIND_DELETION, listOf(listOf("a", address), listOf("k", "$KIND_FOLLOW_SET")), "")
            dao.deletePeopleList(storedAddress(me.hex, d), me.hex, Long.MAX_VALUE)
            return outcome
        }

        private suspend fun change(
            d: String,
            edit: (List<List<String>>) -> List<List<String>>,
        ): PublishOutcome {
            val me = me()
            refresh.syncAccount(me)
            val current = dao.peopleListNow(storedAddress(me.hex, d)) ?: error("Unknown list $d")
            return publish(NoteTags.distinctTags(edit(EventIngestor.tagsFromJson(current.tags))), current.content)
        }

        private suspend fun publish(
            tags: List<List<String>>,
            content: String,
        ) = sign(KIND_FOLLOW_SET, tags, content)

        private suspend fun sign(
            kind: Int,
            tags: List<List<String>>,
            content: String,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val event =
                signer.sign<Event>(
                    System.currentTimeMillis() / MILLIS,
                    kind,
                    tags.map { it.toTypedArray() }.toTypedArray(),
                    content,
                )
            return publisher.publish(event)
        }

        private suspend fun me(): PublicKey = accounts.account.first()?.key ?: throw ReadOnlyAccountException()

        companion object {
            const val KIND_FOLLOW_SET = 30000
            private const val KIND_DELETION = 5
            private const val MILLIS = 1000L

            /** Old clients kept mutes and pins as kind 30000 lists with these `d` tags: not people lists. */
            val LEGACY = setOf("mute", "pin", "bookmark", "communities")

            fun storedAddress(
                pubkey: String,
                d: String,
            ) = "$pubkey:$d"

            private fun toList(row: PeopleListEntity) =
                PeopleList(row.d, row.title, row.members.lines().filter(String::isNotEmpty))
        }
    }
