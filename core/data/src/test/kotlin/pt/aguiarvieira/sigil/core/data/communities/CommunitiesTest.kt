package pt.aguiarvieira.sigil.core.data.communities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommunitiesTest {
    private val owner = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"

    @Test
    fun `reads a community address`() {
        assertEquals(CommunityRef(owner, "my-place"), CommunityRef.parse("34550:$owner:my-place"))
        assertNull(CommunityRef.parse("30023:$owner:x"))
        assertNull(CommunityRef.parse("34550:nope:x"))
    }

    @Test
    fun `a top-level post is rooted at the community`() {
        val ref = CommunityRef(owner, "d")
        val tags = Communities.postTags(ref)
        assertEquals(listOf("A", "34550:$owner:d"), tags[0])
        assertEquals(listOf("K", "34550"), tags[1])
        assertEquals(listOf("a", "34550:$owner:d"), tags[3])
    }
}
