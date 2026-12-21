package pt.aguiarvieira.sigil.core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import pt.aguiarvieira.sigil.core.nostr.RelayUrl

/**
 * Signs NIP-42 AUTH events (kind 22242) for the signed-in account: tags `relay` and `challenge`.
 * Returns null when there is no account that can sign, so the relay stays unauthenticated.
 */
fun interface Authenticator {
    suspend fun authEvent(
        relay: RelayUrl,
        challenge: String,
    ): Event?
}
