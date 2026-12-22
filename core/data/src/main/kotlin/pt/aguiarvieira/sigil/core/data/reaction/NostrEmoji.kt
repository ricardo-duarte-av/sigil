package pt.aguiarvieira.sigil.core.data.reaction

import pt.aguiarvieira.sigil.core.data.CustomEmoji

/** NIP-30 tags: `["emoji", shortcode, url]`, and `["a", "30030:<pubkey>:<d>"]` set references. */
object NostrEmoji {
    private val SHORTCODE = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val HEX = Regex("^[0-9a-f]{64}$")
    private const val ADDRESS_PARTS = 3
    private const val KIND_EMOJI_SET = "30030"

    /** The custom emoji in [tags]: valid shortcodes with https images. */
    fun emoji(tags: List<List<String>>): List<CustomEmoji> =
        tags
            .filter { it.size > 2 && it[0] == "emoji" && SHORTCODE.matches(it[1]) && it[2].startsWith("https://") }
            .map { CustomEmoji(it[1], it[2]) }

    /** The emoji sets (author, `d`) an emoji list names. */
    fun setAddresses(tags: List<List<String>>): List<Pair<String, String>> =
        tags
            .filter { it.size > 1 && it[0] == "a" }
            .mapNotNull { tag ->
                val parts = tag[1].split(":", limit = ADDRESS_PARTS)
                val isSet = parts.size == ADDRESS_PARTS && parts[0] == KIND_EMOJI_SET && HEX.matches(parts[1])
                if (isSet) parts[1] to parts[2] else null
            }

    /** The image of a reaction's custom emoji: [content] is `:shortcode:` and [tags] name it. */
    fun reactionImage(
        content: String,
        tags: List<List<String>>,
    ): String? {
        if (!content.startsWith(":") || !content.endsWith(":")) return null
        val shortcode = content.removeSurrounding(":").takeIf { it.isNotEmpty() } ?: return null
        return emoji(tags).firstOrNull { it.shortcode == shortcode }?.url
    }
}
