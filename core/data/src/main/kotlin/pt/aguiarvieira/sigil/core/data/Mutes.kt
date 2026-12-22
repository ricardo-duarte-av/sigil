package pt.aguiarvieira.sigil.core.data

/**
 * What the account muted (NIP-51 kind 10000, public part): people, hashtags, words and threads.
 * Private mutes other clients encrypted into the list's content aren't read yet.
 */
data class Mutes(
    val people: Set<String> = emptySet(),
    val hashtags: Set<String> = emptySet(),
    val words: Set<String> = emptySet(),
    val threads: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = people.isEmpty() && hashtags.isEmpty() && words.isEmpty() && threads.isEmpty()

    /** Whether [note] (or, for a repost, the note it carries) should stay out of sight. */
    fun hides(note: Note): Boolean =
        !isEmpty &&
            (
                note.author.hex in people ||
                    note.reposted?.let(::hides) == true ||
                    note.id in threads ||
                    note.rootId in threads ||
                    mutedText(note.content.lowercase())
            )

    private fun mutedText(text: String): Boolean =
        words.any { it in text } ||
            (hashtags.isNotEmpty() && HASHTAG.findAll(text).any { it.groupValues[1] in hashtags })

    companion object {
        private val HASHTAG = Regex("""#([\p{L}\p{N}_]+)""")

        /** The mutes in a kind-10000 list's tags. */
        fun from(tags: List<List<String>>): Mutes {
            fun values(name: String) =
                tags
                    .filter { it.size > 1 && it[0] == name && it[1].isNotBlank() }
                    .map { it[1] }
            return Mutes(
                people = values("p").toSet(),
                hashtags = values("t").map { it.lowercase() }.toSet(),
                words = values("word").map { it.lowercase() }.toSet(),
                threads = values("e").toSet(),
            )
        }
    }
}

/** Something to mute or unmute: the NIP-51 tag that says so. */
sealed class MuteTarget(
    val tag: String,
    val value: String,
) {
    class Person(
        hex: String,
    ) : MuteTarget("p", hex)

    class Hashtag(
        tag: String,
    ) : MuteTarget("t", tag.removePrefix("#").lowercase())

    class Word(
        word: String,
    ) : MuteTarget("word", word.lowercase())

    class Thread(
        rootId: String,
    ) : MuteTarget("e", rootId)
}
