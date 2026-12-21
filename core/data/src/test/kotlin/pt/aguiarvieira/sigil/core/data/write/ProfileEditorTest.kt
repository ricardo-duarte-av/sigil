package pt.aguiarvieira.sigil.core.data.write

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class ProfileEditorTest {
    private val raw =
        ProfileEditor.parse(
            """{"name":"old","displayName":"Old Name","image":"https://x/a.png","lud06":"lnurl1xyz",""" +
                """"bot":false,"nip05":"me@example.com","custom":{"a":1}}""",
        )!!

    @Test
    fun `reads the deprecated spellings when the current ones are missing`() {
        val fields = ProfileEditor.fieldsOf(raw)
        assertEquals("Old Name", fields.displayName)
        assertEquals("https://x/a.png", fields.picture)
        assertEquals("me@example.com", fields.nip05)
    }

    @Test
    fun `an edit keeps fields other clients set and replaces deprecated spellings`() {
        val fields = ProfileEditor.fieldsOf(raw).copy(displayName = "New Name", about = "line one\nline two")
        val merged = ProfileEditor.merge(raw, fields)
        assertEquals(JsonPrimitive("New Name"), merged["display_name"])
        assertFalse(merged.containsKey("displayName"))
        assertFalse(merged.containsKey("image"))
        assertEquals(JsonPrimitive("https://x/a.png"), merged["picture"])
        assertEquals(JsonPrimitive("lnurl1xyz"), merged["lud06"])
        assertEquals(JsonPrimitive(false), merged["bot"])
        assertNotNull(merged["custom"])
        assertEquals(JsonPrimitive("line one\nline two"), merged["about"])
    }

    @Test
    fun `a cleared field is removed`() {
        val merged = ProfileEditor.merge(raw, ProfileEditor.fieldsOf(raw).copy(nip05 = "  "))
        assertFalse(merged.containsKey("nip05"))
    }
}
