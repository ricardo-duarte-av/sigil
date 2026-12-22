package pt.aguiarvieira.sigil.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import pt.aguiarvieira.sigil.MainActivity
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.NostrContent

/**
 * Where an intent asks Sigil to open: a notification tap, a `nostr:` link (NIP-21), a Nostr web
 * app's link, or something shared from another app.
 */
sealed interface LaunchTarget {
    data object Messages : LaunchTarget

    data class Chat(
        val room: String,
    ) : LaunchTarget

    data object Notifications : LaunchTarget

    /** A NIP-47 `nostr+walletconnect://` URI to connect, from a wallet app. */
    data class WalletConnect(
        val uri: String,
    ) : LaunchTarget

    data class Note(
        val id: String,
        val author: String?,
    ) : LaunchTarget

    data class Profile(
        val pubkey: String,
    ) : LaunchTarget

    /** A NIP-23 article, from a `nostr:naddr…` link. */
    data class Article(
        val pubkey: String,
        val d: String,
    ) : LaunchTarget

    /** A live stream, calendar event or community, from a `nostr:naddr…` link. */
    data class Address(
        val kind: Int,
        val pubkey: String,
        val d: String,
    ) : LaunchTarget

    /** Text and media shared from another app, for a new note. */
    data class Share(
        val text: String?,
        val media: List<String>,
    ) : LaunchTarget

    /** A web link Sigil was offered but can't open itself: it goes on to the browser. */
    data class Browser(
        val url: String,
    ) : LaunchTarget

    companion object {
        private const val EXTRA_OPEN = "pt.aguiarvieira.sigil.OPEN"
        private const val EXTRA_ARG = "pt.aguiarvieira.sigil.ARG"

        /** An intent for MainActivity that opens [target]. */
        fun intent(
            context: Context,
            target: LaunchTarget,
        ): Intent {
            val (name, arg) =
                when (target) {
                    Messages -> "messages" to null
                    is Chat -> "chat" to target.room
                    Notifications -> "notifications" to null
                    is Note -> "note" to target.id
                    is Profile -> "profile" to target.pubkey
                    is WalletConnect -> "wallet" to target.uri
                    is Article -> "article" to "${target.pubkey}:${target.d}"
                    is Address -> "address" to "${target.kind}:${target.pubkey}:${target.d}"
                    is Share, is Browser -> error("Not opened from a notification")
                }
            return Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_OPEN, name)
                .putExtra(EXTRA_ARG, arg)
        }

        fun from(intent: Intent?): LaunchTarget? {
            intent ?: return null
            if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
                return shared(intent)
            }
            val arg = intent.getStringExtra(EXTRA_ARG)
            return when (intent.getStringExtra(EXTRA_OPEN)) {
                "messages" -> Messages
                "chat" -> arg?.let(::Chat)
                "notifications" -> Notifications
                "note" -> arg?.let { Note(it, null) }
                "profile" -> arg?.let(::Profile)
                "wallet" -> arg?.let(::WalletConnect)
                "article" -> arg?.split(":", limit = 2)?.takeIf { it.size == 2 }?.let { Article(it[0], it[1]) }
                "address" -> arg?.let(::address)
                else -> intent.dataString?.let(::fromUri)
            }
        }

        /**
         * `nostr:npub…`, `nprofile…`, `note…`, `nevent…`, `naddr…` (an article), a wallet to
         * connect, or a web app's link with one of those in it (njump.me/npub…, primal.net/e/…).
         */
        internal fun fromUri(uri: String): LaunchTarget? =
            when {
                uri.startsWith("nostr+walletconnect:") -> WalletConnect(uri)
                uri.startsWith("https://") || uri.startsWith("http://") -> fromWebLink(uri)
                else -> fromNostrUri(uri)
            }

        private val ENTITY = Regex("(npub1|nprofile1|note1|nevent1|naddr1)[02-9ac-hj-np-z]+")

        private fun fromWebLink(url: String): LaunchTarget =
            ENTITY.find(url.lowercase())?.value?.let { fromNostrUri("nostr:$it") } ?: Browser(url)

        private fun shared(intent: Intent): LaunchTarget? {
            val text =
                listOfNotNull(
                    intent.getStringExtra(Intent.EXTRA_SUBJECT),
                    intent.getStringExtra(Intent.EXTRA_TEXT),
                ).distinct().joinToString("\n\n").takeIf { it.isNotBlank() }
            val media =
                if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                    IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                } else {
                    listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                }
            val type = intent.type.orEmpty()
            val kept = media.takeIf { type.startsWith("image/") || type.startsWith("video/") }.orEmpty()
            return if (text == null && kept.isEmpty()) null else Share(text, kept.map(Uri::toString))
        }

        private fun address(arg: String): Address? {
            val parts = arg.split(":", limit = ADDRESS_PARTS)
            val kind = parts.firstOrNull()?.toIntOrNull()
            return if (parts.size == ADDRESS_PARTS && kind != null) Address(kind, parts[1], parts[2]) else null
        }

        private const val ADDRESS_PARTS = 3

        private fun fromNostrUri(uri: String): LaunchTarget? =
            when (val part = NostrContent.parse(uri.trim()).singleOrNull()) {
                is ContentPart.Mention -> Profile(part.key.hex)
                is ContentPart.Quote -> Note(part.noteId, part.author?.hex)
                is ContentPart.Article -> Article(part.author.hex, part.d)
                is ContentPart.Address -> Address(part.kind, part.author.hex, part.d)
                else -> null
            }
    }
}
