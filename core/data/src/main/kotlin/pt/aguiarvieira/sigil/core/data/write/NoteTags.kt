package pt.aguiarvieira.sigil.core.data.write

import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.database.NoteEntity
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.NostrContent

/** The tags a new note carries, from its text and what it replies to. Pure, for testing. */
object NoteTags {
    private val HASHTAG = Regex("""(?<![\p{L}\p{N}_&/#])#([\p{L}\p{N}_]{1,64})""")

    /** NIP-27 `p` tags for mentions, NIP-18 `q` tags for quoted notes, `t` tags for hashtags. */
    fun forContent(content: String): List<List<String>> {
        val parts = NostrContent.parse(content)
        val mentions = parts.filterIsInstance<ContentPart.Mention>().map { listOf("p", it.key.hex) }
        val quotes =
            parts.filterIsInstance<ContentPart.Quote>().map { quote ->
                listOfNotNull("q", quote.noteId, "", quote.author?.hex)
            }
        val text = parts.filterIsInstance<ContentPart.Text>().joinToString(" ") { it.text }
        val hashtags = HASHTAG.findAll(text).map { listOf("t", it.groupValues[1].lowercase()) }.toList()
        return mentions + quotes + hashtags
    }

    /**
     * NIP-10 marked tags for a reply to [parent]: the thread's root, the parent itself when it isn't
     * the root, and a `p` tag for the parent's author and everyone the parent tagged.
     */
    fun replyTo(parent: NoteEntity): List<List<String>> {
        val parentTags = EventIngestor.tagsFromJson(parent.tags)
        val root = parent.rootId
        val events =
            if (root == null || root == parent.id) {
                listOf(listOf("e", parent.id, "", "root", parent.pubkey))
            } else {
                listOf(listOf("e", root, "", "root"), listOf("e", parent.id, "", "reply", parent.pubkey))
            }
        val people =
            (listOf(parent.pubkey) + parentTags.filter { it.size > 1 && it[0] == "p" }.map { it[1] })
                .distinct()
                .map { listOf("p", it) }
        return events + people
    }

    /** Drops repeats: one `p` tag per key, otherwise exact duplicates. */
    fun distinctTags(tags: List<List<String>>): List<List<String>> =
        tags.distinctBy { tag -> if (tag.firstOrNull() == "p") "p:${tag.getOrNull(1)}" else tag.joinToString("\u0000") }
}
