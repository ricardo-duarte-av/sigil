package pt.aguiarvieira.sigil.core.data.zap

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A lightning address's LNURL-pay endpoint (LUD-06/16), with its NIP-57 support. */
data class LnurlPay(
    val callback: HttpUrl,
    val minMsats: Long,
    val maxMsats: Long,
    /** The endpoint publishes zap receipts for zap requests sent with the payment. */
    val allowsNostr: Boolean,
    /** Who signs those receipts. */
    val nostrPubkey: String?,
    /** How long a comment it takes (0: none). */
    val commentAllowed: Int,
)

/** Something went wrong talking to the recipient's lightning service; [message] says what. */
class LnurlException(
    message: String,
) : Exception(message)

/** LNURL-pay for lightning addresses: resolve `name@domain`, then ask it for an invoice. */
@Singleton
class Lnurl
    @Inject
    constructor() {
        private val http by lazy { OkHttpClient.Builder().callTimeout(TIMEOUT_S, TimeUnit.SECONDS).build() }

        /**
         * A lightning address (`name@domain`, LUD-16) or a bech32 `lnurl1…` (LUD-06) → its pay
         * endpoint.
         */
        suspend fun resolve(address: String): LnurlPay {
            val url = LnurlBech32.decode(address) ?: wellKnown(address)
            val json = get(url)
            val callback =
                json.string("callback")?.toHttpUrlOrNull()?.takeIf { it.isHttps }
                    ?: lnurlError("${url.host} gave no usable payment endpoint")
            return LnurlPay(
                callback = callback,
                minMsats = json.long("minSendable") ?: 1,
                maxMsats = json.long("maxSendable") ?: Long.MAX_VALUE,
                allowsNostr = (json["allowsNostr"] as? JsonPrimitive)?.booleanOrNull == true,
                nostrPubkey = json.string("nostrPubkey"),
                commentAllowed = json.long("commentAllowed")?.toInt() ?: 0,
            )
        }

        /** `name@domain` → `https://domain/.well-known/lnurlp/name`. */
        private fun wellKnown(address: String): HttpUrl {
            val (name, domain) =
                address
                    .trim()
                    .lowercase()
                    .split("@")
                    .takeIf { it.size == 2 && it.all(String::isNotBlank) }
                    ?: lnurlError("Not a lightning address: $address")
            val url =
                HttpUrl
                    .Builder()
                    .scheme("https")
                    .host(domain)
                    .addPathSegments(".well-known/lnurlp")
                    .addPathSegment(name)
                    .build()
            return url
        }

        /**
         * An invoice for [msats]. [zapRequest] (a signed kind-9734 event as JSON) makes it a zap the
         * service will publish a receipt for; [comment] is sent when the service takes one.
         */
        suspend fun invoice(
            pay: LnurlPay,
            msats: Long,
            zapRequest: String?,
            comment: String?,
        ): String {
            if (msats < pay.minMsats || msats > pay.maxMsats) {
                lnurlError("Amount must be between ${pay.minMsats / MSATS} and ${pay.maxMsats / MSATS} sats")
            }
            val url =
                pay.callback
                    .newBuilder()
                    .addQueryParameter("amount", msats.toString())
                    .apply {
                        if (zapRequest != null) addQueryParameter("nostr", zapRequest)
                        if (!comment.isNullOrBlank() && pay.commentAllowed > 0) {
                            addQueryParameter("comment", comment.take(pay.commentAllowed))
                        }
                    }.build()
            val json = get(url)
            val invoice = json.string("pr") ?: lnurlError(json.string("reason") ?: "No invoice came back")
            // The invoice must be for what was asked, or a service could charge more than the user chose.
            if (ZapReceipts.amountMsats(invoice) != msats) lnurlError("The invoice is for a different amount")
            return invoice
        }

        private suspend fun get(url: HttpUrl): JsonObject =
            withContext(Dispatchers.IO) {
                val body =
                    runCatching {
                        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                            if (!response.isSuccessful) lnurlError("${url.host} answered ${response.code}")
                            response.body.string()
                        }
                    }.getOrElse { e -> throw e as? LnurlException ?: LnurlException("Couldn't reach ${url.host}") }
                val json =
                    runCatching { Json.parseToJsonElement(body).jsonObject }
                        .getOrElse { lnurlError("${url.host} sent something unreadable") }
                if (json.string("status") ==
                    "ERROR"
                ) {
                    lnurlError(json.string("reason") ?: "${url.host} refused")
                }
                json
            }

        private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.longOrNull

        private companion object {
            const val TIMEOUT_S = 15L
            const val MSATS = 1000
        }
    }

private fun lnurlError(message: String): Nothing = throw LnurlException(message)
