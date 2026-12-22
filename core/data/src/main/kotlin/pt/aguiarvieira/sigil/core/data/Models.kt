package pt.aguiarvieira.sigil.core.data

import pt.aguiarvieira.sigil.core.data.poll.Highlight
import pt.aguiarvieira.sigil.core.data.poll.NoteKinds
import pt.aguiarvieira.sigil.core.data.poll.Poll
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
    /** A NIP-88 poll's choices, when the note is one. */
    val poll: Poll? = null,
    /** Where a NIP-84 highlight came from, when the note is one. */
    val highlight: Highlight? = null,
)

/** One relay of a NIP-65 list, and what the account uses it for. */
data class RelayEntry(
    val url: RelayUrl,
    val read: Boolean,
    val write: Boolean,
)

/** What the signed-in account has already done to notes, by note id. */
data class Interactions(
    /** The account's reaction to each note it reacted to. */
    val reactions: Map<String, Reaction> = emptyMap(),
    val reposted: Set<String> = emptySet(),
    /** Notes the account has zapped (receipts seen). */
    val zapped: Set<String> = emptySet(),
    /** Sats zapped to each note, over the receipts the cache holds. */
    val zapSats: Map<String, Long> = emptyMap(),
    /** Notes in the account's bookmark list. */
    val bookmarked: Set<String> = emptySet(),
) {
    val liked: Set<String> get() = reactions.keys
}

/**
 * A NIP-25 reaction: `+` (a like), an emoji, or a NIP-30 custom emoji's `:shortcode:` with its
 * image.
 */
data class Reaction(
    val content: String,
    val emojiUrl: String? = null,
) {
    /** A plain like (`+`, or empty as some clients send it): shown as the heart. */
    val isLike: Boolean get() = content == "+" || content.isEmpty()

    /** The custom emoji's shortcode, without the colons. */
    val shortcode: String? get() = emojiUrl?.let { content.removeSurrounding(":") }

    companion object {
        val Like = Reaction("+")

        fun custom(emoji: CustomEmoji) = Reaction(":${emoji.shortcode}:", emoji.url)
    }
}

/** A NIP-30 custom emoji: `:shortcode:` drawn as [url]. */
data class CustomEmoji(
    val shortcode: String,
    val url: String,
)

/** How many people reacted to a note with [reaction]. */
data class ReactionTally(
    val reaction: Reaction,
    val count: Int,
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
    val stored = if (repostedId == null) EventIngestor.tagsFromJson(tags) else emptyList()
    val (text, tagList) =
        when (kind) {
            NoteKinds.KIND_FILE -> NoteKinds.file(content, stored)
            in NoteKinds.MEDIA_POST_KINDS -> NoteKinds.mediaPost(kind, content, stored) to stored
            else -> content to stored
        }
    return Note(
        id = id,
        author = author,
        authorName = authorName,
        authorPicture = authorPicture,
        createdAt = createdAt,
        content = text,
        rootId = rootId,
        replyToId = replyToId,
        isRepost = repostedId != null,
        reposted = repostedNote(),
        media = NoteMedia.imeta(tagList),
        contentWarning = NoteMedia.contentWarning(tagList),
        poll = if (kind == NoteKinds.KIND_POLL) NoteKinds.poll(tagList) else null,
        highlight = if (kind == NoteKinds.KIND_HIGHLIGHT) NoteKinds.highlight(tagList) else null,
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
