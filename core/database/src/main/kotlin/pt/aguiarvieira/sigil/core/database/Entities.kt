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

/** The newest NIP-65 relay list (kind 10002) per author: relay URLs, newline-separated. */
@Entity(tableName = "relay_lists")
data class RelayListEntity(
    @PrimaryKey val pubkey: String,
    val createdAt: Long,
    val read: String,
    val write: String,
)

/** A NIP-25 reaction (kind 7) to a note. */
@Entity(tableName = "reactions", indices = [Index("noteId"), Index("pubkey", "noteId")])
data class ReactionEntity(
    @PrimaryKey val id: String,
    val pubkey: String,
    val noteId: String,
    val content: String,
    val createdAt: Long,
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
