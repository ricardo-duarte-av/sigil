package pt.aguiarvieira.sigil.core.data.zap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZapReceiptsTest {
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val note = "c".repeat(64)

    @Test
    fun `invoice amounts in millisats`() {
        assertEquals(21_000L, ZapReceipts.amountMsats("lnbc210n1pjabcdef"))
        assertEquals(1_000_000L, ZapReceipts.amountMsats("lnbc10u1pjabcdef"))
        assertEquals(100_000_000L, ZapReceipts.amountMsats("LNBC1m1pjabcdef"))
        assertEquals(1L, ZapReceipts.amountMsats("lnbc10p1pjabcdef"))
        assertEquals(500_000L, ZapReceipts.amountMsats("lightning:lntb5u1pjabcdef"))
    }

    @Test
    fun `no amount, sub-millisat or junk is null`() {
        assertNull(ZapReceipts.amountMsats("lnbc1pjabcdef"))
        assertNull(ZapReceipts.amountMsats("lnbc1p1pjabcdef"))
        assertNull(ZapReceipts.amountMsats("not an invoice"))
    }

    @Test
    fun `a receipt names recipient, note, sender and comment`() {
        val request = """{"pubkey":"$bob","content":"great post","tags":[["p","$alice"]]}"""
        val zap =
            ZapReceipts.parse(
                "id",
                10,
                listOf(listOf("p", alice), listOf("e", note), listOf("bolt11", "lnbc210n1pjxyz"), listOf("description", request)),
            )!!
        assertEquals(alice, zap.recipient)
        assertEquals(note, zap.noteId)
        assertEquals(bob, zap.sender)
        assertEquals(21_000L, zap.msats)
        assertEquals("great post", zap.comment)
    }

    @Test
    fun `an anonymous zap has no sender, and no invoice means no row`() {
        val request = """{"pubkey":"$bob","content":"","tags":[["anon"]]}"""
        val anon =
            ZapReceipts.parse("id", 1, listOf(listOf("p", alice), listOf("bolt11", "lnbc1u1pjx"), listOf("description", request)))
        assertNull(anon!!.sender)
        assertNull(ZapReceipts.parse("id", 1, listOf(listOf("p", alice))))
    }

    @Test
    fun `a receipt whose request names someone else or another amount is dropped`() {
        val other = """{"pubkey":"$bob","content":"","tags":[["p","$bob"]]}"""
        assertNull(ZapReceipts.parse("id", 1, listOf(listOf("p", alice), listOf("bolt11", "lnbc1u1pjx"), listOf("description", other))))
        val cheaper = """{"pubkey":"$bob","content":"","tags":[["p","$alice"],["amount","1000"]]}"""
        assertNull(ZapReceipts.parse("id", 1, listOf(listOf("p", alice), listOf("bolt11", "lnbc1u1pjx"), listOf("description", cheaper))))
        val right = """{"pubkey":"$bob","content":"","tags":[["p","$alice"],["amount","100000"]]}"""
        val zap = ZapReceipts.parse("id", 1, listOf(listOf("p", alice), listOf("bolt11", "lnbc1u1pjx"), listOf("description", right)), "s")
        assertEquals("s", zap?.signer)
    }
}
