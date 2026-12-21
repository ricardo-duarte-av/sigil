package pt.aguiarvieira.sigil.core.data.account

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import pt.aguiarvieira.sigil.core.relay.RelayPool
import kotlin.random.Random

/** A bunker's answer that isn't a result. */
class BunkerException(
    message: String,
) : IllegalStateException(message)

/**
 * NIP-46 client: asks a remote signer ("bunker") at [remote] over [relays] to sign and encrypt for
 * the account [pubKey]. Requests and answers are kind-24133 events between the bunker and a
 * throwaway client key, NIP-44 encrypted. The client key is sealed in [LocalKeyStore]
 * ([KeySlot.BunkerClient]), and the account's own key never leaves the bunker.
 *
 * When the bunker wants the user to approve on a web page (`auth_url`), [onAuthUrl] gets the URL
 * and the request keeps waiting for the real answer.
 */
class BunkerSigner(
    pubKey: HexKey,
    private val remote: HexKey,
    private val relays: List<RelayUrl>,
    private val store: LocalKeyStore,
    private val pool: RelayPool,
    private val onAuthUrl: (String) -> Unit,
) : NostrSigner(pubKey) {
    override fun isWriteable(): Boolean = true

    override fun hasForegroundSupport(): Boolean = false

    /** Sends one NIP-46 request and returns its result, or throws [BunkerException]. */
    suspend fun call(
        method: String,
        vararg params: String,
    ): String =
        store.use(KeySlot.BunkerClient) { clientKey ->
            val client = NostrSignerInternal(KeyPair(privKey = clientKey))
            exchange(client, method, params.toList())
        }

    private suspend fun exchange(
        client: NostrSignerInternal,
        method: String,
        params: List<String>,
    ): String =
        coroutineScope {
            val id = Random.nextLong().toULong().toString(RADIX)
            val payload =
                buildJsonObject {
                    put("id", id)
                    put("method", method)
                    put("params", stringArray(params))
                }.toString()
            val now = System.currentTimeMillis() / MILLIS
            val request =
                client.sign<Event>(
                    now,
                    KIND_NOSTR_CONNECT,
                    arrayOf(arrayOf("p", remote)),
                    client.nip44Encrypt(payload, remote),
                )
            val answers =
                Filter(
                    kinds = listOf(KIND_NOSTR_CONNECT),
                    authors = listOf(remote),
                    tags = mapOf("p" to listOf(client.pubKey)),
                    since = now - CLOCK_SKEW_S,
                )
            val answer =
                async {
                    pool
                        .subscribe(relays, listOf(answers))
                        .mapNotNull { (it as? RelayMessage.Received)?.event }
                        .mapNotNull { decode(client, it) }
                        .filter { it.id == id }
                        .onEach { if (it.result == AUTH_URL) it.error?.let(onAuthUrl) }
                        .first { it.result != AUTH_URL }
                }
            // Let the subscription reach the relays before the request, so the answer isn't missed.
            delay(SUBSCRIBE_HEAD_START_MS)
            pool.publish(relays, request)
            val response = withTimeout(ANSWER_TIMEOUT_MS) { answer.await() }
            response.error?.let { throw BunkerException(it) }
            response.result ?: throw BunkerException("The bunker sent an empty answer")
        }

    private class Response(
        val id: String,
        val result: String?,
        val error: String?,
    )

    private suspend fun decode(
        client: NostrSignerInternal,
        event: Event,
    ): Response? =
        runCatching {
            val json = Json.parseToJsonElement(client.nip44Decrypt(event.content, remote)) as JsonObject
            Response(
                id = json.getValue("id").jsonPrimitive.content,
                result = json["result"]?.jsonPrimitive?.contentOrNull,
                error = json["error"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() },
            )
        }.getOrNull()

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        val unsigned =
            buildJsonObject {
                put("kind", kind)
                put("content", content)
                put("tags", buildJsonArray { tags.forEach { add(stringArray(it.asList())) } })
                put("created_at", createdAt)
            }.toString()
        val signed = Event.fromJson(call("sign_event", unsigned))
        if (signed.pubKey != pubKey || signed.kind != kind || !signed.verify()) {
            throw BunkerException("The bunker returned an event that doesn't match the request")
        }
        @Suppress("UNCHECKED_CAST")
        return signed as T
    }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = call("nip04_encrypt", toPublicKey, plaintext)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = call("nip04_decrypt", fromPublicKey, ciphertext)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = call("nip44_encrypt", toPublicKey, plaintext)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = call("nip44_decrypt", fromPublicKey, ciphertext)

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent =
        throw UnsupportedOperationException("Private zaps through a bunker aren't supported")

    override suspend fun deriveKey(nonce: HexKey): HexKey = throw UnsupportedOperationException(UNSUPPORTED)

    override suspend fun signPsbt(psbtHex: String): String = throw UnsupportedOperationException(UNSUPPORTED)

    private fun stringArray(values: List<String>) = buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

    companion object {
        const val KIND_NOSTR_CONNECT = 24133
        private const val AUTH_URL = "auth_url"
        private const val UNSUPPORTED = "Not supported over NIP-46"
        private const val MILLIS = 1000L
        private const val RADIX = 36
        private const val CLOCK_SKEW_S = 10L
        private const val SUBSCRIBE_HEAD_START_MS = 300L

        /** Long enough for the user to approve on the bunker. */
        private const val ANSWER_TIMEOUT_MS = 90_000L
    }
}
