package pt.aguiarvieira.sigil.core.data.communities

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.NostrRefresh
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
import javax.inject.Inject
import javax.inject.Singleton

/** A NIP-72 community's address: its owner and `d` tag (`34550:<owner>:<d>`). */
data class CommunityRef(
    val owner: String,
    val d: String,
) {
    val address: String get() = "${Communities.KIND_COMMUNITY}:$owner:$d"

    companion object {
        private const val ADDRESS_PARTS = 3

        /** `nostr:naddr…`/`naddr…` of a community, or its `34550:owner:d` address. */
        fun parse(input: String): CommunityRef? {
            val text = input.trim().removePrefix("nostr:")
            if (text.startsWith("${Communities.KIND_COMMUNITY}:")) {
                val parts = text.split(":", limit = ADDRESS_PARTS)
                val owner = parts.getOrNull(1)?.takeIf { PublicKey.parse(it) != null }
                val d = parts.getOrNull(2)
                return if (owner != null && d != null) CommunityRef(owner, d) else null
            }
            val entity = runCatching { Nip19Parser.uriToRoute("nostr:$text")?.entity }.getOrNull() as? NAddress
            return entity?.takeIf { it.kind == Communities.KIND_COMMUNITY }?.let { CommunityRef(it.author, it.dTag) }
        }
    }
}

/** A community's definition (kind 34550). */
data class Community(
    val ref: CommunityRef,
    val name: String,
    val description: String?,
    val image: String?,
    /** Who may approve posts: the owner and the `moderator` p tags. */
    val moderators: Set<String>,
    val relays: List<RelayUrl>,
)

/** A post to a community, and whether a moderator approved it (kind 4550). */
data class CommunityPost(
    val id: String,
    val author: PublicKey,
    val createdAt: Long,
    val content: String,
    val approved: Boolean,
)

/**
 * NIP-72 moderated communities: their definitions, posts (kind 1111 under the community, and the
 * older kind 1 with an `a` tag) and moderators' approvals (kind 4550). The account's communities
 * are its NIP-51 kind-10004 list. Unlike NIP-29 groups no relay enforces anything: a moderator's
 * approval only tells readers which posts count, and Sigil shows approved posts first.
 */
@Singleton
class Communities
    @Inject
    constructor(
        private val sync: NostrSync,
        private val router: OutboxRouter,
        private val refresh: NostrRefresh,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        suspend fun joined(account: PublicKey): List<CommunityRef> = listTags(account).mapNotNull(::refOf)

        /** Recently defined or updated communities, from the indexers, to discover. */
        suspend fun discover(): List<Community> {
            val found = mutableMapOf<CommunityRef, Pair<Long, Community>>()
            sync.fetch(relays(), listOf(Filter(kinds = listOf(KIND_COMMUNITY), limit = DISCOVER)), ingest = false) {
                keepNewest(found, it)
            }
            return found.values.sortedByDescending { it.first }.map { it.second }
        }

        suspend fun info(refs: List<CommunityRef>): Map<CommunityRef, Community> {
            if (refs.isEmpty()) return emptyMap()
            val found = mutableMapOf<CommunityRef, Pair<Long, Community>>()
            val filter =
                Filter(
                    kinds = listOf(KIND_COMMUNITY),
                    authors = refs.map { it.owner }.distinct(),
                    tags = mapOf("d" to refs.map { it.d }.distinct()),
                )
            sync.fetch(relays(refs.map { it.owner }), listOf(filter), ingest = false) { keepNewest(found, it) }
            return found.filterKeys { it in refs }.mapValues { it.value.second }
        }

        /** The community's latest posts, newest first, each marked approved or not. */
        suspend fun posts(community: Community): List<CommunityPost> {
            val address = community.ref.address
            val posts = mutableMapOf<String, Event>()
            val approved = mutableSetOf<String>()
            val filters =
                listOf(
                    Filter(kinds = listOf(KIND_COMMENT), tags = mapOf("A" to listOf(address)), limit = POSTS),
                    Filter(kinds = listOf(KIND_NOTE), tags = mapOf("a" to listOf(address)), limit = POSTS),
                    Filter(kinds = listOf(KIND_APPROVAL), tags = mapOf("a" to listOf(address)), limit = POSTS),
                )
            sync.fetch(where(community), filters, ingest = false) { event ->
                when (event.kind) {
                    KIND_APPROVAL -> {
                        if (event.pubKey in community.moderators) {
                            event.tags.filter { it.size > 1 && it[0] == "e" }.forEach { approved += it[1] }
                        }
                    }

                    else -> {
                        posts[event.id] = event
                    }
                }
            }
            runCatching { refresh.syncMissingProfiles(posts.values.map { it.pubKey }.distinct()) }
            return posts.values
                .mapNotNull { event ->
                    PublicKey.parse(event.pubKey)?.let {
                        CommunityPost(
                            event.id,
                            it,
                            event.createdAt,
                            event.content,
                            approved = event.id in approved || event.pubKey in community.moderators,
                        )
                    }
                }.sortedByDescending { it.createdAt }
        }

        /** A new top-level post (NIP-22 kind 1111 rooted at the community). */
        suspend fun post(
            community: Community,
            content: String,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val event =
                signer.sign<Event>(
                    now(),
                    KIND_COMMENT,
                    postTags(community.ref).map { it.toTypedArray() }.toTypedArray(),
                    content.trim(),
                )
            return publisher.publish(event, extraRelays = community.relays)
        }

        suspend fun join(ref: CommunityRef): PublishOutcome =
            editList { tags -> tags.filterNot { refOf(it) == ref } + listOf(listOf("a", ref.address)) }

        suspend fun leave(ref: CommunityRef): PublishOutcome = editList { tags -> tags.filterNot { refOf(it) == ref } }

        private suspend fun editList(edit: (List<List<String>>) -> List<List<String>>): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags = edit(listTags(account.key))
            val event = signer.sign<Event>(now(), KIND_LIST, tags.map { it.toTypedArray() }.toTypedArray(), "")
            return publisher.publish(event)
        }

        private suspend fun listTags(account: PublicKey): List<List<String>> {
            var newest: Event? = null
            val filter = Filter(authors = listOf(account.hex), kinds = listOf(KIND_LIST))
            sync.fetch(relays(listOf(account.hex)), listOf(filter), ingest = false) { event ->
                if (event.createdAt > (newest?.createdAt ?: -1)) newest = event
            }
            return newest?.tags?.map { it.toList() }.orEmpty()
        }

        private suspend fun relays(authors: List<String> = emptyList()): List<RelayUrl> =
            (DefaultRelays.indexers + DefaultRelays.starters + router.route(authors).keys).distinct()

        private suspend fun where(community: Community): List<RelayUrl> =
            (community.relays + relays(listOf(community.ref.owner))).distinct()

        companion object {
            const val KIND_COMMUNITY = 34550
            const val KIND_APPROVAL = 4550
            const val KIND_COMMENT = 1111
            const val KIND_LIST = 10004
            private const val KIND_NOTE = 1
            private const val DISCOVER = 60
            private const val POSTS = 200
            private const val MILLIS = 1000L

            /** NIP-22 root and parent are both the community for a top-level post. */
            fun postTags(ref: CommunityRef): List<List<String>> =
                listOf(
                    listOf("A", ref.address),
                    listOf("K", KIND_COMMUNITY.toString()),
                    listOf("P", ref.owner),
                    listOf("a", ref.address),
                    listOf("k", KIND_COMMUNITY.toString()),
                    listOf("p", ref.owner),
                )

            fun parse(event: Event): Community? {
                fun tag(name: String) = event.tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)
                val d = tag("d") ?: return null
                val moderators =
                    event.tags
                        .filter { it.size > 1 && it[0] == "p" && it.getOrNull(3)?.lowercase() == "moderator" }
                        .map { it[1] }
                        .toSet() + event.pubKey
                return Community(
                    ref = CommunityRef(event.pubKey, d),
                    name = tag("name")?.takeIf { it.isNotBlank() } ?: d,
                    description = tag("description")?.takeIf { it.isNotBlank() },
                    image = tag("image")?.takeIf { it.startsWith("https://") },
                    moderators = moderators,
                    relays = event.tags.filter { it.size > 1 && it[0] == "relay" }.mapNotNull { RelayUrl.parse(it[1]) },
                )
            }

            private fun keepNewest(
                found: MutableMap<CommunityRef, Pair<Long, Community>>,
                event: Event,
            ) {
                val community = parse(event) ?: return
                if (event.createdAt > (found[community.ref]?.first ?: -1)) {
                    found[community.ref] = event.createdAt to community
                }
            }

            private fun refOf(tag: List<String>): CommunityRef? =
                if (tag.size > 1 && tag[0] == "a") CommunityRef.parse(tag[1]) else null

            private fun now() = System.currentTimeMillis() / MILLIS
        }
    }
