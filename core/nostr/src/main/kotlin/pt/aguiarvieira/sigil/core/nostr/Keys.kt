package pt.aguiarvieira.sigil.core.nostr

import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair

/**
 * Creates a brand-new account key. The private half never leaves this call except through
 * [onPrivateKey], which must hand it straight to secure storage (or to the user, for a backup).
 */
fun newAccountKey(onPrivateKey: (ByteArray) -> Unit): PublicKey {
    val pair = KeyPair()
    onPrivateKey(requireNotNull(pair.privKey))
    return requireNotNull(PublicKey.parse(pair.pubKey.toHexKey()))
}
