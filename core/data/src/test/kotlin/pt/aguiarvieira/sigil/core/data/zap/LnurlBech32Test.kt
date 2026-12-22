package pt.aguiarvieira.sigil.core.data.zap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LnurlBech32Test {
    // The LUD-01 example.
    private val example =
        "LNURL1DP68GURN8GHJ7UM9WFMXJCM99E3K7MF0V9CXJ0M385EKVCENXC6R2C35XVUKXEFCV5MKVV34X5EKZD3EV56NYD3HXQURZEPEXEJXXEPNXSCRVWFNV9NXZCN9XQ6XYEFHVGCXXCMYXYMNSERXFQ5FNS"

    @Test
    fun `decodes the LUD-01 example`() {
        val url = LnurlBech32.decode(example)!!
        assertEquals("service.com", url.host)
        assertEquals("/api", url.encodedPath)
    }

    @Test
    fun `a broken checksum or a lightning address is not an lnurl`() {
        assertNull(LnurlBech32.decode(example.dropLast(1) + "Q"))
        assertNull(LnurlBech32.decode("alice@example.com"))
    }
}
