package pt.aguiarvieira.sigil.core.nostr

/** A relay's WebSocket address, normalised: lowercase scheme and host, no trailing slash. */
@JvmInline
value class RelayUrl private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        private val SCHEME = Regex("^wss?://", RegexOption.IGNORE_CASE)

        /** For addresses known to be valid (constants); throws on anything [parse] refuses. */
        fun of(raw: String): RelayUrl = requireNotNull(parse(raw)) { "Not a relay URL: $raw" }

        /**
         * Accepts `wss://host[:port][/path]`, `ws://…`, or a bare host (which gets `wss://`).
         * Null for anything with another scheme or no host.
         */
        fun parse(raw: String): RelayUrl? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
            val withScheme =
                when {
                    SCHEME.containsMatchIn(trimmed) -> trimmed
                    "://" in trimmed || trimmed.startsWith(':') -> return null
                    else -> "wss://$trimmed"
                }
            val schemeEnd = withScheme.indexOf("://") + 3
            val hostEnd = withScheme.indexOf('/', schemeEnd).let { if (it < 0) withScheme.length else it }
            val host = withScheme.substring(schemeEnd, hostEnd)
            if (host.isEmpty() || host.startsWith(':')) return null
            // Trailing slashes only come off the path, so "wss://" can't shrink into a "host" called "wss:".
            return RelayUrl(withScheme.substring(0, hostEnd).lowercase() + withScheme.substring(hostEnd).trimEnd('/'))
        }
    }
}
