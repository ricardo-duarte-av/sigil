package pt.aguiarvieira.sigil.core.data.account

import pt.aguiarvieira.sigil.core.nostr.PublicKey

/** Who is using the app and how their events get signed. */
data class Account(
    val key: PublicKey,
    val signer: Signer,
)

sealed interface Signer {
    /** Logged in with just an npub: everything can be read, nothing can be signed. */
    data object ReadOnly : Signer

    /** The key is in this app, encrypted by the Android Keystore ([LocalKeyStore]). Opt-in only. */
    data object Local : Signer

    /** A NIP-46 remote signer ("bunker") at [remote], reached over [relays]. */
    data class Bunker(
        val remote: String,
        val relays: List<String>,
    ) : Signer

    /** A NIP-55 signer app (e.g. Amber) holds the key; [packageName] is the app to ask. */
    data class External(
        val packageName: String,
    ) : Signer
}

/** Whether this account can sign: anything but read-only. */
val Account.canSign: Boolean get() = signer != Signer.ReadOnly
