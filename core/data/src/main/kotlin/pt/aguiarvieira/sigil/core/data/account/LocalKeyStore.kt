package pt.aguiarvieira.sigil.core.data.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The opt-in built-in private key, encrypted with AES-256-GCM under a non-exportable Android
 * Keystore key (StrongBox when the device has it). The ciphertext sits in `noBackupFilesDir`, which
 * Android leaves out of cloud backups and device transfers. The plaintext exists only inside [use],
 * and is wiped when it returns.
 */
@Singleton
class LocalKeyStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val file: File get() = File(context.noBackupFilesDir, FILE_NAME)

        fun exists(): Boolean = file.exists()

        suspend fun save(privateKey: ByteArray) =
            withContext(Dispatchers.IO) {
                require(privateKey.size == KEY_BYTES) { "A Nostr private key is 32 bytes" }
                val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, keystoreKey()) }
                val sealed = cipher.doFinal(privateKey)
                val blob =
                    ByteBuffer
                        .allocate(1 + cipher.iv.size + sealed.size)
                        .put(cipher.iv.size.toByte())
                        .put(cipher.iv)
                        .put(sealed)
                        .array()
                val temp = File(file.parentFile, "$FILE_NAME.tmp")
                temp.writeBytes(blob)
                check(temp.renameTo(file)) { "Couldn't store the key" }
            }

        /** Runs [block] with the decrypted key, then overwrites it. */
        suspend fun <T> use(block: suspend (ByteArray) -> T): T {
            val key = withContext(Dispatchers.IO) { decrypt() }
            return try {
                block(key)
            } finally {
                key.fill(0)
            }
        }

        /** Forgets the key for good: the ciphertext and the Keystore key that could open it. */
        suspend fun delete() =
            withContext(Dispatchers.IO) {
                file.delete()
                keyStore().takeIf { it.containsAlias(ALIAS) }?.deleteEntry(ALIAS)
            }

        private fun decrypt(): ByteArray {
            val blob = ByteBuffer.wrap(file.readBytes())
            val iv = ByteArray(blob.get().toInt()).also(blob::get)
            val sealed = ByteArray(blob.remaining()).also(blob::get)
            val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: error("The Keystore key is gone")
            return Cipher
                .getInstance(TRANSFORMATION)
                .apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
                .doFinal(sealed)
        }

        private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

        private fun keystoreKey(): SecretKey {
            (keyStore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
            return try {
                generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                generate(strongBox = false)
            }
        }

        private fun generate(strongBox: Boolean): SecretKey {
            val spec =
                KeyGenParameterSpec
                    .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(AES_BITS)
                    .setIsStrongBoxBacked(strongBox)
                    .build()
            return KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                .apply { init(spec) }
                .generateKey()
        }

        private companion object {
            const val ANDROID_KEYSTORE = "AndroidKeyStore"
            const val ALIAS = "sigil_nostr_key"
            const val FILE_NAME = "nostr_key.bin"
            const val TRANSFORMATION = "AES/GCM/NoPadding"
            const val TAG_BITS = 128
            const val AES_BITS = 256
            const val KEY_BYTES = 32
        }
    }
