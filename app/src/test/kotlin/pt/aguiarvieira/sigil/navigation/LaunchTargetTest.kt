package pt.aguiarvieira.sigil.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchTargetTest {
    private val author = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
    private val nevent =
        "nevent1qqs2h2at4w46h2at4w46h2at4w46h2at4w46h2at4w46h2at4w46h2cpz3mhxue69uhhyetvv9ujuerpd46hxtnfduqs6amnwvaz7tmwdaejumr0" +
            "dspzq7d7vel0nh9m4326qc54e6rskpczn07dktww9rv4nu5ptvt0s9ucqvzqqqqqqy04ase4"
    private val naddr =
        "naddr1qq9x67fdv9e8g6trd3jsz9rhwden5te0wfjkccte9ejxzmt4wvhxjmczypumuen7l8wthtz45p3ftn58pvrs9xlumvkuu2xet8egzkcklqtesqcyqqq823cpnsxaf"

    @Test
    fun `njump note links open the note`() {
        assertEquals(LaunchTarget.Note("ab".repeat(32), author), LaunchTarget.fromUri("https://njump.me/$nevent"))
    }

    @Test
    fun `njump article links open the article`() {
        assertEquals(LaunchTarget.Article(author, "my-article"), LaunchTarget.fromUri("https://njump.me/$naddr"))
    }

    @Test
    fun `primal note links open the note`() {
        assertEquals(LaunchTarget.Note("ab".repeat(32), author), LaunchTarget.fromUri("https://primal.net/e/$nevent"))
    }
}
