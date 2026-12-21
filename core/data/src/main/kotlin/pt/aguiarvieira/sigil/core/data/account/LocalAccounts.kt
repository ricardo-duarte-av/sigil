package pt.aguiarvieira.sigil.core.data.account

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.decodePrivateKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/** Why a key couldn't be imported. */
enum class ImportError { NotAKey, NeedsPassword, WrongPassword }

/**
 * The opt-in built-in key's lifecycle: create or import it, back it up (NIP-49 `ncryptsec`, or the
 * raw nsec after confirmation), and forget it. The key itself only ever lives in [LocalKeyStore].
 */
@Singleton
class LocalAccounts
    @Inject
    constructor(
        private val store: LocalKeyStore,
        private val accounts: AccountStore,
    ) {
        /** A fresh key, stored and signed in. */
        suspend fun create(): PublicKey {
            val pair = KeyPair()
            val privateKey = checkNotNull(pair.privKey)
            return signInWith(privateKey, checkNotNull(PublicKey.parse(pair.pubKey.toHexKey())))
        }

        /**
         * Imports an nsec, a hex private key, or an `ncryptsec` (which needs [password]).
         * Returns the account's key, or why it failed.
         */
        suspend fun import(
            input: String,
            password: String? = null,
        ): Result<PublicKey> {
            val text = input.trim()
            val hex =
                if (text.startsWith(NCRYPTSEC)) {
                    if (password.isNullOrEmpty()) return failure(ImportError.NeedsPassword)
                    withContext(Dispatchers.Default) {
                        runCatching { Nip49().decrypt(text, password) }.getOrNull()
                    } ?: return failure(ImportError.WrongPassword)
                } else {
                    decodePrivateKeyAsHexOrNull(text) ?: return failure(ImportError.NotAKey)
                }
            val privateKey = hex.hexToByteArray()
            val pair = KeyPair(privKey = privateKey)
            val key = PublicKey.parse(pair.pubKey.toHexKey()) ?: return failure(ImportError.NotAKey)
            return Result.success(signInWith(privateKey, key))
        }

        /** NIP-49 backup under [password] (scrypt cost 2^16; [Nip49.isLongEnough] says if it's strong enough). */
        suspend fun exportEncrypted(password: String): String =
            store.use { key ->
                withContext(Dispatchers.Default) {
                    Nip49().encrypt(key, password, Nip49.DEFAULT_LOG_N, Nip49.EncryptedInfo.CLIENT_DOES_NOT_TRACK)
                }
            }

        /** The raw nsec, for moving the key to a signer app. Show only after the user confirms. */
        suspend fun revealNsec(): String = store.use { it.toNsec() }

        /** Deletes the key from this device and signs out. Irreversible without a backup. */
        suspend fun forget() {
            store.delete()
            accounts.signOut()
        }

        private suspend fun signInWith(
            privateKey: ByteArray,
            key: PublicKey,
        ): PublicKey {
            try {
                store.save(privateKey)
            } finally {
                privateKey.fill(0)
            }
            accounts.signIn(Account(key, Signer.Local))
            return key
        }

        private fun failure(error: ImportError): Result<PublicKey> = Result.failure(ImportException(error))

        private companion object {
            const val NCRYPTSEC = "ncryptsec1"
        }
    }

class ImportException(
    val error: ImportError,
) : IllegalArgumentException(error.name)
