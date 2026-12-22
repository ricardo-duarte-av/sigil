package pt.aguiarvieira.sigil.core.database

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

// The local cache of what relays sent. Relays stay the source of truth: any table here can be
// dropped and refilled. Replaceable events (profiles, follow lists, relay lists) keep only the
// newest version per author, enforced in SQL by the upserts in [NostrDao].

/**
 * Text notes (kind 1) and reposts (kind 6/16). [rootId]/[replyToId] come from NIP-10 tags;
 * [repostedId] is a repost's target, itself stored as its own row when the repost carried it.
 */
@Entity(
    tableName = "notes",
    indices = [Index("createdAt"), Index("pubkey", "createdAt"), Index("rootId"), Index("replyToId")],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val pubkey: String,
    val kind: Int,
    val createdAt: Long,
    val content: String,
    /** The event's tags as NIP-01 JSON (an array of arrays). */
    val tags: String,
    val sig: String,
    val rootId: String?,
    val replyToId: String?,
    val repostedId: String?,
)

/** The newest kind-0 metadata per author, already parsed. */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val name: String?,
    val displayName: String?,
    val picture: String?,
    val banner: String?,
    val about: String?,
    val nip05: String?,
    val lud16: String?,
    val website: String?,
)

/**
 * The newest kind-3 follow list per author: followed pubkeys, newline-separated, plus the event's
 * full [tags] and [content] so a follow or unfollow can rewrite the list without dropping anything
 * another client put there.
 */
@Entity(tableName = "follow_lists")
data class FollowListEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val follows: String,
    val tags: String,
    val content: String,
)

/**
 * The newest NIP-51 mute list (kind 10000) per author: its public [tags] as JSON, and [content]
 * (other clients may keep private mutes there, encrypted) so an edit can keep it.
 */
@Entity(tableName = "mute_lists")
data class MuteListEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val tags: String,
    val content: String,
)

/**
 * The newest NIP-51 interests list (kind 10015) per author: followed hashtags among its public
 * [tags] (as JSON), with [content] kept for an edit as for mutes.
 */
@Entity(tableName = "interest_lists")
data class InterestListEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val tags: String,
    val content: String,
)

/**
 * A NIP-57 zap receipt (kind 9735): [msats] paid to [recipient] by [sender] (from the zap request
 * the receipt carries), for [noteId] when a note was zapped, with the sender's [comment].
 */
@Entity(tableName = "zaps", indices = [Index("noteId"), Index("recipient", "createdAt")])
data class ZapEntity(
    @PrimaryKey val id: String,
    val noteId: String?,
    val recipient: String,
    val sender: String?,
    val msats: Long,
    val comment: String,
    val createdAt: Long,
    /** Who signed the receipt: it counts only once that's the recipient's lightning service. */
    val signer: String = "",
    /** [signer] was checked against the recipient's LNURL `nostrPubkey` (NIP-57 appendix F). */
    val verified: Boolean = false,
)

/** A NIP-09 deletion: [id] was retracted by its author, [pubkey]. Kept so a relay can't bring it back. */
@Entity(tableName = "deletions")
data class DeletionEntity(
    @PrimaryKey val id: String,
    val pubkey: String,
)

/** Sats zapped to one note, summed over its receipts. */
data class ZapTotal(
    val noteId: String,
    val msats: Long,
)

/** The newest NIP-51 bookmark list (kind 10003) per author: its public [tags] as JSON, and [content]. */
@Entity(tableName = "bookmark_lists")
data class BookmarkListEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val tags: String,
    val content: String,
)

/** The newest NIP-65 relay list (kind 10002) per author: relay URLs, newline-separated. */
@Entity(tableName = "relay_lists")
data class RelayListEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val read: String,
    val write: String,
)

/** A NIP-25 reaction (kind 7) to a note; [noteAuthor] is the reacted note's author (its `p` tag). */
@Entity(tableName = "reactions", indices = [Index("noteId"), Index("pubkey", "noteId"), Index("noteAuthor")])
data class ReactionEntity(
    @PrimaryKey val id: String,
    val pubkey: String,
    val noteId: String,
    val content: String,
    val createdAt: Long,
    val noteAuthor: String? = null,
    /** A custom emoji's image (NIP-30), when [content] is its `:shortcode:`. */
    val emojiUrl: String? = null,
)

/** One of an account's reactions: to which note, with what. */
data class ReactionRow(
    val noteId: String,
    val content: String,
    val emojiUrl: String?,
)

/** How many people reacted to a note with one emoji. */
data class ReactionCount(
    val content: String,
    val emojiUrl: String?,
    val count: Int,
)

/**
 * An event this app signed that no relay has accepted yet: the publish queue. [relays] are the
 * ones it should go to, newline-separated. Retried until a relay takes it or it runs out of tries.
 */
@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val id: String,
    val json: String,
    val relays: String,
    val createdAt: Long,
    val attempts: Int,
)

/** A NIP-17 DM inbox list (kind 10050): where an author wants gift wraps delivered, newline-separated. */
@Entity(tableName = "dm_relay_lists")
data class DmRelayListEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val relays: String,
)

/**
 * A NIP-59 gift wrap (kind 1059) as received, still encrypted. [state] says whether it has been
 * opened into a [MessageEntity], is waiting for the signer, or can't be opened.
 */
@Entity(tableName = "gift_wraps", indices = [Index("state"), Index("createdAt")])
data class GiftWrapEntity(
    @PrimaryKey val id: String,
    val json: String,
    val createdAt: Long,
    val state: Int,
    /** The message it opened into, once [OPENED]. */
    val messageId: String? = null,
    /** Already announced in a system notification, or seen on the Messages screen. */
    val announced: Boolean = false,
) {
    companion object {
        const val PENDING = 0
        const val OPENED = 1
        const val UNREADABLE = 2
    }
}

/**
 * An opened NIP-17 message (the kind-14 rumor). [room] identifies the conversation: the other
 * participants' keys, sorted and comma-separated (the account's own key for notes to self).
 */
@Entity(tableName = "messages", indices = [Index("room", "createdAt")])
data class MessageEntity(
    @PrimaryKey val id: String,
    val room: String,
    val sender: String,
    val createdAt: Long,
    val content: String,
    val replyTo: String?,
    /** The user has had the conversation open since it arrived (always true for their own). */
    val seen: Boolean = true,
    /** 14 for text; 15 for an encrypted file, whose URL is [content] and whose key is in [tags]. */
    val kind: Int = 14,
    /** The message's tags as JSON (a file's type, key, nonce, size, dimensions). */
    val tags: String = "[]",
)

/** One person's reaction to a private message (a gift-wrapped kind 7): their newest counts. */
@Entity(tableName = "message_reactions", primaryKeys = ["messageId", "sender"])
data class MessageReactionEntity(
    val messageId: String,
    val sender: String,
    val content: String,
    val createdAt: Long,
)

/** The newest message of a conversation, for the conversation list, and how many are unseen. */
data class RoomRow(
    val room: String,
    val sender: String,
    val content: String,
    val createdAt: Long,
    val unread: Int,
)

/**
 * Something that happened to the account: a reply or mention ([kind] 1), a repost (6, 16) or a
 * reaction (7) by [actor]. [noteId] is the note it's about (the reply itself, for kind 1).
 */
data class NotificationRow(
    val id: String,
    val kind: Int,
    val actor: String,
    val createdAt: Long,
    val noteId: String?,
    val content: String,
    val actorName: String?,
    val actorPicture: String?,
    val noteContent: String?,
    /** For zaps (kind 9735): how much, in millisats; 0 otherwise. */
    val msats: Long = 0,
    /** An anonymous zap: [actor] is then the lightning service that signed its receipt, not the sender. */
    val anonymous: Boolean = false,
)

/** A NIP-23 long-form article: the newest version per author and `d` tag. */
@Entity(tableName = "articles", indices = [Index("pubkey", "publishedAt")])
data class ArticleEntity(
    @PrimaryKey val address: String,
    val id: String,
    val pubkey: String,
    val d: String,
    val createdAt: Long,
    /** When it was first published (its `published_at`), else [createdAt]. */
    val publishedAt: Long,
    val title: String?,
    val summary: String?,
    val image: String?,
    /** Markdown. */
    val content: String,
    /** Its `t` tags, one per line. */
    val hashtags: String,
)

/** A NIP-51 follow set (kind 30000): a named list of people, the newest version per `d` tag. */
@Entity(tableName = "people_lists", indices = [Index("pubkey")])
data class PeopleListEntity(
    @PrimaryKey val address: String,
    val pubkey: String,
    val d: String,
    val createdAt: Long,
    val title: String,
    /** Member keys (hex), one per line, in list order. */
    val members: String,
    /** The whole tag list as JSON, so edits keep what Sigil doesn't show. */
    val tags: String,
    val content: String,
)

/** One person's answer to a NIP-88 poll: their newest response (kind 1018) counts. */
@Entity(tableName = "poll_votes", primaryKeys = ["pollId", "pubkey"])
data class PollVoteEntity(
    val pollId: String,
    val pubkey: String,
    val createdAt: Long,
    /** The option ids picked, one per line. */
    val options: String,
)
