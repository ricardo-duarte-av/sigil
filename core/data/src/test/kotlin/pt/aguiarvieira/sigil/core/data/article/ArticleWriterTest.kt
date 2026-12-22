package pt.aguiarvieira.sigil.core.data.article

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleWriterTest {
    @Test
    fun `tags carry title, summary, image, first publication and hashtags`() {
        val draft = ArticleDraft(null, " Hello ", "Short", "https://x.example/a.jpg", "Body", listOf("#Nostr", "nostr", "art"))
        assertEquals(
            listOf(
                listOf("d", "hello-abc"),
                listOf("title", "Hello"),
                listOf("summary", "Short"),
                listOf("image", "https://x.example/a.jpg"),
                listOf("published_at", "100"),
                listOf("t", "nostr"),
                listOf("t", "art"),
            ),
            ArticleWriter.tags(draft, "hello-abc", now = 100),
        )
    }

    @Test
    fun `an edit keeps when it was first published and drops a non-https image`() {
        val tags = ArticleWriter.tags(ArticleDraft("d", "T", "", "http://x", "B", emptyList(), publishedAt = 5), "d", 100)
        assertEquals(listOf(listOf("d", "d"), listOf("title", "T"), listOf("published_at", "5")), tags)
    }

    @Test
    fun `slugs are readable and suffixed`() {
        assertTrue(ArticleWriter.slug("My First Article!").matches(Regex("my-first-article-[a-z0-9]{6}")))
        assertTrue(ArticleWriter.slug("!!!").matches(Regex("[a-z0-9]{6}")))
    }
}
