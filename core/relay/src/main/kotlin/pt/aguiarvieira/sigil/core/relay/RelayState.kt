package pt.aguiarvieira.sigil.core.relay

/** Where one relay connection stands. Shown on the relay settings screen, and used to rank relays. */
sealed interface RelayState {
    /** No socket, and nothing to do: connections are only opened while something needs them. */
    data object Idle : RelayState

    data object Connecting : RelayState

    data object Connected : RelayState

    /** The last attempt failed; the next one starts at [retryAtMillis] (wall clock). */
    data class Waiting(
        val reason: String,
        val retryAtMillis: Long,
        val attempt: Int,
    ) : RelayState
}
