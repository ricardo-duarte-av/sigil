package pt.aguiarvieira.sigil.core.data.account

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.decodePrivateKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pt.aguiarvieira.sigil.core.data.PrivateMutes
import pt.aguiarvieira.sigil.core.data.dm.MessageFiles
import pt.aguiarvieira.sigil.core.data.write.Drafts
import pt.aguiarvieira.sigil.core.data.zap.Wallet
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/** Why a key couldn't be imported. */
enum class ImportError {
    NotAKey,
    NeedsPassword,
    WrongPassword,
    NotABunker,
    BunkerRefused,

    /** Changing how an account signs: the new signer holds a different key. */
    OtherAccount,
}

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
        private val signers: SignerProvider,
        private val dao: NostrDao,
        private val wallet: Wallet,
        private val privateMutes: PrivateMutes,
        private val drafts: Drafts,
        private val messageFiles: MessageFiles,
    ) {
        /** A fresh key, stored and signed in. */
        suspend fun create(): PublicKey {
            val pair = KeyPair()
            val privateKey = checkNotNull(pair.privKey)
            return signInWith(privateKey, checkNotNull(PublicKey.parse(pair.pubKey.toHexKey())))
        }

        /**
         * Imports an nsec, a hex private key, or an `ncryptsec` (which needs [password]).
         * Returns the account's key, or why it failed. With [expected], only that account's key is
         * taken (changing how the signed-in account signs).
         */
        suspend fun import(
            input: String,
            password: String? = null,
            expected: PublicKey? = null,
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
            if (expected != null && key != expected) {
                privateKey.fill(0)
                return failure(ImportError.OtherAccount)
            }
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

        /**
         * Logs in through a NIP-46 bunker: a fresh client key, `connect` (with the address's secret)
         * and `get_public_key`. The bunker may first ask the user to approve on a web page. With
         * [expected], only a bunker holding that account's key is taken.
         */
        @Suppress("TooGenericExceptionCaught") // Unreachable relays, timeouts, refusals: all mean "no login".
        suspend fun connectBunker(
            address: String,
            expected: PublicKey? = null,
        ): Result<PublicKey> {
            val uri = BunkerUri.parse(address) ?: return failure(ImportError.NotABunker)
            val client = checkNotNull(KeyPair().privKey)
            try {
                store.save(client, KeySlot.BunkerClient)
            } finally {
                client.fill(0)
            }
            val remote = uri.remote.hex
            val signer = signers.bunkerSigner(remote, remote, uri.relays)
            val user =
                try {
                    signer.call("connect", remote, uri.secret.orEmpty(), SignerPermissions.nip46)
                    PublicKey.parse(signer.call("get_public_key"))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            if (user == null || (expected != null && user != expected)) {
                store.delete(KeySlot.BunkerClient)
                return failure(if (user == null) ImportError.BunkerRefused else ImportError.OtherAccount)
            }
            signIn(Account(user, Signer.Bunker(remote, uri.relays.map { it.value })))
            return Result.success(user)
        }

        /**
         * Signs [account] in. When it's the signed-in account with another signer, everything Sigil
         * keeps for it stays, and the key it no longer uses is deleted: the built-in key once a
         * signer app or bunker holds it (it answered with the same key), or the bunker's client key.
         */
        suspend fun signIn(account: Account) {
            val previous = accounts.account.first()
            accounts.signIn(account)
            if (previous?.key != account.key) return
            if (previous.signer == Signer.Local && account.signer != Signer.Local) store.delete()
            if (previous.signer is Signer.Bunker && account.signer !is Signer.Bunker) store.delete(KeySlot.BunkerClient)
        }

        /** Signs out of a signer-app, bunker or read-only account (the bunker client key goes too). */
        suspend fun signOut() {
            store.delete(KeySlot.BunkerClient)
            clearPrivateData()
            accounts.signOut()
        }

        /** Opened DMs, private mutes and drafts are plaintext, and the wallet can spend: all go with the account. */
        private suspend fun clearPrivateData() {
            dao.clearMessages()
            dao.clearGiftWraps()
            messageFiles.clear()
            wallet.disconnect()
            privateMutes.clear()
            drafts.clear()
        }

        /** Deletes the key from this device and signs out. Irreversible without a backup. */
        suspend fun forget() {
            store.delete()
            clearPrivateData()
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
            signIn(Account(key, Signer.Local))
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
