package pt.aguiarvieira.sigil.core.data.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupRefTest {
    @Test
    fun `reads host and id`() {
        val ref = GroupRef.parse("groups.example.com'pizza_lovers")!!
        assertEquals("pizza_lovers", ref.id)
        assertEquals("groups.example.com'pizza_lovers", ref.address)
    }

    @Test
    fun `takes a full relay url too`() {
        assertEquals("abc", GroupRef.parse("wss://relay.example/'abc")?.id)
    }

    @Test
    fun `rejects what isn't an address`() {
        assertNull(GroupRef.parse("groups.example.com"))
        assertNull(GroupRef.parse("'abc"))
        assertNull(GroupRef.parse("groups.example.com'bad id"))
    }
}
