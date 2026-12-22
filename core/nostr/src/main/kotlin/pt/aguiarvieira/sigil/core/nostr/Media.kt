package pt.aguiarvieira.sigil.core.nostr

/** What a note says about one of its media files (NIP-92 `imeta`). Unknown values are null. */
data class MediaMeta(
    val url: String,
    val mime: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val blurhash: String? = null,
    val alt: String? = null,
) {
    val isVideo: Boolean get() = mime?.startsWith("video/") == true
    val isImage: Boolean get() = mime?.startsWith("image/") == true

    /** Width over height, when the note gave sensible dimensions. */
    val aspectRatio: Float?
        get() {
            val w = width ?: return null
            val h = height ?: return null
            return if (w > 0 && h > 0) w.toFloat() / h else null
        }
}

/** A note's media metadata (NIP-92) and content warning (NIP-36), read from its tags. */
object NoteMedia {
    /** `imeta` tags by URL. Each value is "key value" with the key up to the first space. */
    fun imeta(tags: List<List<String>>): Map<String, MediaMeta> =
        tags
            .filter { it.firstOrNull() == "imeta" }
            .mapNotNull { tag ->
                val fields =
                    tag.drop(1).mapNotNull { entry ->
                        val space = entry.indexOf(' ')
                        if (space <= 0) null else entry.substring(0, space) to entry.substring(space + 1).trim()
                    }
                val values = fields.groupBy({ it.first }, { it.second }).mapValues { it.value.first() }
                val url = values["url"] ?: return@mapNotNull null
                val (width, height) = dimensions(values["dim"])
                MediaMeta(
                    url = url,
                    mime = values["m"]?.lowercase(),
                    width = width,
                    height = height,
                    blurhash = values["blurhash"]?.takeIf { it.length >= MIN_BLURHASH },
                    alt = values["alt"]?.takeIf { it.isNotBlank() },
                )
            }.associateBy { it.url }

    /** NIP-36: null when the note has no warning, else its reason ("" when none was given). */
    fun contentWarning(tags: List<List<String>>): String? =
        tags.firstOrNull { it.firstOrNull() == "content-warning" }?.let { it.getOrNull(1)?.trim().orEmpty() }

    private fun dimensions(dim: String?): Pair<Int?, Int?> {
        val parts = dim?.lowercase()?.split('x') ?: return null to null
        if (parts.size != 2) return null to null
        return parts[0].trim().toIntOrNull() to parts[1].trim().toIntOrNull()
    }

    private const val MIN_BLURHASH = 6
}
