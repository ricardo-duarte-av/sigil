package pt.aguiarvieira.sigil.core.data

import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.database.NoteRow
import pt.aguiarvieira.sigil.core.database.ProfileEntity
import pt.aguiarvieira.sigil.core.nostr.MachinePayload
import pt.aguiarvieira.sigil.core.nostr.MediaMeta
import pt.aguiarvieira.sigil.core.nostr.NoteMedia
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl

/** A note ready to show. A repost is a [Note] whose [reposted] holds the original (null until it arrives). */
data class Note(
    val id: String,
    val author: PublicKey,
    val authorName: String?,
    val authorPicture: String?,
    val createdAt: Long,
    val content: String,
    val rootId: String?,
    val replyToId: String?,
    val isRepost: Boolean,
    val reposted: Note?,
    /** The note's media metadata by URL (NIP-92 `imeta`). */
    val media: Map<String, MediaMeta> = emptyMap(),
    /** NIP-36: null for none, else the reason ("" when the author gave none). */
    val contentWarning: String? = null,
)

/** One relay of a NIP-65 list, and what the account uses it for. */
data class RelayEntry(
    val url: RelayUrl,
    val read: Boolean,
    val write: Boolean,
)

/** What the signed-in account has already done to notes, by note id. */
data class Interactions(
    val liked: Set<String> = emptySet(),
    val reposted: Set<String> = emptySet(),
    /** Notes the account has zapped (receipts seen). */
    val zapped: Set<String> = emptySet(),
    /** Sats zapped to each note, over the receipts the cache holds. */
    val zapSats: Map<String, Long> = emptyMap(),
    /** Notes in the account's bookmark list. */
    val bookmarked: Set<String> = emptySet(),
)

data class Profile(
    val key: PublicKey,
    /** Display name, falling back to the plain name. */
    val name: String?,
    /** The plain `name` field, shown as a handle when it differs from [name]. */
    val handle: String?,
    val picture: String?,
    val banner: String?,
    val about: String?,
    val nip05: String?,
    val lud16: String?,
    val website: String?,
)

internal fun NoteRow.toNote(): Note? {
    // Also hides machine payloads cached before they were filtered at ingest.
    if (repostedId == null && MachinePayload.matches(content)) return null
    val author = PublicKey.parse(pubkey) ?: return null
    val tagList = if (repostedId == null) EventIngestor.tagsFromJson(tags) else emptyList()
    return Note(
        id = id,
        author = author,
        authorName = authorName,
        authorPicture = authorPicture,
        createdAt = createdAt,
        content = content,
        rootId = rootId,
        replyToId = replyToId,
        isRepost = repostedId != null,
        reposted = repostedNote(),
        media = NoteMedia.imeta(tagList),
        contentWarning = NoteMedia.contentWarning(tagList),
    )
}

/** The reposted note, once it has arrived (the LEFT JOIN columns are all null until then). */
private fun NoteRow.repostedNote(): Note? {
    val id = repostedId ?: return null
    val key = rPubkey?.let(PublicKey::parse) ?: return null
    val content = rContent ?: return null
    val createdAt = rCreatedAt ?: return null
    val tags = rTags?.let(EventIngestor::tagsFromJson).orEmpty()
    return Note(
        id = id,
        author = key,
        authorName = rAuthorName,
        authorPicture = rAuthorPicture,
        createdAt = createdAt,
        content = content,
        rootId = null,
        replyToId = null,
        isRepost = false,
        reposted = null,
        media = NoteMedia.imeta(tags),
        contentWarning = NoteMedia.contentWarning(tags),
    )
}

internal fun ProfileEntity.toProfile(): Profile? =
    PublicKey.parse(pubkey)?.let { key ->
        Profile(
            key = key,
            name = displayName ?: name,
            handle = name?.takeIf { it != displayName },
            picture = picture,
            banner = banner,
            about = about,
            nip05 = nip05,
            lud16 = lud16,
            website = website,
        )
    }
