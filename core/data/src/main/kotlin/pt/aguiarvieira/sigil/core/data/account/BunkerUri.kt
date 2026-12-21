package pt.aguiarvieira.sigil.core.data.account

import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import java.net.URLDecoder

/** A NIP-46 `bunker://<remote-signer-pubkey>?relay=wss://…&relay=…&secret=…` address. */
data class BunkerUri(
    val remote: PublicKey,
    val relays: List<RelayUrl>,
    val secret: String?,
) {
    companion object {
        private const val SCHEME = "bunker://"

        fun parse(raw: String): BunkerUri? {
            val text = raw.trim()
            if (!text.startsWith(SCHEME, ignoreCase = true)) return null
            val rest = text.substring(SCHEME.length)
            val remote = PublicKey.parse(rest.substringBefore('?').trimEnd('/')) ?: return null
            val query =
                rest
                    .substringAfter('?', "")
                    .split('&')
                    .filter { '=' in it }
                    .map { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            val relays = query.filter { it.first == "relay" }.mapNotNull { RelayUrl.parse(it.second) }.distinct()
            if (relays.isEmpty()) return null
            return BunkerUri(remote, relays, query.firstOrNull { it.first == "secret" }?.second)
        }
    }
}
