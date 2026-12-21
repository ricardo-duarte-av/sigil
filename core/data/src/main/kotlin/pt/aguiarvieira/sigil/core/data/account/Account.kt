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

    /** A NIP-55 signer app (e.g. Amber) holds the key; [packageName] is the app to ask. */
    data class External(
        val packageName: String,
    ) : Signer
}
