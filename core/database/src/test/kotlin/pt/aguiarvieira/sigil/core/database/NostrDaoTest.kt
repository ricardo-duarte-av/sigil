package pt.aguiarvieira.sigil.core.database

import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NostrDaoTest {
    private val db = SigilDatabase.build(ApplicationProvider.getApplicationContext(), name = null, driver = AndroidSQLiteDriver())
    private val dao = db.nostrDao()

    @After fun close() = db.close()

    private fun note(
        id: String,
        pubkey: String = "alice",
        createdAt: Long = 100,
        rootId: String? = null,
        replyToId: String? = null,
        repostedId: String? = null,
        kind: Int = 1,
    ) = NoteEntity(id, pubkey, kind, createdAt, "text $id", "[]", "sig", rootId, replyToId, repostedId)

    @Test
    fun `an older profile never replaces a newer one`() =
        runBlocking {
            dao.upsertProfileIfNewer("alice", 200, "new", null, null, null, null, null, null, null)
            dao.upsertProfileIfNewer("alice", 100, "old", null, null, null, null, null, null, null)
            assertEquals("new", dao.profile("alice").first()?.name)
            dao.upsertProfileIfNewer("alice", 300, "newer", null, null, null, null, null, null, null)
            assertEquals("newer", dao.profile("alice").first()?.name)
        }

    @Test
    fun `feed shows followed top-level notes newest first, with names and reposts`() =
        runBlocking {
            dao.upsertProfileIfNewer("alice", 1, "alice", "Alice", null, null, null, null, null, null)
            dao.upsertProfileIfNewer("carol", 1, "carol", "", "pic", null, null, null, null, null)
            dao.insertNotes(
                listOf(
                    note("a1", createdAt = 100),
                    note("a2", createdAt = 300, replyToId = "a1", rootId = "a1"),
                    note("b1", pubkey = "bob", createdAt = 200),
                    note("c1", pubkey = "carol", createdAt = 50),
                    note("rp", createdAt = 400, kind = 6, repostedId = "c1"),
                ),
            )

            val feed = dao.feed(listOf("alice"), 10).first()

            assertEquals(listOf("rp", "a1"), feed.map { it.id })
            assertEquals("Alice", feed[1].authorName)
            // The repost carries carol's note; her empty display name falls back to her name.
            assertEquals("text c1", feed[0].rContent)
            assertEquals("carol", feed[0].rAuthorName)
            assertEquals("pic", feed[0].rAuthorPicture)
        }

    @Test
    fun `thread holds root and replies oldest first`() =
        runBlocking {
            dao.insertNotes(
                listOf(
                    note("root", createdAt = 1),
                    note("r2", createdAt = 3, rootId = "root", replyToId = "r1"),
                    note("r1", createdAt = 2, rootId = "root", replyToId = "root"),
                    note("other", createdAt = 4),
                ),
            )
            assertEquals(listOf("root", "r1", "r2"), dao.thread("root").first().map { it.id })
            assertEquals("root", dao.rootOf("r2"))
            assertNull(dao.rootOf("root"))
        }

    @Test
    fun `stored notes are never rewritten`() =
        runBlocking {
            dao.insertNotes(listOf(note("x")))
            dao.insertNotes(listOf(note("x").copy(content = "changed")))
            assertEquals("text x", dao.note("x").first()?.content)
        }
}
