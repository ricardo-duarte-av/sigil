package pt.aguiarvieira.sigil.navigation

import android.content.Context
import android.content.Intent
import pt.aguiarvieira.sigil.MainActivity
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.NostrContent

/** Where an intent asks Sigil to open: a notification tap or a `nostr:` link (NIP-21). */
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
                }
            return Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_OPEN, name)
                .putExtra(EXTRA_ARG, arg)
        }

        fun from(intent: Intent?): LaunchTarget? {
            intent ?: return null
            val arg = intent.getStringExtra(EXTRA_ARG)
            return when (intent.getStringExtra(EXTRA_OPEN)) {
                "messages" -> Messages
                "chat" -> arg?.let(::Chat)
                "notifications" -> Notifications
                "note" -> arg?.let { Note(it, null) }
                "profile" -> arg?.let(::Profile)
                "wallet" -> arg?.let(::WalletConnect)
                "article" -> arg?.split(":", limit = 2)?.takeIf { it.size == 2 }?.let { Article(it[0], it[1]) }
                else -> intent.dataString?.let(::fromUri)
            }
        }

        /** `nostr:npub…`, `nprofile…`, `note…`, `nevent…`, `naddr…` (an article), or a wallet to connect. */
        private fun fromUri(uri: String): LaunchTarget? =
            if (uri.startsWith("nostr+walletconnect:")) WalletConnect(uri) else fromNostrUri(uri)

        private fun fromNostrUri(uri: String): LaunchTarget? =
            when (val part = NostrContent.parse(uri.trim()).singleOrNull()) {
                is ContentPart.Mention -> Profile(part.key.hex)
                is ContentPart.Quote -> Note(part.noteId, part.author?.hex)
                is ContentPart.Article -> Article(part.author.hex, part.d)
                else -> null
            }
    }
}
