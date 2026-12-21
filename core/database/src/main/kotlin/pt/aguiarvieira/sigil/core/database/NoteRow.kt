package pt.aguiarvieira.sigil.core.database

/**
 * A note as lists show it: the note with its author's name and picture and, for a repost, the
 * reposted note and its author (all null while that note hasn't arrived).
 */
data class NoteRow(
    val id: String,
    val pubkey: String,
    val kind: Int,
    val createdAt: Long,
    val content: String,
    val tags: String,
    val rootId: String?,
    val replyToId: String?,
    val authorName: String?,
    val authorPicture: String?,
    val repostedId: String?,
    val rPubkey: String?,
    val rCreatedAt: Long?,
    val rContent: String?,
    val rTags: String?,
    val rAuthorName: String?,
    val rAuthorPicture: String?,
)
