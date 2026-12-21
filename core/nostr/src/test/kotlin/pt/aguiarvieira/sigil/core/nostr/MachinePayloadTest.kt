package pt.aguiarvieira.sigil.core.nostr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MachinePayloadTest {
    @Test
    fun `json documents and encoded blobs are machine traffic`() {
        assertTrue(MachinePayload.matches("""{"type":"zone_presence","zone":"7gS9HiiyJAlzX6DpcYoq"}"""))
        assertTrue(MachinePayload.matches("""  [{"a":1},{"b":2}] """))
        assertTrue(MachinePayload.matches("AiaepkWL4QWYTonUMZABM8RVJy4N4ji+E6eyTGKjYtR0pmvaSljwRGJuXVHBCSzhzqRtBCiyfe=="))
        assertTrue(MachinePayload.matches("b5b5719b4ad0624e754e89eee3fb5e5a0e72512f387d6814"))
        assertTrue(MachinePayload.matches("AiaepkWL4QWYTonUMZABM8RVJy4N4ji+E6eyTGKjY?iv=aGVsbG8gd29ybGQ="))
    }

    @Test
    fun `what people write is not`() {
        assertFalse(MachinePayload.matches("gm nostr, have a great day"))
        assertFalse(MachinePayload.matches("https://example.com/a/very/long/path/to/an/image-0123456789.jpg"))
        assertFalse(MachinePayload.matches("nostr:nevent1qqsrhuxx8l9ex335q7he0f09aej04zpazpl0ne2cgukyawd24mayt8gpp4mhxue69uhkummn9ekx7mqpz3mhxue69uhhyetvv9ujuerpd46hxtnfdu"))
        assertFalse(MachinePayload.matches("{ this is how I feel today }"))
        assertFalse(MachinePayload.matches("[1/3] A thread about relays"))
        assertFalse(MachinePayload.matches("眉毛太いよ"))
        assertFalse(MachinePayload.matches("Supercalifragilisticexpialidocious"))
    }
}
