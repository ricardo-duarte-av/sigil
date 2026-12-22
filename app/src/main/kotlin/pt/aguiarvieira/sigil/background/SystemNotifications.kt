package pt.aguiarvieira.sigil.background

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pt.aguiarvieira.sigil.R
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.background.BackgroundRun
import pt.aguiarvieira.sigil.core.data.background.QuietReason
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.data.dm.Nip17
import pt.aguiarvieira.sigil.core.data.notifications.NotificationKind
import pt.aguiarvieira.sigil.core.data.notifications.Notifications
import pt.aguiarvieira.sigil.core.data.settings.Settings
import pt.aguiarvieira.sigil.core.database.MessageEntity
import pt.aguiarvieira.sigil.navigation.LaunchTarget
import javax.inject.Inject
import javax.inject.Singleton
import pt.aguiarvieira.sigil.core.data.notifications.Notification as Activity

private val Context.notifiedStore by preferencesDataStore(name = "system_notifications")

/**
 * Posts system notifications for what arrived since the last time: private messages (their text
 * hidden on the lock screen), replies and mentions, and a summary of likes and reposts. Nothing is
 * posted while Sigil is on screen, and history from before the first run is never announced.
 */
@Singleton
class SystemNotifications
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val dms: DirectMessages,
        private val notifications: Notifications,
        private val repository: NostrRepository,
        private val settings: Settings,
    ) {
        /** Posts what's new since the last check and reports what it found (and why it stayed quiet). */
        suspend fun post(account: Account): BackgroundRun {
            val hex = account.key.hex
            val now = System.currentTimeMillis() / MILLIS
            val activitySince = context.notifiedStore.data.first()[key(ACTIVITY, hex)]
            if (activitySince == null) {
                // First run: only the notifications feed has a backlog to skip; DMs track each message.
                rememberActivity(hex, now)
                return BackgroundRun(now, 0, 0, QuietReason.FirstRun)
            }
            val dms = dms.unannounced(account)
            val activity =
                notifications.feed(account.key, ACTIVITY_WINDOW).first().filter {
                    it.createdAt >
                        activitySince
                }
            val quiet =
                when {
                    dms.messages.isEmpty() && dms.sealed == 0 && activity.isEmpty() -> QuietReason.NothingNew

                    // Not marked: they're announced once Sigil leaves the screen, unless Messages shows them first.
                    appOnScreen() -> return BackgroundRun(
                        now,
                        dms.messages.size + dms.sealed,
                        activity.size,
                        QuietReason.AppOnScreen
                    )

                    !canNotify() -> QuietReason.NotificationsOff

                    else -> null
                }
            if (quiet == null) announce(dms.messages, activity, dms.sealed)
            this.dms.markAnnounced(dms.wrapIds)
            activity.maxOfOrNull { it.createdAt }?.let { rememberActivity(hex, it) }
            return BackgroundRun(now, dms.messages.size + dms.sealed, activity.size, quiet)
        }

        /**
         * Sigil is leaving the screen: notes and reactions were there to see in the app, so later
         * checks announce only newer ones. (Private messages count as seen only on the Messages screen.)
         */
        suspend fun markShown(account: Account) {
            rememberActivity(account.key.hex, System.currentTimeMillis() / MILLIS)
        }

        private suspend fun rememberActivity(
            hex: String,
            at: Long,
        ) {
            context.notifiedStore.edit { it[key(ACTIVITY, hex)] = at }
        }

        /** Announces what the settings let through; the rest still counts as announced. */
        private suspend fun announce(
            allMessages: List<MessageEntity>,
            allActivity: List<Activity>,
            allLocked: Int,
        ) {
            val wanted = settings.values.first()
            val messages = if (wanted.notifyMessages) allMessages else emptyList()
            val locked = if (wanted.notifyMessages) allLocked else 0
            val activity =
                allActivity.filter {
                    if (it.kind == NotificationKind.Reply) wanted.notifyReplies else wanted.notifyActivity
                }
            val people =
                repository
                    .profiles(
                        (messages.map { it.sender } + activity.map { it.actor.hex }).distinct()
                    ).first()
            messages.groupBy { it.room }.forEach { (room, inRoom) -> notifyMessages(room, inRoom, people) }
            if (locked > 0) notifyLockedMessages(locked)
            activity.filter { it.kind == NotificationKind.Reply }.take(MAX_REPLIES).forEach(::notifyReply)
            notifyReactions(activity.filter { it.kind != NotificationKind.Reply })
        }

        private fun notifyMessages(
            room: String,
            messages: List<MessageEntity>,
            people: Map<String, Profile>,
        ) {
            val me = Person.Builder().setName(context.getString(R.string.notify_you)).build()
            val style = NotificationCompat.MessagingStyle(me)
            messages.sortedBy { it.createdAt }.forEach { message ->
                val sender =
                    Person
                        .Builder()
                        .setName(nameOf(message.sender, people))
                        .setKey(message.sender)
                        .build()
                val text = if (message.kind == Nip17.KIND_FILE) "📎" else message.content
                style.addMessage(text, message.createdAt * MILLIS, sender)
            }
            val hidden =
                builder(CHANNEL_MESSAGES, LaunchTarget.Chat(room), room.hashCode())
                    .setContentTitle(context.getString(R.string.notify_message_hidden))
                    .build()
            notify(
                room.hashCode(),
                builder(CHANNEL_MESSAGES, LaunchTarget.Chat(room), room.hashCode())
                    .setStyle(style)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(hidden)
                    .build(),
            )
        }

        /** Messages a signer app must open: say they're there, without content. */
        private fun notifyLockedMessages(count: Int) {
            notify(
                LOCKED_ID,
                builder(CHANNEL_MESSAGES, LaunchTarget.Messages, LOCKED_ID)
                    .setContentTitle(context.resources.getQuantityString(R.plurals.notify_locked, count, count))
                    .setContentText(context.getString(R.string.notify_locked_text))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.notify_locked_text)))
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .build(),
            )
        }

        private fun notifyReply(reply: Activity) {
            notify(
                reply.id.hashCode(),
                builder(
                    CHANNEL_MENTIONS,
                    reply.noteId?.let { LaunchTarget.Note(it, null) } ?: LaunchTarget.Notifications,
                    reply.id.hashCode()
                ).setContentTitle(
                    context.getString(
                        R.string.notify_replied,
                        reply.actorName ?: shortKey(reply.actor.npub)
                    )
                ).setContentText(reply.content)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(reply.content))
                    .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                    .build(),
            )
        }

        private fun notifyReactions(items: List<Activity>) {
            if (items.isEmpty()) return
            val reactions = items.count { it.kind == NotificationKind.Reaction }
            val zaps = items.count { it.kind == NotificationKind.Zap }
            val reposts = items.size - reactions - zaps
            val parts =
                listOfNotNull(
                    reactions.takeIf { it > 0 }?.let {
                        context.resources.getQuantityString(
                            R.plurals.notify_likes,
                            it,
                            it
                        )
                    },
                    reposts.takeIf { it > 0 }?.let {
                        context.resources.getQuantityString(
                            R.plurals.notify_reposts,
                            it,
                            it
                        )
                    },
                    zaps.takeIf { it > 0 }?.let { context.resources.getQuantityString(R.plurals.notify_zaps, it, it) },
                )
            notify(
                ACTIVITY_ID,
                builder(CHANNEL_ACTIVITY, LaunchTarget.Notifications, ACTIVITY_ID)
                    .setContentTitle(context.getString(R.string.notify_activity, parts.joinToString(", ")))
                    .setContentText(
                        items
                            .mapNotNull { it.actorName }
                            .distinct()
                            .take(NAMES)
                            .joinToString(", ")
                    ).setOnlyAlertOnce(true)
                    .build(),
            )
        }

        private fun builder(
            channel: String,
            target: LaunchTarget,
            requestCode: Int,
        ): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setAutoCancel(true)
                .setContentIntent(
                    // One request code per target, so each notification keeps its own destination.
                    PendingIntent.getActivity(
                        context,
                        requestCode,
                        LaunchTarget.intent(context, target),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )

        private fun notify(
            id: Int,
            notification: Notification,
        ) {
            val manager = NotificationManagerCompat.from(context)
            val allowed =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            if (allowed && manager.areNotificationsEnabled()) manager.notify(id, notification)
        }

        /**
         * Whether someone is looking at Sigil right now: the screen is on and unlocked, and a Sigil
         * activity is in front. The lifecycle alone isn't enough: with the screen off, an activity
         * can still count as started.
         */
        private suspend fun appOnScreen(): Boolean {
            val power = context.getSystemService(PowerManager::class.java)
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            if (power?.isInteractive != true || keyguard?.isKeyguardLocked != false) return false
            return withContext(Dispatchers.Main.immediate) {
                ProcessLifecycleOwner
                    .get()
                    .lifecycle.currentState
                    .isAtLeast(Lifecycle.State.RESUMED)
            }
        }

        private fun canNotify(): Boolean =
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                (
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                )

        private fun nameOf(
            hex: String,
            people: Map<String, Profile>,
        ): String = people[hex]?.name ?: people[hex]?.handle ?: shortKey(hex)

        private fun shortKey(value: String): String = value.take(SHORT) + "…"

        companion object {
            const val CHANNEL_MESSAGES = "messages"
            const val CHANNEL_MENTIONS = "mentions"
            const val CHANNEL_ACTIVITY = "activity"
            const val CHANNEL_LIVE = "live"
            private const val ACTIVITY = "activity"
            private const val MILLIS = 1000
            private const val ACTIVITY_WINDOW = 100
            private const val MAX_REPLIES = 5
            private const val NAMES = 3
            private const val SHORT = 12
            private const val LOCKED_ID = 1
            private const val ACTIVITY_ID = 2

            private fun key(
                kind: String,
                hex: String,
            ): Preferences.Key<Long> = longPreferencesKey("${kind}_$hex")

            fun createChannels(context: Context) {
                val manager = NotificationManagerCompat.from(context)
                listOf(
                    Triple(CHANNEL_MESSAGES, R.string.channel_messages, NotificationManagerCompat.IMPORTANCE_HIGH),
                    Triple(CHANNEL_MENTIONS, R.string.channel_mentions, NotificationManagerCompat.IMPORTANCE_DEFAULT),
                    Triple(CHANNEL_ACTIVITY, R.string.channel_activity, NotificationManagerCompat.IMPORTANCE_LOW),
                    Triple(CHANNEL_LIVE, R.string.channel_live, NotificationManagerCompat.IMPORTANCE_MIN),
                ).forEach { (id, name, importance) ->
                    manager.createNotificationChannel(
                        NotificationChannelCompat.Builder(id, importance).setName(context.getString(name)).build(),
                    )
                }
            }
        }
    }
