package pt.aguiarvieira.sigil.core.nostr

/**
 * The relays Sigil starts from (docs/DESIGN.md §2, Relay strategy). They are **not** where an
 * existing account lives: once a user's NIP-65 relay list is found, it drives all routing.
 */
object DefaultRelays {
    /** Discovery only: where profiles, follow lists and relay lists (kinds 0, 3, 10002) are looked up. */
    val indexers: List<RelayUrl> =
        listOf(
            "wss://purplepag.es",
            "wss://relay.damus.io",
            "wss://nos.lol",
            "wss://relay.primal.net",
        ).map(RelayUrl::of)

    /** Pre-checked in the relay picker when a brand-new account is created. */
    val starters: List<RelayUrl> =
        listOf(
            "wss://relay.damus.io",
            "wss://nos.lol",
            "wss://relay.primal.net",
        ).map(RelayUrl::of)

    /** NIP-50 search relays: full-text search over profiles and notes. */
    val search: List<RelayUrl> =
        listOf(
            "wss://search.nos.today",
            "wss://relay.ditto.pub",
            "wss://nostr.wine",
        ).map(RelayUrl::of)
}
