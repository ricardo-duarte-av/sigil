package pt.aguiarvieira.sigil.core.data.dm

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A file encrypted for a private message, and what opens it. */
class SealedBytes(
    val bytes: ByteArray,
    val key: ByteArray,
    val nonce: ByteArray,
)

/**
 * NIP-17 file messages (kind 15): AES-GCM with a fresh 256-bit key and 96-bit nonce per file, the
 * 128-bit tag after the ciphertext (as WebCrypto writes it). The key travels only inside the
 * gift-wrapped message, so the server holding the file can't read it.
 */
object FileCipher {
    const val ALGORITHM = "aes-gcm"
    private const val KEY_BYTES = 32
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun seal(plain: ByteArray): SealedBytes {
        val key = ByteArray(KEY_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        return SealedBytes(cipher(Cipher.ENCRYPT_MODE, key, nonce).doFinal(plain), key, nonce)
    }

    fun open(
        sealed: ByteArray,
        key: ByteArray,
        nonce: ByteArray,
    ): ByteArray = cipher(Cipher.DECRYPT_MODE, key, nonce).doFinal(sealed)

    private fun cipher(
        mode: Int,
        key: ByteArray,
        nonce: ByteArray,
    ): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun unhex(text: String): ByteArray? =
        text
            .takeIf { it.length % 2 == 0 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
            ?.chunked(2)
            ?.map { it.toInt(HEX_RADIX).toByte() }
            ?.toByteArray()

    private const val HEX_RADIX = 16
}
