package pt.aguiarvieira.sigil.core.data.dm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FileCipherTest {
    @Test
    fun `a sealed file opens with its key and nonce`() {
        val plain = "a photo".toByteArray()
        val sealed = FileCipher.seal(plain)
        assertEquals(plain.size + 16, sealed.bytes.size)
        assertArrayEquals(plain, FileCipher.open(sealed.bytes, sealed.key, sealed.nonce))
        assertArrayEquals(sealed.key, FileCipher.unhex(FileCipher.hex(sealed.key)))
    }

    @Test
    fun `an attachment needs a key, a nonce and an https url`() {
        val key = "00".repeat(32)
        val nonce = "11".repeat(12)
        val tags =
            """[["file-type","image/jpeg"],["encryption-algorithm","aes-gcm"],""" +
                """["decryption-key","$key"],["decryption-nonce","$nonce"],["dim","800x600"]]"""
        val attachment = MessageFiles.attachment("https://files.example/abc", tags)
        assertNotNull(attachment)
        assertEquals("image/jpeg", attachment!!.mime)
        assertEquals(800, attachment.width)
        assertNull(MessageFiles.attachment("http://files.example/abc", tags))
        assertNull(MessageFiles.attachment("https://files.example/abc", """[["file-type","image/jpeg"]]"""))
    }
}
