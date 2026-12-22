package pt.aguiarvieira.sigil.core.data.account

import pt.aguiarvieira.sigil.core.data.calendar.CalendarEvents
import pt.aguiarvieira.sigil.core.data.communities.Communities
import pt.aguiarvieira.sigil.core.data.di.DataModule
import pt.aguiarvieira.sigil.core.data.dm.Nip17
import pt.aguiarvieira.sigil.core.data.feeds.CustomFeeds
import pt.aguiarvieira.sigil.core.data.groups.Groups
import pt.aguiarvieira.sigil.core.data.lists.PeopleLists
import pt.aguiarvieira.sigil.core.data.live.LiveChat
import pt.aguiarvieira.sigil.core.data.media.Blossom
import pt.aguiarvieira.sigil.core.data.poll.NoteKinds
import pt.aguiarvieira.sigil.core.data.status.UserStatuses
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.write.Reports
import pt.aguiarvieira.sigil.core.data.zap.Zapper
import pt.aguiarvieira.sigil.core.nostr.NostrContent

/**
 * Everything Sigil asks the account's key to do, so a signer app (NIP-55) or a bunker (NIP-46) can
 * be asked to allow it once, up front, instead of prompting each time. A feature that signs a new
 * kind adds it here, or the signer will prompt for it.
 */
object SignerPermissions {
    /** The event kinds Sigil signs as the account. */
    val kinds: List<Int> =
        listOf(
            EventIngestor.KIND_METADATA,
            EventIngestor.KIND_NOTE,
            EventIngestor.KIND_FOLLOWS,
            EventIngestor.KIND_DELETION,
            EventIngestor.KIND_REPOST,
            EventIngestor.KIND_REACTION,
            KIND_SEAL,
            Zapper.KIND_ZAP_REQUEST,
            EventIngestor.KIND_MUTE_LIST,
            EventIngestor.KIND_RELAY_LIST,
            EventIngestor.KIND_BOOKMARKS,
            PeopleLists.KIND_FOLLOW_SET,
            NoteKinds.KIND_POLL,
            NoteKinds.KIND_POLL_RESPONSE,
            NoteKinds.KIND_HIGHLIGHT,
            Groups.KIND_CHAT,
            LiveChat.KIND_CHAT,
            UserStatuses.KIND,
            CalendarEvents.KIND_RSVP,
            CustomFeeds.KIND_REQUEST,
            Reports.KIND,
            NostrContent.KIND_ARTICLE,
            Communities.KIND_COMMENT,
            Communities.KIND_LIST,
            Groups.KIND_JOIN,
            Groups.KIND_LEAVE,
            Groups.KIND_GROUP_LIST,
            EventIngestor.KIND_INTERESTS,
            Nip17.KIND_DM_RELAYS,
            Nip17.KIND_MESSAGE,
            Nip17.KIND_FILE,
            DataModule.KIND_RELAY_AUTH,
            Blossom.KIND_BLOSSOM_AUTH,
        )

    /** Private messages and private mutes (NIP-44); older clients' private mutes (NIP-04, read only). */
    private val crypto = listOf("nip44_encrypt", "nip44_decrypt", "nip04_decrypt")

    /** NIP-55's `permissions` extra for `get_public_key`: a JSON list of `{type, kind}`. */
    val nip55: String =
        (kinds.map { """{"type":"sign_event","kind":$it}""" } + crypto.map { """{"type":"$it"}""" })
            .joinToString(",", "[", "]")

    /** NIP-46's `connect` permissions: `sign_event:<kind>` and method names, comma separated. */
    val nip46: String = (kinds.map { "sign_event:$it" } + crypto).joinToString(",")

    /** NIP-59 seal: the account-signed layer of a private message. */
    private const val KIND_SEAL = 13
}
