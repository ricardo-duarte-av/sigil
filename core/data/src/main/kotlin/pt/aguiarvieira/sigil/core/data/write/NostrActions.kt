package pt.aguiarvieira.sigil.core.data.write

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pt.aguiarvieira.sigil.core.data.Interests
import pt.aguiarvieira.sigil.core.data.MuteTarget
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.PrivateBookmarks
import pt.aguiarvieira.sigil.core.data.PrivateMutes
import pt.aguiarvieira.sigil.core.data.Reaction
import pt.aguiarvieira.sigil.core.data.RelayEntry
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.settings.Settings
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_BOOKMARKS
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_DELETION
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_FOLLOWS
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_INTERESTS
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_METADATA
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_MUTE_LIST
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_NOTE
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_REACTION
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_RELAY_LIST
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_REPOST
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.NoteEntity
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the signed-in account can do: post, reply, react, repost, follow and unfollow. Each builds
 * the event (NIP-01/10/18/25/02 tags), has the account's signer sign it, and hands it to [Publisher].
 *
 * @throws ReadOnlyAccountException for an account added with only a public key.
 */
@Singleton
class NostrActions
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val dao: NostrDao,
        private val publisher: Publisher,
        private val refresh: NostrRefresh,
        private val privateMutes: PrivateMutes,
        private val privateBookmarks: PrivateBookmarks,
        private val settings: Settings,
    ) {
        /**
         * A new note, or a reply to [replyToId] when given. [extraTags]: e.g. `imeta` for uploads,
         * or a poll's options when [kind] is a NIP-88 poll.
         */
        suspend fun post(
            content: String,
            replyToId: String? = null,
            extraTags: List<List<String>> = emptyList(),
            kind: Int = KIND_NOTE,
        ): PublishOutcome {
            val parent = replyToId?.let { dao.noteEntity(it) }
            val tags = NoteTags.forContent(content) + (parent?.let(NoteTags::replyTo) ?: emptyList()) + extraTags
            return sign(kind, NoteTags.distinctTags(tags), content)
        }

        /** A NIP-25 reaction to [noteId]: a like, an emoji, or a custom emoji (with its NIP-30 tag). */
        suspend fun react(
            noteId: String,
            reaction: Reaction = Reaction.Like,
        ): PublishOutcome {
            val note = dao.noteEntity(noteId) ?: error("Unknown note $noteId")
            val tags =
                listOfNotNull(
                    listOf("e", note.id, "", note.pubkey),
                    listOf("p", note.pubkey),
                    listOf("k", note.kind.toString()),
                    reaction.emojiUrl?.let { listOf("emoji", reaction.shortcode.orEmpty(), it) },
                )
            return sign(KIND_REACTION, tags, reaction.content)
        }

        /**
         * NIP-09: asks relays to delete the account's own [noteId]. Publishing it also drops the note
         * here (the deletion is ingested like any other), and keeps it from coming back.
         */
        suspend fun delete(noteId: String): PublishOutcome {
            val note = dao.noteEntity(noteId) ?: error("Unknown note $noteId")
            return sign(KIND_DELETION, listOf(listOf("e", note.id), listOf("k", note.kind.toString())), "")
        }

        /** NIP-18 repost of [noteId], carrying the note itself so readers needn't fetch it. */
        suspend fun repost(noteId: String): PublishOutcome {
            val note = dao.noteEntity(noteId) ?: error("Unknown note $noteId")
            val tags = listOf(listOf("e", note.id, ""), listOf("p", note.pubkey))
            return sign(KIND_REPOST, tags, note.toEvent().toJson())
        }

        /**
         * Publishes [relays] as the account's NIP-65 list (kind 10002): to the old write relays (the
         * publisher routes by the list it had), the new ones, and the indexers.
         */
        suspend fun publishRelayList(relays: List<RelayEntry>): PublishOutcome {
            val tags =
                relays.filter { it.read || it.write }.map { relay ->
                    when {
                        relay.read && relay.write -> listOf("r", relay.url.value)
                        relay.read -> listOf("r", relay.url.value, "read")
                        else -> listOf("r", relay.url.value, "write")
                    }
                }
            return sign(KIND_RELAY_LIST, tags, "", relays.filter { it.write }.map { it.url })
        }

        /** A first kind-0 profile for a new account: just its name. */
        suspend fun publishNewProfile(name: String): PublishOutcome {
            val content =
                buildJsonObject {
                    put("name", name)
                    put("display_name", name)
                }.toString()
            return sign(KIND_METADATA, emptyList(), content)
        }

        /**
         * Adds [target] to the account's NIP-51 mute list (kind 10000), keeping all else in it: to
         * its encrypted part when mutes are kept private.
         */
        suspend fun mute(target: MuteTarget): PublishOutcome {
            val tag = listOf(target.tag, target.value)
            if (!settings.values.first().privateMutes) {
                return editList(KIND_MUTE_LIST, muteList) { tags -> tags + listOf(tag) }
            }
            return editList(
                KIND_MUTE_LIST,
                muteList,
                content = { account, content -> privateMutes.with(account, content, tag) },
            ) { tags -> tags }
        }

        /** Removes [targets] from the mute list, public and private (encrypted) parts alike. */
        suspend fun unmute(vararg targets: MuteTarget): PublishOutcome {
            val matches = { tag: List<String> ->
                targets.any { tag.size > 1 && tag[0] == it.tag && tag[1] == it.value }
            }
            return editList(
                KIND_MUTE_LIST,
                muteList,
                content = { account, content -> privateMutes.without(account, content, matches) },
            ) { tags -> tags.filterNot(matches) }
        }

        /** Follows or unfollows a hashtag: the NIP-51 interests list's `t` tags. */
        suspend fun followHashtag(
            tag: String,
            follow: Boolean,
        ) = editList(KIND_INTERESTS, interestList) { tags ->
            if (follow) Interests.follow(tags, tag) else Interests.unfollow(tags, tag)
        }

        /**
         * Adds [noteId] to (or removes it from) the account's NIP-51 bookmark list (kind 10003): to its
         * encrypted part when bookmarks are kept private. Removing takes it out of both parts.
         */
        suspend fun bookmark(
            noteId: String,
            add: Boolean,
        ): PublishOutcome {
            val tag = listOf("e", noteId)
            val matches = { other: List<String> -> other.size > 1 && other[0] == "e" && other[1] == noteId }
            val secret = add && settings.values.first().privateBookmarks
            return editList(
                KIND_BOOKMARKS,
                bookmarkList,
                content = { account, content ->
                    if (secret) {
                        privateBookmarks.with(
                            account,
                            content,
                            tag
                        )
                    } else {
                        privateBookmarks.without(account, content, matches)
                    }
                },
            ) { tags -> tags.filterNot(matches) + if (add && !secret) listOf(tag) else emptyList() }
        }

        /** Follows [keys] (one, or many from a follow pack), skipping those already followed. */
        suspend fun follow(keys: Collection<PublicKey>) =
            editList(KIND_FOLLOWS, followList) { tags ->
                tags + keys.filter { key -> tags.none { it.isPTagFor(key.hex) } }.map { listOf("p", it.hex) }
            }

        suspend fun unfollow(key: PublicKey) =
            editList(KIND_FOLLOWS, followList) { tags -> tags.filterNot { it.isPTagFor(key.hex) } }

        /**
         * Rewrites a replaceable list (follows, mutes, interests). Such an event replaces the whole
         * list, so it starts from the newest one the relays have (fetched first), keeping every tag
         * and the content it had (other clients keep private, encrypted entries there).
         */
        private suspend fun editList(
            kind: Int,
            load: suspend (String) -> StoredList?,
            content: suspend (Account, String) -> String = { _, same -> same },
            edit: (List<List<String>>) -> List<List<String>>,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            refresh.syncAccount(account.key)
            val current = load(account.key.hex)
            val tags = current?.let { EventIngestor.tagsFromJson(it.tags) }.orEmpty()
            return sign(kind, NoteTags.distinctTags(edit(tags)), content(account, current?.content.orEmpty()))
        }

        private val followList: suspend (String) -> StoredList? =
            { me -> dao.followListNow(me)?.let { StoredList(it.tags, it.content) } }
        private val muteList: suspend (String) -> StoredList? =
            { me -> dao.muteListNow(me)?.let { StoredList(it.tags, it.content) } }
        private val interestList: suspend (String) -> StoredList? =
            { me -> dao.interestListNow(me)?.let { StoredList(it.tags, it.content) } }
        private val bookmarkList: suspend (String) -> StoredList? =
            { me -> dao.bookmarkListNow(me)?.let { StoredList(it.tags, it.content) } }

        private suspend fun sign(
            kind: Int,
            tags: List<List<String>>,
            content: String,
            extraRelays: List<RelayUrl> = emptyList(),
        ): PublishOutcome {
            val signer = signer()
            val event =
                signer.sign<Event>(
                    createdAt = System.currentTimeMillis() / MILLIS,
                    kind = kind,
                    tags = tags.map { it.toTypedArray() }.toTypedArray(),
                    content = content,
                )
            return publisher.publish(event, extraRelays)
        }

        private suspend fun signer(): NostrSigner {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            return signers.signerFor(account) ?: throw ReadOnlyAccountException()
        }

        private companion object {
            const val MILLIS = 1000L
        }
    }

/** A cached replaceable list as an edit needs it: its tags (JSON) and its content. */
private class StoredList(
    val tags: String,
    val content: String,
)

private fun List<String>.isPTagFor(hex: String) = size > 1 && this[0] == "p" && this[1] == hex

private fun NoteEntity.toEvent(): Event =
    Event(
        id = id,
        pubKey = pubkey,
        createdAt = createdAt,
        kind = kind,
        tags = EventIngestor.tagsFromJson(tags).map { it.toTypedArray() }.toTypedArray(),
        content = content,
        sig = sig,
    )
