package pt.aguiarvieira.sigil.core.data.account

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent

/**
 * A signer for the built-in key that holds no key: every operation decrypts it from
 * [LocalKeyStore], signs or encrypts with Quartz's [NostrSignerInternal], and lets the store wipe it.
 */
class KeystoreSigner(
    pubKey: HexKey,
    private val store: LocalKeyStore,
) : NostrSigner(pubKey) {
    private suspend fun <T> withKey(block: suspend (NostrSignerInternal) -> T): T =
        store.use { privateKey -> block(NostrSignerInternal(KeyPair(privKey = privateKey))) }

    override fun isWriteable(): Boolean = true

    override fun hasForegroundSupport(): Boolean = false

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T = withKey { it.sign(createdAt, kind, tags, content) }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = withKey { it.nip04Encrypt(plaintext, toPublicKey) }

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = withKey { it.nip04Decrypt(ciphertext, fromPublicKey) }

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = withKey { it.nip44Encrypt(plaintext, toPublicKey) }

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = withKey { it.nip44Decrypt(ciphertext, fromPublicKey) }

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent =
        withKey { it.decryptZapEvent(event) }

    override suspend fun deriveKey(nonce: HexKey): HexKey = withKey { it.deriveKey(nonce) }

    override suspend fun signPsbt(psbtHex: String): String = withKey { it.signPsbt(psbtHex) }
}
