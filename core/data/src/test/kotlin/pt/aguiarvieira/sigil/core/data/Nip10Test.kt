package pt.aguiarvieira.sigil.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import pt.aguiarvieira.sigil.core.data.sync.Nip10

class Nip10Test {
    private val root = "a".repeat(64)
    private val parent = "b".repeat(64)
    private val quoted = "c".repeat(64)

    @Test
    fun `marked tags`() {
        val tags = arrayOf(arrayOf("e", root, "", "root"), arrayOf("e", parent, "", "reply"), arrayOf("p", "x"))
        assertEquals(Nip10.Thread(root, parent), Nip10.thread(tags))
    }

    @Test
    fun `a direct reply to the root has only a root marker`() {
        assertEquals(Nip10.Thread(root, root), Nip10.thread(arrayOf(arrayOf("e", root, "", "root"))))
    }

    @Test
    fun `positional tags, mentions ignored`() {
        val tags = arrayOf(arrayOf("e", root), arrayOf("e", quoted, "", "mention"), arrayOf("e", parent))
        assertEquals(Nip10.Thread(root, parent), Nip10.thread(tags))
    }

    @Test
    fun `not a reply`() {
        assertEquals(Nip10.Thread(null, null), Nip10.thread(arrayOf(arrayOf("p", root), arrayOf("e", "not-hex"))))
    }
}
