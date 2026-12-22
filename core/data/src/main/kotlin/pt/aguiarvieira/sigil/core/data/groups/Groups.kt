package pt.aguiarvieira.sigil.core.data.groups

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import javax.inject.Inject
import javax.inject.Singleton

/** A NIP-29 group: an id on the relay that hosts it. */
data class GroupRef(
    val relay: RelayUrl,
    val id: String,
) {
    /** `host'id`, the way NIP-29 writes a group's address. */
    val address: String get() =
        relay.value
            .removePrefix("wss://")
            .removePrefix("ws://")
            .trimEnd('/') + "'" + id

    companion object {
        private val ID = Regex("^[a-zA-Z0-9_-]{1,128}$")

        /** Reads `host'id` (or `wss://host'id`). */
        fun parse(input: String): GroupRef? {
            val text = input.trim().removePrefix("nostr:")
            val split = text.lastIndexOf('\'')
            if (split <= 0) return null
            val id = text.substring(split + 1).takeIf(ID::matches) ?: return null
            return RelayUrl.parse(text.substring(0, split))?.let { GroupRef(it, id) }
        }
    }
}

/** What the hosting relay says about a group (kind 39000). */
data class GroupInfo(
    val ref: GroupRef,
    val name: String,
    val picture: String?,
    val about: String?,
    /** Anyone may join without being let in. */
    val open: Boolean,
)

/** One chat message in a group (kind 9). */
data class GroupMessage(
    val id: String,
    val author: PublicKey,
    val createdAt: Long,
    val content: String,
)

/**
 * NIP-29 relay-based groups: the account's list of them (kind 10009), each group's metadata
 * from its relay, its chat (kind 9), and joining and leaving (kinds 9021, 9022). The relay is
 * the authority: it decides who may post, and may ask Sigil to log in first (NIP-42).
 */
@Singleton
class Groups
    @Inject
    constructor(
        private val sync: NostrSync,
        private val router: OutboxRouter,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        /** The groups in [account]'s list, in list order. */
        suspend fun joined(account: PublicKey): List<GroupRef> = listTags(account).mapNotNull(::refOf)

        /** Each group's metadata, from its own relay; groups that don't answer are left out. */
        suspend fun info(refs: List<GroupRef>): Map<GroupRef, GroupInfo> {
            val found = mutableMapOf<GroupRef, GroupInfo>()
            refs.groupBy { it.relay }.forEach { (relay, groups) ->
                val filter = Filter(kinds = listOf(KIND_METADATA), tags = mapOf("d" to groups.map { it.id }))
                sync.fetch(listOf(relay), listOf(filter), ingest = false) { event ->
                    val id = tag(event, "d") ?: return@fetch
                    val ref = GroupRef(relay, id)
                    found[ref] =
                        GroupInfo(
                            ref = ref,
                            name = tag(event, "name") ?: id,
                            picture = tag(event, "picture")?.takeIf { it.startsWith("https://") },
                            about = tag(event, "about"),
                            open = event.tags.any { it.firstOrNull() == "open" },
                        )
                }
            }
            return found
        }

        /** The group's latest messages, oldest first. */
        suspend fun messages(ref: GroupRef): List<GroupMessage> {
            val messages = mutableMapOf<String, GroupMessage>()
            sync.fetch(listOf(ref.relay), listOf(chat(ref, since = null)), ingest = false) { event ->
                message(event)?.let { messages[it.id] = it }
            }
            return messages.values.sortedBy { it.createdAt }
        }

        /** New messages as they come, while collected. */
        fun live(
            ref: GroupRef,
            since: Long,
        ): Flow<GroupMessage> =
            sync
                .live(listOf(ref.relay), listOf(chat(ref, since)))
                .mapNotNull { (it as? RelayMessage.Received)?.event?.let(::message) }

        suspend fun send(
            ref: GroupRef,
            content: String,
        ): PublishOutcome = signTo(ref.relay, KIND_CHAT, listOf(listOf("h", ref.id)), content)

        /** Asks to join (an open group lets in at once) and adds the group to the account's list. */
        suspend fun join(ref: GroupRef): PublishOutcome {
            signTo(ref.relay, KIND_JOIN, listOf(listOf("h", ref.id)), "")
            return editList { tags ->
                tags.filterNot { refOf(it) == ref } + listOf(listOf("group", ref.id, ref.relay.value))
            }
        }

        suspend fun leave(ref: GroupRef): PublishOutcome {
            signTo(ref.relay, KIND_LEAVE, listOf(listOf("h", ref.id)), "")
            return editList { tags -> tags.filterNot { refOf(it) == ref } }
        }

        private suspend fun editList(edit: (List<List<String>>) -> List<List<String>>): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags = edit(listTags(account.key))
            val event = signer.sign<Event>(now(), KIND_GROUP_LIST, tags.map { it.toTypedArray() }.toTypedArray(), "")
            return publisher.publish(event)
        }

        /** The newest kind-10009 list's tags. */
        private suspend fun listTags(account: PublicKey): List<List<String>> {
            var newest: Event? = null
            val relays = (DefaultRelays.indexers + router.route(listOf(account.hex)).keys).distinct()
            val filter = Filter(authors = listOf(account.hex), kinds = listOf(KIND_GROUP_LIST))
            sync.fetch(relays, listOf(filter), ingest = false) { event ->
                if (event.createdAt > (newest?.createdAt ?: -1)) newest = event
            }
            return newest?.tags?.map { it.toList() }.orEmpty()
        }

        private suspend fun signTo(
            relay: RelayUrl,
            kind: Int,
            tags: List<List<String>>,
            content: String,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val event = signer.sign<Event>(now(), kind, tags.map { it.toTypedArray() }.toTypedArray(), content)
            return publisher.publishTo(event, listOf(relay))
        }

        private fun message(event: Event): GroupMessage? =
            PublicKey.parse(event.pubKey)?.takeIf { event.kind == KIND_CHAT }?.let {
                GroupMessage(event.id, it, event.createdAt, event.content)
            }

        companion object {
            const val KIND_CHAT = 9
            const val KIND_JOIN = 9021
            const val KIND_LEAVE = 9022
            const val KIND_GROUP_LIST = 10009
            private const val KIND_METADATA = 39000
            private const val HISTORY = 200
            private const val MILLIS = 1000L

            private fun chat(
                ref: GroupRef,
                since: Long?,
            ) = Filter(kinds = listOf(KIND_CHAT), tags = mapOf("h" to listOf(ref.id)), since = since, limit = HISTORY)

            private fun refOf(tag: List<String>): GroupRef? =
                if (tag.size > 2 && tag[0] == "group") RelayUrl.parse(tag[2])?.let { GroupRef(it, tag[1]) } else null

            private fun tag(
                event: Event,
                name: String,
            ) = event.tags
                .firstOrNull { it.size > 1 && it[0] == name }
                ?.get(1)
                ?.takeIf { it.isNotBlank() }

            private fun now() = System.currentTimeMillis() / MILLIS
        }
    }
