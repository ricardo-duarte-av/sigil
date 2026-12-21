package pt.aguiarvieira.sigil.core.data.dm

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Nip17Test {
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())
    private val carol = NostrSignerInternal(KeyPair())

    @Test
    fun `a message round-trips to the recipient and to the sender's own copy`() =
        runBlocking {
            val out = Nip17.compose("hi bob", setOf(bob.pubKey), alice)
            assertEquals(setOf(alice.pubKey, bob.pubKey), out.wraps.map { it.first }.toSet())
            out.wraps.forEach { (_, wrap) -> assertNotEquals(alice.pubKey, wrap.pubKey) }

            val forBob = out.wraps.first { it.first == bob.pubKey }.second
            val opened = Nip17.open(Event.fromJson(forBob.toJson()), bob)
            assertEquals("hi bob", opened.content)
            assertEquals(alice.pubKey, opened.sender)
            assertEquals(out.message.id, opened.id)
            assertEquals(alice.pubKey, Nip17.room(bob.pubKey, opened.recipients + opened.sender))

            val ownCopy = out.wraps.first { it.first == alice.pubKey }.second
            val mine = Nip17.open(Event.fromJson(ownCopy.toJson()), alice)
            assertEquals(bob.pubKey, Nip17.room(alice.pubKey, mine.recipients + mine.sender))
        }

    @Test
    fun `a wrap for someone else can't be opened`() =
        runBlocking {
            val out = Nip17.compose("secret", setOf(bob.pubKey), alice)
            val forBob = out.wraps.first { it.first == bob.pubKey }.second
            try {
                Nip17.open(forBob, carol)
                fail("carol opened bob's message")
            } catch (_: Exception) {
                // expected
            }
        }

    @Test
    fun `replies carry the e tag and rooms are stable across participants`() =
        runBlocking {
            val out = Nip17.compose("re", setOf(bob.pubKey, carol.pubKey), alice, replyTo = "ab".repeat(32))
            assertEquals("ab".repeat(32), out.message.replyTo)
            val room = Nip17.room(bob.pubKey, out.message.recipients + out.message.sender)
            assertEquals(listOf(alice.pubKey, carol.pubKey).sorted().joinToString(","), room)
            assertTrue(Nip17.participants(bob.pubKey, room).containsAll(setOf(alice.pubKey, bob.pubKey, carol.pubKey)))
            assertEquals(alice.pubKey, Nip17.room(alice.pubKey, setOf(alice.pubKey)))
        }
}
