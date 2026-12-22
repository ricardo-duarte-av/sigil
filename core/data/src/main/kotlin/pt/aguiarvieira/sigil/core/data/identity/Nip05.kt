package pt.aguiarvieira.sigil.core.data.identity

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** What a domain said about a profile's NIP-05 address. */
enum class Nip05Status {
    /** The domain's `nostr.json` names this key for the address. */
    Verified,

    /** The domain answered, and not with this key: the address is claimed, not owned. */
    Mismatch,

    /** The domain couldn't be asked (offline, timeout, a redirect, a broken file): unknown. */
    Unreachable,
}

/**
 * NIP-05: `name@domain` → the key `https://domain/.well-known/nostr.json?name=name` gives. Answers
 * are remembered for a while, so scrolling past the same people doesn't refetch.
 */
@Singleton
class Nip05
    @Inject
    constructor() {
        private val http by lazy {
            OkHttpClient
                .Builder()
                .callTimeout(TIMEOUT_S, TimeUnit.SECONDS)
                .followRedirects(false) // The answer must come from the domain itself.
                .followSslRedirects(false)
                .build()
        }

        private class Cached(
            val key: PublicKey?,
            val reachable: Boolean,
            val at: Long,
        )

        private val cache = ConcurrentHashMap<String, Cached>()

        /** Whether [address] belongs to [key]. */
        suspend fun verify(
            address: String,
            key: PublicKey,
        ): Nip05Status {
            val found = resolve(address)
            return when {
                found == null -> Nip05Status.Unreachable
                found.key == key -> Nip05Status.Verified
                else -> Nip05Status.Mismatch
            }
        }

        /** The key [address] names, or null if it names none or the domain can't be reached. */
        suspend fun lookup(address: String): PublicKey? = resolve(address)?.key

        private suspend fun resolve(address: String): Cached? {
            val (name, domain) = split(address) ?: return Cached(null, reachable = true, at = 0)
            val id = "$name@$domain"
            val now = System.currentTimeMillis()
            cache[id]?.let { cached ->
                val ttl = if (cached.reachable) ANSWER_TTL_MS else RETRY_TTL_MS
                if (now - cached.at < ttl) return cached.takeIf { it.reachable }
            }
            val fetched = fetch(name, domain)
            val entry = Cached(fetched.getOrNull(), reachable = fetched.isSuccess, at = now)
            cache[id] = entry
            return entry.takeIf { it.reachable }
        }

        /** Success with the key (or null: the file names nobody by that name); failure: not reachable. */
        private suspend fun fetch(
            name: String,
            domain: String,
        ): Result<PublicKey?> =
            withContext(Dispatchers.IO) {
                runCatching {
                    val url =
                        HttpUrl
                            .Builder()
                            .scheme("https")
                            .host(domain)
                            .addPathSegments(".well-known/nostr.json")
                            .addQueryParameter("name", name)
                            .build()
                    http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val json = Json.parseToJsonElement(response.body.string()).jsonObject
                        val names = json["names"] as? JsonObject
                        (names?.get(name) as? JsonPrimitive)?.contentOrNull?.let(PublicKey::parse)
                    }
                }
            }

        companion object {
            private const val TIMEOUT_S = 8L
            private const val ANSWER_TTL_MS = 6 * 60 * 60 * 1000L
            private const val RETRY_TTL_MS = 5 * 60 * 1000L
            private val ADDRESS = Regex("""^(?:([a-z0-9._-]+)@)?([a-z0-9-]+(?:\.[a-z0-9-]+)*\.[a-z]{2,})$""")

            /** Whether [text] looks like a NIP-05 address (`name@domain`). */
            fun isAddress(text: String): Boolean = text.contains('@') && split(text) != null

            /**
             * (name, domain), lowercased; a bare `domain` is `_@domain`, as NIP-05 shows `_@` addresses.
             * Null when it isn't an address at all.
             */
            fun split(address: String): Pair<String, String>? {
                val match = ADDRESS.matchEntire(address.trim().lowercase()) ?: return null
                val name = match.groupValues[1].ifEmpty { "_" }
                return name to match.groupValues[2]
            }

            /** How an address shows: `_@domain` as just the domain. */
            fun display(address: String): String = address.trim().removePrefix("_@")
        }
    }
