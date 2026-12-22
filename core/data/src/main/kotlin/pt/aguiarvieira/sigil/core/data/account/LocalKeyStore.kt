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

/** What a sealed key is for; each has its own file and Keystore key. */
class KeySlot private constructor(
    internal val alias: String,
    internal val fileName: String,
) {
    companion object {
        /** The account's own private key (the opt-in built-in key). */
        val Account = KeySlot("sigil_nostr_key", "nostr_key.bin")

        /** The throwaway NIP-46 client key that talks to a bunker on the account's behalf. */
        val BunkerClient = KeySlot("sigil_bunker_client_key", "bunker_client_key.bin")

        /** The NIP-47 Wallet Connect secret: the key that may ask the user's wallet to pay. */
        val Wallet = KeySlot("sigil_nwc_key", "nwc_key.bin")

        /** Where [slot]'s key waits while [pubkey]'s account isn't the signed-in one. */
        fun parked(
            slot: KeySlot,
            pubkey: String,
        ) = KeySlot("${slot.alias}_$pubkey", "parked_${pubkey}_${slot.fileName}")
    }
}

/**
 * Private keys sealed per [KeySlot]: the opt-in built-in key, encrypted with AES-256-GCM under a non-exportable Android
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
        private fun file(slot: KeySlot) = File(context.noBackupFilesDir, slot.fileName)

        fun exists(slot: KeySlot = KeySlot.Account): Boolean = file(slot).exists()

        suspend fun save(
            privateKey: ByteArray,
            slot: KeySlot = KeySlot.Account,
        ) = withContext(Dispatchers.IO) {
            require(privateKey.size == KEY_BYTES) { "A Nostr private key is 32 bytes" }
            val cipher =
                Cipher
                    .getInstance(
                        TRANSFORMATION
                    ).apply { init(Cipher.ENCRYPT_MODE, keystoreKey(slot.alias)) }
            val sealed = cipher.doFinal(privateKey)
            val blob =
                ByteBuffer
                    .allocate(1 + cipher.iv.size + sealed.size)
                    .put(cipher.iv.size.toByte())
                    .put(cipher.iv)
                    .put(sealed)
                    .array()
            val target = file(slot)
            val temp = File(target.parentFile, "${slot.fileName}.tmp")
            temp.writeBytes(blob)
            check(temp.renameTo(target)) { "Couldn't store the key" }
        }

        /** Runs [block] with the decrypted key, then overwrites it. */
        suspend fun <T> use(
            slot: KeySlot = KeySlot.Account,
            block: suspend (ByteArray) -> T,
        ): T {
            val key = withContext(Dispatchers.IO) { decrypt(slot) }
            return try {
                block(key)
            } finally {
                key.fill(0)
            }
        }

        /** Seals [from]'s key under [to] instead (re-encrypted with [to]'s own Keystore key). */
        suspend fun move(
            from: KeySlot,
            to: KeySlot,
        ) {
            if (!exists(from)) return
            use(from) { key ->
                val copy = key.copyOf()
                try {
                    save(copy, to)
                } finally {
                    copy.fill(0)
                }
            }
            delete(from)
        }

        /** Forgets the key for good: the ciphertext and the Keystore key that could open it. */
        suspend fun delete(slot: KeySlot = KeySlot.Account) =
            withContext(Dispatchers.IO) {
                file(slot).delete()
                keyStore().takeIf { it.containsAlias(slot.alias) }?.deleteEntry(slot.alias)
            }

        private fun decrypt(slot: KeySlot): ByteArray {
            val blob = ByteBuffer.wrap(file(slot).readBytes())
            val iv = ByteArray(blob.get().toInt()).also(blob::get)
            val sealed = ByteArray(blob.remaining()).also(blob::get)
            val key = keyStore().getKey(slot.alias, null) as? SecretKey ?: error("The Keystore key is gone")
            return Cipher
                .getInstance(TRANSFORMATION)
                .apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
                .doFinal(sealed)
        }

        private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

        private fun keystoreKey(alias: String): SecretKey {
            (keyStore().getKey(alias, null) as? SecretKey)?.let { return it }
            return try {
                generate(alias, strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                generate(alias, strongBox = false)
            }
        }

        private fun generate(
            alias: String,
            strongBox: Boolean,
        ): SecretKey {
            val spec =
                KeyGenParameterSpec
                    .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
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
            const val TRANSFORMATION = "AES/GCM/NoPadding"
            const val TAG_BITS = 128
            const val AES_BITS = 256
            const val KEY_BYTES = 32
        }
    }
