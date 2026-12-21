package pt.aguiarvieira.sigil.core.data.write

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.aguiarvieira.sigil.core.database.NoteEntity

class NoteTagsTest {
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val carol = "c".repeat(64)
    private val npub = "npub10elfcs4fr0l0r8af98jlmgdh9c8tcxjvz9qkw038js35mp4dma8qzvjptg"
    private val npubHex = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"

    private fun note(
        id: String,
        pubkey: String,
        rootId: String? = null,
        tags: String = "[]",
    ) = NoteEntity(id, pubkey, 1, 0, "", tags, "", rootId, null, null)

    @Test
    fun `mentions and hashtags become tags`() {
        val tags = NoteTags.forContent("gm nostr:$npub #Nostr and #sigil_app, not a#b or url/#frag")
        assertEquals(listOf("p", npubHex), tags[0])
        assertTrue(listOf("t", "nostr") in tags)
        assertTrue(listOf("t", "sigil_app") in tags)
        assertEquals(3, tags.size)
    }

    @Test
    fun `a reply to a root marks it root and tags its author`() {
        val tags = NoteTags.replyTo(note("1".repeat(64), alice))
        assertEquals(listOf(listOf("e", "1".repeat(64), "", "root", alice), listOf("p", alice)), tags)
    }

    @Test
    fun `a reply deeper in a thread marks root and reply and keeps everyone tagged`() {
        val parent = note("2".repeat(64), bob, rootId = "1".repeat(64), tags = """[["p","$alice"],["p","$carol"]]""")
        val tags = NoteTags.replyTo(parent)
        assertEquals(listOf("e", "1".repeat(64), "", "root"), tags[0])
        assertEquals(listOf("e", "2".repeat(64), "", "reply", bob), tags[1])
        assertEquals(listOf(listOf("p", bob), listOf("p", alice), listOf("p", carol)), tags.drop(2))
    }

    @Test
    fun `one p tag per key`() {
        val tags =
            NoteTags.distinctTags(
                listOf(listOf("p", alice), listOf("p", alice, "wss://x"), listOf("t", "a"), listOf("t", "a")),
            )
        assertEquals(listOf(listOf("p", alice), listOf("t", "a")), tags)
    }
}
