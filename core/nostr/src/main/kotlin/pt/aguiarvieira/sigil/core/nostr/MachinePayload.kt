package pt.aguiarvieira.sigil.core.nostr

/**
 * Recognises kind-1 "notes" that are really machine traffic: apps and bots that use public relays
 * as a message bus and post JSON documents or encrypted/encoded blobs as text notes. On the busy
 * public relays these can be most of the firehose. No person reads them, so Sigil doesn't store
 * or show them.
 */
object MachinePayload {
    private val BLOB = Regex("""[A-Za-z0-9+/=_?:.-]+""")
    private const val MIN_BLOB = 32

    /** Encodings mix in digits; long words don't. */
    private const val MIN_DIGITS = 4

    fun matches(content: String): Boolean {
        val text = content.trim()
        return isJsonDocument(text) || isBlob(text)
    }

    /** One unbroken run of base64/hex-like characters: not a word, not a link. */
    private fun isBlob(text: String): Boolean =
        text.length >= MIN_BLOB &&
            text.none(Char::isWhitespace) &&
            "://" !in text &&
            !text.startsWith("nostr:", ignoreCase = true) &&
            text.count(Char::isDigit) >= MIN_DIGITS &&
            BLOB.matches(text)

    /** A whole JSON object or array (checked by shape: balanced and quoted keys), not prose with braces. */
    private fun isJsonDocument(text: String): Boolean {
        val obj =
            text.startsWith("{") &&
                text.endsWith("}") &&
                text.drop(1).trimStart().let { it.startsWith("\"") || it == "}" }
        val arr =
            text.startsWith("[") && text.endsWith("]") && text.drop(1).trimStart().firstOrNull() in JSON_VALUE_STARTS
        return obj || arr
    }

    private val JSON_VALUE_STARTS = setOf('"', '{', '[', ']') + ('0'..'9') + '-'
}
