package pt.aguiarvieira.sigil.core.nostr

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.toNpub

/** A Nostr account's public key: 32 bytes, held as 64 lowercase hex characters. */
@JvmInline
value class PublicKey private constructor(
    val hex: String,
) {
    /** The NIP-19 `npub1…` form, for showing and sharing. */
    val npub: String get() = hex.hexToByteArray().toNpub()

    /** A short form for tight spaces: `npub1abcd…wxyz`. */
    val shortNpub: String get() = npub.let { "${it.take(SHORT_HEAD)}…${it.takeLast(SHORT_TAIL)}" }

    override fun toString(): String = "PublicKey($hex)"

    companion object {
        private const val SHORT_HEAD = 9
        private const val SHORT_TAIL = 4

        /**
         * Parses what a user typed or pasted: an `npub`, an `nprofile`, a `nostr:` URI of either,
         * or 64 hex characters. Refuses an `nsec`, so a secret pasted into a public field is never
         * silently accepted. Null for anything else.
         */
        fun parse(input: String): PublicKey? = decodePublicKeyOnlyAsHexOrNull(input.trim())?.let(::PublicKey)
    }
}
