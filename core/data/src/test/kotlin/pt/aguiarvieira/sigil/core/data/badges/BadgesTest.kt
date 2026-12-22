package pt.aguiarvieira.sigil.core.data.badges

import org.junit.Assert.assertEquals
import org.junit.Test

class BadgesTest {
    private val award = "e".repeat(64)

    @Test
    fun `each badge pairs with the award after it`() {
        val tags =
            listOf(
                listOf("d", "profile_badges"),
                listOf("a", "30009:issuer:bravery"),
                listOf("e", award),
                listOf("a", "30009:issuer:lonely"),
                listOf("a", "30009:issuer:honor"),
                listOf("e", award, "wss://relay.example"),
            )
        assertEquals(
            listOf("30009:issuer:bravery" to award, "30009:issuer:honor" to award),
            Badges.pairs(tags),
        )
    }
}
