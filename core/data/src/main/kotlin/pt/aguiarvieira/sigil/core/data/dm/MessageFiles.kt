package pt.aguiarvieira.sigil.core.data.dm

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.database.MessageReactionEntity
import pt.aguiarvieira.sigil.core.database.NostrDao
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A kind-15 message's encrypted file: where it is, what it is, and how to open it. */
data class Attachment(
    val url: String,
    val mime: String,
    val key: ByteArray,
    val nonce: ByteArray,
    val width: Int?,
    val height: Int?,
    val blurhash: String?,
) {
    val isImage: Boolean get() = mime.startsWith("image/")
    val isVideo: Boolean get() = mime.startsWith("video/")

    override fun equals(other: Any?): Boolean = other is Attachment && other.url == url

    override fun hashCode(): Int = url.hashCode()
}

/**
 * Files sent in private messages: downloaded and decrypted once, into the app's own cache (never
 * backed up), and deleted with the opened messages on sign-out. Also the reactions to messages.
 */
@Singleton
class MessageFiles
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val dao: NostrDao,
    ) {
        private val client by lazy {
            OkHttpClient
                .Builder()
                .connectTimeout(TIMEOUT_S, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_S, TimeUnit.SECONDS)
                .build()
        }

        private val folder get() = File(context.cacheDir, FOLDER)

        fun reactions(room: String): Flow<List<MessageReactionEntity>> = dao.messageReactions(room)

        /** The decrypted file of message [id], fetching it first if needed. Throws when it can't. */
        suspend fun open(
            id: String,
            attachment: Attachment,
        ): File =
            withContext(Dispatchers.IO) {
                val file = File(folder, id.filter(Char::isLetterOrDigit))
                if (file.exists()) return@withContext file
                val request = Request.Builder().url(attachment.url).build()
                val sealed =
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        response.body.bytes()
                    }
                val plain = FileCipher.open(sealed, attachment.key, attachment.nonce)
                folder.mkdirs()
                val partial = File(folder, file.name + ".part")
                partial.writeBytes(plain)
                partial.renameTo(file)
                file
            }

        /** Deletes every opened file (sign-out, account switch). */
        suspend fun clear() {
            withContext(Dispatchers.IO) { folder.deleteRecursively() }
        }

        companion object {
            private const val FOLDER = "dm-files"
            private const val TIMEOUT_S = 60L

            /** The attachment a kind-15 message's [url] and tags ([tagsJson]) describe, if they're usable. */
            fun attachment(
                url: String,
                tagsJson: String,
            ): Attachment? {
                val tags = EventIngestor.tagsFromJson(tagsJson)

                fun tag(name: String) = tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)
                val algorithm = tag("encryption-algorithm")?.lowercase()
                val key = tag("decryption-key")?.let(FileCipher::unhex)
                val nonce = tag("decryption-nonce")?.let(FileCipher::unhex)
                val usable = url.startsWith("https://") && (algorithm == null || algorithm == FileCipher.ALGORITHM)
                if (!usable || key == null || nonce == null) return null
                val dim = tag("dim")?.lowercase()?.split('x')
                return Attachment(
                    url = url,
                    mime = tag("file-type")?.lowercase() ?: "application/octet-stream",
                    key = key,
                    nonce = nonce,
                    width = dim?.getOrNull(0)?.toIntOrNull(),
                    height = dim?.getOrNull(1)?.toIntOrNull(),
                    blurhash = tag("blurhash"),
                )
            }
        }
    }
