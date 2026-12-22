package pt.aguiarvieira.sigil.core.data

/** The NIP-51 interests list (kind 10015): followed hashtags are its `t` tags. */
object Interests {
    /** `#Wallpapers` and `wallpapers ` are the same tag: `t` tags are lowercase, without `#`. */
    fun normalize(tag: String): String = tag.trim().removePrefix("#").lowercase()

    /** The followed hashtags among a list's [tags], in list order, without duplicates. */
    fun hashtags(tags: List<List<String>>): List<String> =
        tags
            .filter { it.size > 1 && it[0] == "t" }
            .map { normalize(it[1]) }
            .filter(String::isNotEmpty)
            .distinct()

    /** [tags] with [tag] added at the end, unless it's there already. */
    fun follow(
        tags: List<List<String>>,
        tag: String,
    ): List<List<String>> = if (isFollowing(tags, tag)) tags else tags + listOf(listOf("t", normalize(tag)))

    /** [tags] without [tag] (in any case); every other tag, `a` references to sets included, stays. */
    fun unfollow(
        tags: List<List<String>>,
        tag: String,
    ): List<List<String>> = tags.filterNot { it.isTTagFor(normalize(tag)) }

    private fun isFollowing(
        tags: List<List<String>>,
        tag: String,
    ) = tags.any { it.isTTagFor(normalize(tag)) }

    private fun List<String>.isTTagFor(tag: String) = size > 1 && this[0] == "t" && normalize(this[1]) == tag
}
