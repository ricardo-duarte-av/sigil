package pt.aguiarvieira.sigil.screenshots

import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.Reaction
import pt.aguiarvieira.sigil.core.data.background.BackgroundRun
import pt.aguiarvieira.sigil.core.data.identity.Nip05Status
import pt.aguiarvieira.sigil.core.data.notifications.Notification
import pt.aguiarvieira.sigil.core.data.notifications.NotificationKind
import pt.aguiarvieira.sigil.core.data.status.UserStatus
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteInteractions
import pt.aguiarvieira.sigil.feature.feed.Feed
import pt.aguiarvieira.sigil.feature.feed.HomeState
import pt.aguiarvieira.sigil.feature.notifications.NotificationGroup
import pt.aguiarvieira.sigil.feature.notifications.NotificationsState
import pt.aguiarvieira.sigil.feature.profile.ProfileState
import pt.aguiarvieira.sigil.feature.thread.ThreadState
import java.security.MessageDigest

/**
 * Made-up people and notes for the README screenshots. Nothing here comes from a relay, so the
 * pictures show only what's written below. Nobody has a picture: everyone wears their sigil.
 */
internal object SampleData {
    private val now = System.currentTimeMillis() / 1000

    private fun ago(minutes: Int): Long = now - minutes * 60L

    private fun key(seed: String): PublicKey {
        val hex = MessageDigest.getInstance("SHA-256").digest("sigil-readme-$seed".toByteArray())
        return requireNotNull(PublicKey.parse(hex.joinToString("") { "%02x".format(it) }))
    }

    private fun id(seed: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest("sigil-note-$seed".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private class Person(
        val name: String,
    ) {
        val key = key(name)
    }

    private val ana = Person("Ana Lima")
    private val bruno = Person("Bruno Costa")
    private val mira = Person("Mira")
    private val tomas = Person("Tomás Reis")
    private val joana = Person("Joana Alves")
    private val kai = Person("Kai")

    private fun note(
        seed: String,
        by: Person,
        minutesAgo: Int,
        content: String,
        replyTo: String? = null,
        root: String? = replyTo,
    ) = Note(
        id = id(seed),
        author = by.key,
        authorName = by.name,
        authorPicture = null,
        createdAt = ago(minutesAgo),
        content = content,
        rootId = root,
        replyToId = replyTo,
        isRepost = false,
        reposted = null,
    )

    private fun repost(
        seed: String,
        by: Person,
        of: Note,
    ) = Note(
        id = id(seed),
        author = by.key,
        authorName = by.name,
        authorPicture = null,
        createdAt = of.createdAt,
        content = "",
        rootId = null,
        replyToId = null,
        isRepost = true,
        reposted = of,
    )

    private val sunrise =
        note(
            "sunrise",
            ana,
            4,
            "Caught the sunrise from the lighthouse this morning. Twenty minutes of orange, then fog rolled " +
                "in and took the whole coast. Worth the 5 am alarm. #photography",
        )
    private val relay =
        note(
            "relay",
            bruno,
            18,
            "Moved my notes to a second relay today. Nothing to migrate, nothing to export: same key, same " +
                "followers, the client just asks one more place. Still the best part of #nostr.",
        )
    private val bread =
        note(
            "bread",
            mira,
            42,
            "Day 3 of the sourdough starter. It doubled overnight and smells like green apples, which the " +
                "internet tells me is a good sign. Bread on Saturday if it keeps this up.",
        )
    private val trail =
        note(
            "trail",
            tomas,
            95,
            "Trail report: the ridge path is open again after the storm. Muddy in the first kilometre, " +
                "dry and wide after that. Bring water, the spring at the top is still low. #hiking",
        )

    val home =
        HomeState(
            feed = Feed.Following,
            hashtags = listOf("photography", "hiking", "coffee", "nostr"),
            notes = listOf(sunrise, repost("relay-repost", joana, relay), bread, trail),
            loading = false,
        )

    private val question =
        note(
            "question",
            kai,
            130,
            "What's one small thing you changed this year that made your days better?",
        )
    private val answer =
        note(
            "answer",
            ana,
            110,
            "Leaving the phone in another room for the first hour of the day. I read more, I notice the " +
                "light, and the feed is still there when I get to it.",
            replyTo = question.id,
        )
    private val replies =
        listOf(
            note(
                "reply-1",
                bruno,
                96,
                "Same here, plus a paper notebook by the bed. Fewer tabs, more ideas.",
                replyTo = answer.id,
                root = question.id,
            ),
            note("reply-2", joana, 61, "Stealing this. Starting tomorrow.", replyTo = answer.id, root = question.id),
            note(
                "reply-3",
                mira,
                27,
                "Walking to work. 25 minutes, no headphones, every day.",
                replyTo = question.id,
            ),
        )

    val thread = ThreadState(focusId = answer.id, notes = listOf(question, answer) + replies, loading = false)

    val interactions =
        NoteInteractions(
            reactions = mapOf(sunrise.id to Reaction.Like, answer.id to Reaction.Like),
            reposted = setOf(relay.id),
            onReply = {},
            onQuote = {},
            onReact = { _, _ -> },
            onRepost = {},
            zapped = setOf(trail.id),
            zapSats = mapOf(trail.id to 2_100L),
        )

    private val ownNote =
        note(
            "own-1",
            ana,
            4,
            sunrise.content,
        )
    private val ownNote2 =
        note(
            "own-2",
            ana,
            300,
            "New lens arrived. A 35 mm prime, the one I kept borrowing from a friend. Test shots this weekend " +
                "along the river, if the weather holds.",
        )

    private fun notification(
        seed: String,
        kind: NotificationKind,
        by: Person,
        minutesAgo: Int,
        content: String,
        noteContent: String?,
        sats: Long = 0,
    ) = Notification(
        id = id("notification-$seed"),
        kind = kind,
        actor = by.key,
        actorName = by.name,
        actorPicture = null,
        createdAt = ago(minutesAgo),
        noteId = id("own-1"),
        content = content,
        noteContent = noteContent,
        sats = sats,
    )

    val notifications =
        NotificationsState(
            groups =
                listOf(
                    NotificationGroup(
                        key = "reply",
                        kind = NotificationKind.Reply,
                        items =
                            listOf(
                                notification(
                                    "reply",
                                    NotificationKind.Reply,
                                    bruno,
                                    2,
                                    "That fog line is unreal. Which lighthouse? I'd love to try it before winter.",
                                    null,
                                ),
                            ),
                        new = true,
                    ),
                    NotificationGroup(
                        key = "likes",
                        kind = NotificationKind.Reaction,
                        items =
                            listOf(mira, joana, kai, tomas).mapIndexed { i, who ->
                                notification("like-$i", NotificationKind.Reaction, who, 3 + i * 5, "+", sunrise.content)
                            },
                        new = true,
                    ),
                    NotificationGroup(
                        key = "zap",
                        kind = NotificationKind.Zap,
                        items =
                            listOf(
                                notification(
                                    "zap",
                                    NotificationKind.Zap,
                                    tomas,
                                    48,
                                    "For the sunrise ☀️",
                                    sunrise.content,
                                    sats = 2_100,
                                ),
                            ),
                        new = false,
                    ),
                    NotificationGroup(
                        key = "repost",
                        kind = NotificationKind.Repost,
                        items =
                            listOf(
                                notification("repost-1", NotificationKind.Repost, joana, 75, "", ownNote2.content),
                                notification("repost-2", NotificationKind.Repost, kai, 160, "", ownNote2.content),
                            ),
                        new = false,
                    ),
                    NotificationGroup(
                        key = "emoji",
                        kind = NotificationKind.Reaction,
                        items =
                            listOf(
                                notification("emoji", NotificationKind.Reaction, bruno, 290, "📷", ownNote2.content),
                            ),
                        new = false,
                    ),
                ),
            refreshing = false,
            loading = false,
            background = BackgroundRun(at = ago(6), messages = 0, activity = 3, quiet = null),
        )

    val profile =
        ProfileState(
            key = ana.key,
            profile =
                Profile(
                    key = ana.key,
                    name = ana.name,
                    handle = "ana",
                    picture = null,
                    banner = null,
                    about = "Photographer by the sea. Lighthouses, fog and the occasional sourdough loaf.",
                    nip05 = "ana@example.com",
                    lud16 = "ana@example.com",
                    website = null,
                ),
            notes = listOf(ownNote, ownNote2),
            following = 214,
            isOwn = true,
            readOnly = false,
            loading = false,
            hashtags = listOf("photography", "lighthouses", "sourdough"),
            nip05 = Nip05Status.Verified,
            statuses = listOf(UserStatus(UserStatus.GENERAL, "Out shooting the coast 📷", url = null)),
        )
}
