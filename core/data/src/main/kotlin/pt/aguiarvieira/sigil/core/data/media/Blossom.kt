package pt.aguiarvieira.sigil.core.data.media

import android.content.Context
import android.net.Uri
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.dm.FileCipher
import pt.aguiarvieira.sigil.core.data.dm.FileMessage
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A file on a Blossom server, and what a note's `imeta` tag (NIP-92) should say about it. */
data class Uploaded(
    val url: String,
    val sha256: String,
    val mime: String,
    val size: Long,
    val width: Int? = null,
    val height: Int? = null,
    val blurhash: String? = null,
) {
    /** The `imeta` tag, with [alt] text (a description for screen readers) when there is some. */
    fun imeta(alt: String? = null): List<String> =
        listOfNotNull(
            "imeta",
            "url $url",
            "m $mime",
            "x $sha256",
            "size $size",
            if (width != null && height != null) "dim ${width}x$height" else null,
            blurhash?.let { "blurhash $it" },
            alt?.trim()?.takeIf { it.isNotEmpty() }?.let { "alt " + it.replace('\n', ' ') },
        )
}

/** Every server refused or failed; [reasons] says what each one said. */
class UploadException(
    val reasons: List<String>,
) : Exception("Upload failed: " + reasons.joinToString("; "))

/**
 * Uploads media to Blossom (BUD-01/02): to the servers in the account's kind-10063 list, else to
 * well-known public ones, trying each in turn. Photos are re-encoded first (see [MediaPreparer]),
 * which drops their EXIF data, location included.
 */
@Singleton
class Blossom
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val sync: NostrSync,
        private val dao: NostrDao,
    ) {
        private val client by lazy {
            OkHttpClient
                .Builder()
                .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
                .writeTimeout(TRANSFER_TIMEOUT_S, TimeUnit.SECONDS)
                .readTimeout(TRANSFER_TIMEOUT_S, TimeUnit.SECONDS)
                .build()
        }

        private var servers: Pair<String, List<String>>? = null

        suspend fun upload(uri: Uri): Uploaded =
            send(withContext(Dispatchers.Default) { MediaPreparer.prepare(context, uri) })

        /**
         * For a private message (NIP-17 kind 15): the prepared file is encrypted ([FileCipher])
         * before it leaves the phone, so the server stores only ciphertext.
         */
        suspend fun uploadSealed(uri: Uri): FileMessage {
            val file = withContext(Dispatchers.Default) { MediaPreparer.prepare(context, uri) }
            val sealed = withContext(Dispatchers.Default) { FileCipher.seal(file.bytes) }
            val uploaded = send(PreparedMedia(sealed.bytes, SEALED_MIME, null, null, null))
            return FileMessage(
                url = uploaded.url,
                mime = file.mime,
                sha256 = uploaded.sha256,
                originalSha256 = file.bytes.sha256(),
                size = uploaded.size,
                width = file.width,
                height = file.height,
                blurhash = file.blurhash,
                key = sealed.key,
                nonce = sealed.nonce,
            )
        }

        private suspend fun send(file: PreparedMedia): Uploaded {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val sha256 = file.bytes.sha256()
            val now = System.currentTimeMillis() / MILLIS
            // BUD-01 authorization: one signed event, valid on any server for a few minutes.
            val auth =
                signer.sign<Event>(
                    createdAt = now,
                    kind = KIND_BLOSSOM_AUTH,
                    tags =
                        arrayOf(
                            arrayOf("t", "upload"),
                            arrayOf("x", sha256),
                            arrayOf("expiration", (now + AUTH_LIFETIME_S).toString()),
                        ),
                    content = "Upload ${file.mime}",
                )
            val header = "Nostr " + Base64.getEncoder().encodeToString(auth.toJson().toByteArray())
            val url = firstAccepting(serversFor(account.key.hex), file, header)
            return Uploaded(url, sha256, file.mime, file.bytes.size.toLong(), file.width, file.height, file.blurhash)
        }

        /** Tries each server in turn; the URL from the first that takes the file. */
        private suspend fun firstAccepting(
            servers: List<String>,
            file: PreparedMedia,
            auth: String,
        ): String {
            val reasons = mutableListOf<String>()
            for (server in servers) {
                try {
                    return put(server, file, auth)
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    reasons += "${server.removePrefix("https://")}: ${e.message ?: e::class.simpleName}"
                }
            }
            throw UploadException(reasons)
        }

        private suspend fun put(
            server: String,
            file: PreparedMedia,
            auth: String,
        ): String =
            withContext(Dispatchers.IO) {
                val request =
                    Request
                        .Builder()
                        .url(server.trimEnd('/') + "/upload")
                        .header("Authorization", auth)
                        .put(file.bytes.toRequestBody(file.mime.toMediaTypeOrNull()))
                        .build()
                client.newCall(request).execute().use { response ->
                    val body = response.body.string()
                    if (!response.isSuccessful) {
                        error(response.header("X-Reason") ?: "HTTP ${response.code}")
                    }
                    val descriptor = Json.parseToJsonElement(body).jsonObject
                    (descriptor["url"] as? JsonPrimitive)?.contentOrNull ?: error("no url in the reply")
                }
            }

        /** The account's Blossom servers (BUD-03, kind 10063), then the defaults. */
        private suspend fun serversFor(me: String): List<String> {
            servers?.let { (forKey, list) -> if (forKey == me) return list }
            val write =
                dao
                    .relayLists(listOf(me))
                    .firstOrNull()
                    ?.write
                    ?.lineSequence()
                    ?.mapNotNull(RelayUrl::parse)
                    ?.toList()
                    .orEmpty()
            var newest: Event? = null
            sync.fetch(
                (write + DefaultRelays.indexers).distinct(),
                listOf(Filter(authors = listOf(me), kinds = listOf(KIND_SERVER_LIST))),
            ) { event ->
                if (event.kind ==
                    KIND_SERVER_LIST
                ) {
                    newest = listOfNotNull(newest, event).maxBy { it.createdAt }
                }
            }
            val own =
                newest
                    ?.tags
                    ?.filter { it.size > 1 && it[0] == "server" && it[1].startsWith("https://") }
                    ?.map { it[1] }
                    .orEmpty()
            return (own + DEFAULT_SERVERS).distinct().also { servers = me to it }
        }

        private fun ByteArray.sha256(): String =
            MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

        companion object {
            const val KIND_BLOSSOM_AUTH = 24242
            const val KIND_SERVER_LIST = 10063
            private const val MILLIS = 1000L
            private const val AUTH_LIFETIME_S = 600L
            private const val CONNECT_TIMEOUT_S = 15L
            private const val TRANSFER_TIMEOUT_S = 120L
            private const val SEALED_MIME = "application/octet-stream"

            /** Public servers that take signed uploads from anyone, tried in this order. */
            val DEFAULT_SERVERS =
                listOf("https://blossom.primal.net", "https://blossom.band", "https://nostr.download")
        }
    }
