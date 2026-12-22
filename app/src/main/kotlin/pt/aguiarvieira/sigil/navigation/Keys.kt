package pt.aguiarvieira.sigil.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import pt.aguiarvieira.sigil.core.nostr.NostrContent

/** A note in its thread; [author] (hex) helps find it on the author's relays. */
@Serializable data class NoteKey(
    val id: String,
    val author: String?,
) : NavKey

/** Anyone's profile, by hex public key. */
@Serializable data class UserKey(
    val pubkey: String,
) : NavKey

/** Relay settings (M2). */
@Serializable data object RelaysKey : NavKey

/** Writing a note: new, a reply to [replyTo], or a quote of [quote] (by [quoteAuthor]). */
@Serializable data class ComposeKey(
    val replyTo: String? = null,
    val quote: String? = null,
    val quoteAuthor: String? = null,
    /** Text and media (content URIs) shared from another app. */
    val sharedText: String? = null,
    val sharedMedia: List<String> = emptyList(),
) : NavKey

/** The built-in key's backup and removal. */
@Serializable data object KeyBackupKey : NavKey

/** A private conversation; [room] is the other participants' hex keys, sorted, comma-separated. */
@Serializable data class ChatKey(
    val room: String,
) : NavKey

/** Choosing who to message. */
@Serializable data object NewChatKey : NavKey

/** The private-message inbox relays (kind 10050). */
@Serializable data object InboxKey : NavKey

/** Editing the account's own profile (kind 0). */
@Serializable data object EditProfileKey : NavKey

/** The account's mute list. */
@Serializable data object MutedKey : NavKey

/** A hashtag's feed, by lowercase tag without `#`. */
@Serializable data class HashtagKey(
    val tag: String,
) : NavKey

/** Who [pubkey] follows, or (with [followers]) who follows it. */
@Serializable data class FollowsKey(
    val pubkey: String,
    val followers: Boolean,
) : NavKey

/** The account's bookmarks. */
@Serializable data object BookmarksKey : NavKey

/** App settings; [walletUri] is a Wallet Connect URI handed over by a wallet app, to connect. */
@Serializable data class SettingsKey(
    val walletUri: String? = null,
) : NavKey

/** Changing how the signed-in account signs (or adding a key to a read-only one). */
@Serializable data object ChangeSignerKey : NavKey

/** A NIP-23 article, by its author (hex) and `d` tag. */
@Serializable data class ArticleKey(
    val author: String,
    val d: String,
) : NavKey

/** The connected wallet's balance and history. */
@Serializable data object WalletKey : NavKey

/** The account's people lists. */
@Serializable data object ListsKey : NavKey

/** The account's NIP-29 groups. */
@Serializable data object GroupsKey : NavKey

/** One NIP-29 group's chat, by its relay and id. */
@Serializable data class GroupKey(
    val relay: String,
    val id: String,
) : NavKey

/** Writing a new article ([d] null) or editing one of the account's own. */
@Serializable data class ArticleEditorKey(
    val d: String? = null,
) : NavKey

/** The account's NIP-72 communities and ones to discover. */
@Serializable data object CommunitiesKey : NavKey

/** One NIP-72 community, by its owner and `d`. */
@Serializable data class CommunityKey(
    val owner: String,
    val d: String,
) : NavKey

/** A NIP-53 live stream, by its event's owner and `d`. */
@Serializable data class LiveKey(
    val owner: String,
    val d: String,
) : NavKey

/** A NIP-52 calendar event, by its kind (date or time based), author and `d`. */
@Serializable data class CalendarEventKey(
    val kind: Int,
    val author: String,
    val d: String,
) : NavKey

/** Follow packs to discover. */
@Serializable data object FollowPacksKey : NavKey

/** One follow pack, by its author and `d`. */
@Serializable data class FollowPackKey(
    val author: String,
    val d: String,
) : NavKey

/** Custom feed services (NIP-90) to pick from. */
@Serializable data object CustomFeedsKey : NavKey

/** One custom feed, by its service's key and announcement `d`. */
@Serializable data class CustomFeedKey(
    val provider: String,
    val d: String,
) : NavKey

/** Where an `naddr` link to a live stream, calendar event or community leads; null for other kinds. */
fun addressKey(
    kind: Int,
    author: String,
    d: String,
): NavKey? =
    when (kind) {
        NostrContent.KIND_LIVE -> LiveKey(author, d)
        NostrContent.KIND_COMMUNITY -> CommunityKey(author, d)
        NostrContent.KIND_CALENDAR_DATE, NostrContent.KIND_CALENDAR_TIME -> CalendarEventKey(kind, author, d)
        NostrContent.KIND_ARTICLE -> ArticleKey(author, d)
        else -> null
    }
