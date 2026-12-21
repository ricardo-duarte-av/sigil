package pt.aguiarvieira.sigil.core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import pt.aguiarvieira.sigil.core.nostr.RelayUrl

/** What a subscription yields: events (already verified and de-duplicated) and per-relay end-of-stored-events. */
sealed interface RelayMessage {
    val relay: RelayUrl

    data class Received(
        override val relay: RelayUrl,
        val event: Event,
    ) : RelayMessage

    /** [relay] has sent everything it had stored for this subscription; what follows is live. */
    data class EndOfStored(
        override val relay: RelayUrl,
    ) : RelayMessage

    /** [relay] refused or ended the subscription (NIP-01 `CLOSED`), e.g. `auth-required:` or `rate-limited:`. */
    data class Closed(
        override val relay: RelayUrl,
        val reason: String,
    ) : RelayMessage
}

/** A relay's answer to a published event (NIP-01 `OK`), or the lack of one. */
sealed interface PublishResult {
    val relay: RelayUrl

    data class Accepted(
        override val relay: RelayUrl,
        val message: String,
    ) : PublishResult

    data class Rejected(
        override val relay: RelayUrl,
        val message: String,
    ) : PublishResult

    /** No `OK` arrived in time, or the relay couldn't be reached. */
    data class NoAnswer(
        override val relay: RelayUrl,
    ) : PublishResult
}
