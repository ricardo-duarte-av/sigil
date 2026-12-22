package pt.aguiarvieira.sigil.core.data.poll

/** One choice of a poll. */
data class PollOption(
    val id: String,
    val label: String,
)

/** A NIP-88 poll (kind 1068): the note's content is the question. */
data class Poll(
    val options: List<PollOption>,
    val multiple: Boolean,
    /** When voting closes (epoch seconds), if it does. */
    val endsAt: Long?,
    /** Where the votes go and are read from. */
    val relays: List<String>,
)

/** A NIP-84 highlight (kind 9802): the note's content is the passage. */
data class Highlight(
    /** A web page it came from (`r`), if any. */
    val url: String?,
    /** A note (`e`) or article (`a`, "30023:<pubkey>:<d>") it came from, if any. */
    val eventId: String?,
    val address: String?,
    /** The highlighter's own words about it, if any. */
    val comment: String?,
)

/** Kinds beyond plain notes that feeds show: polls and highlights. */
object NoteKinds {
    const val KIND_POLL = 1068
    const val KIND_POLL_RESPONSE = 1018
    const val KIND_HIGHLIGHT = 9802

    /** NIP-94 file metadata: a file shared with its description. */
    const val KIND_FILE = 1063
    private val FILE_FIELDS = setOf("url", "m", "dim", "blurhash", "alt")

    /** NIP-68 picture posts (Olas and the like): one or more images, each with an `imeta` tag. */
    const val KIND_PICTURE = 20

    /** NIP-71 video posts, normal and short (portrait) ones. */
    const val KIND_VIDEO = 21
    const val KIND_SHORT_VIDEO = 22

    /** Kinds whose media lives only in `imeta` tags, shown as notes by [mediaPost]. */
    val MEDIA_POST_KINDS = setOf(KIND_PICTURE, KIND_VIDEO, KIND_SHORT_VIDEO)
    private const val MAX_OPTIONS = 20

    fun poll(tags: List<List<String>>): Poll? {
        val options =
            tags
                .filter { it.size > 2 && it[0] == "option" && it[1].isNotBlank() }
                .map { PollOption(it[1], it[2]) }
                .distinctBy { it.id }
                .take(MAX_OPTIONS)
        if (options.size < 2) return null
        return Poll(
            options = options,
            multiple = tags.firstOrNull { it.size > 1 && it[0] == "polltype" }?.get(1) == "multiplechoice",
            endsAt = tags.firstOrNull { it.size > 1 && it[0] == "endsAt" }?.get(1)?.toLongOrNull(),
            relays = tags.filter { it.size > 1 && it[0] == "relay" }.map { it[1] }.distinct(),
        )
    }

    /**
     * A kind-1063 file as a note's content and tags: the description, then the file's URL (so it
     * shows like any attachment), with its metadata as an `imeta` tag.
     */
    fun file(
        content: String,
        tags: List<List<String>>,
    ): Pair<String, List<List<String>>> {
        val fields = tags.filter { it.size > 1 && it[0] in FILE_FIELDS }
        val url = fields.firstOrNull { it[0] == "url" }?.get(1) ?: return content to tags
        val text = listOf(content.trim(), url).filter { it.isNotEmpty() }.joinToString("\n\n")
        return text to tags + listOf(listOf("imeta") + fields.map { "${it[0]} ${it[1]}" })
    }

    /**
     * A picture or video post as a note's content: its title, its description, then the URL of
     * each picture (or of the video's first variant: the others are the same video in other
     * sizes), so they show like any attachment. The `imeta` tags already describe them.
     */
    fun mediaPost(
        kind: Int,
        content: String,
        tags: List<List<String>>,
    ): String {
        val urls =
            tags
                .filter { it.firstOrNull() == "imeta" }
                .mapNotNull { tag ->
                    tag
                        .drop(1)
                        .firstOrNull { it.startsWith("url ") }
                        ?.substringAfter(' ')
                        ?.trim()
                }.filter { it.startsWith("https://") || it.startsWith("http://") }
                .distinct()
                .let { if (kind == KIND_PICTURE) it else it.take(1) }
                .filter { it !in content }
        val title =
            tags
                .firstOrNull { it.size > 1 && it[0] == "title" }
                ?.get(1)
                ?.trim()
                .orEmpty()
        val description = content.trim().takeUnless { it == title }.orEmpty()
        return (listOf(title, description) + urls).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    fun highlight(tags: List<List<String>>): Highlight {
        fun first(name: String) = tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)?.takeIf { it.isNotBlank() }
        return Highlight(
            url = first("r")?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
            eventId = first("e"),
            address = first("a"),
            comment = first("comment"),
        )
    }

    /** The options a response (kind 1018) picks: one, or several for a multiple-choice poll. */
    fun responses(
        tags: List<List<String>>,
        multiple: Boolean,
    ): List<String> {
        val picked = tags.filter { it.size > 1 && it[0] == "response" }.map { it[1] }.distinct()
        return if (multiple) picked else picked.take(1)
    }
}
