package pt.aguiarvieira.sigil.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class InterestsTest {
    private val list =
        listOf(
            listOf("t", "nostr"),
            listOf("a", "30015:abc:art"),
            listOf("t", "Wallpapers"),
            listOf("t", "nostr"),
            listOf("t", ""),
        )

    @Test
    fun `reads hashtags in order, normalised, once each`() {
        assertEquals(listOf("nostr", "wallpapers"), Interests.hashtags(list))
    }

    @Test
    fun `follow adds once, at the end`() {
        assertEquals(list, Interests.follow(list, "#WALLPAPERS"))
        assertEquals(listOf("t", "photography"), Interests.follow(list, "#Photography").last())
    }

    @Test
    fun `unfollow drops every spelling and keeps the rest`() {
        assertEquals(
            listOf(listOf("t", "nostr"), listOf("a", "30015:abc:art"), listOf("t", "nostr"), listOf("t", "")),
            Interests.unfollow(list, "wallpapers"),
        )
    }
}
