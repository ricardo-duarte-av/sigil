package pt.aguiarvieira.sigil.background

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pt.aguiarvieira.sigil.MainActivity
import pt.aguiarvieira.sigil.R
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.background.BackgroundRun
import pt.aguiarvieira.sigil.core.data.background.QuietReason
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.data.notifications.NotificationKind
import pt.aguiarvieira.sigil.core.data.notifications.Notifications
import pt.aguiarvieira.sigil.core.database.MessageEntity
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
    ) {
        /** Posts what's new since the last check and reports what it found (and why it stayed quiet). */
        suspend fun post(account: Account): BackgroundRun {
            val hex = account.key.hex
            val prefs = context.notifiedStore.data.first()
            val dmSince = prefs[key(DM, hex)]
            val activitySince = prefs[key(ACTIVITY, hex)]
            val pendingBefore = prefs[intPreferencesKey("pending_$hex")] ?: 0
            val now = System.currentTimeMillis() / MILLIS
            val pending = dms.unopenedCount()
            if (dmSince == null || activitySince == null) {
                remember(hex, now, now, pending)
                return BackgroundRun(now, 0, 0, QuietReason.FirstRun)
            }
            val messages = dms.receivedSince(account, dmSince)
            val activity =
                notifications.feed(account.key, ACTIVITY_WINDOW).first().filter {
                    it.createdAt >
                        activitySince
                }
            remember(
                hex,
                dm = messages.maxOfOrNull { it.createdAt } ?: dmSince,
                activity = activity.maxOfOrNull { it.createdAt } ?: activitySince,
                pending = pending,
            )
            val locked = messages.isEmpty() && pending > pendingBefore
            val quiet =
                when {
                    messages.isEmpty() && activity.isEmpty() && !locked -> QuietReason.NothingNew
                    appOnScreen() -> QuietReason.AppOnScreen
                    !canNotify() -> QuietReason.NotificationsOff
                    else -> null
                }
            if (quiet == null) announce(messages, activity, if (locked) pending else 0)
            return BackgroundRun(now, messages.size + if (locked) pending else 0, activity.size, quiet)
        }

        /**
         * The app is leaving the screen: everything up to now could be seen there, so later checks
         * announce only what arrives after this.
         */
        suspend fun markShown(account: Account) {
            val now = System.currentTimeMillis() / MILLIS
            remember(account.key.hex, now, now, dms.unopenedCount())
        }

        private suspend fun announce(
            messages: List<MessageEntity>,
            activity: List<Activity>,
            locked: Int,
        ) {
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

        private suspend fun remember(
            hex: String,
            dm: Long,
            activity: Long,
            pending: Int,
        ) {
            context.notifiedStore.edit {
                it[key(DM, hex)] = dm
                it[key(ACTIVITY, hex)] = activity
                it[intPreferencesKey("pending_$hex")] = pending
            }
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
                style.addMessage(message.content, message.createdAt * MILLIS, sender)
            }
            val hidden =
                builder(CHANNEL_MESSAGES)
                    .setContentTitle(context.getString(R.string.notify_message_hidden))
                    .build()
            notify(
                room.hashCode(),
                builder(CHANNEL_MESSAGES)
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
                builder(CHANNEL_MESSAGES)
                    .setContentTitle(context.resources.getQuantityString(R.plurals.notify_locked, count, count))
                    .setContentText(context.getString(R.string.notify_locked_text))
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .build(),
            )
        }

        private fun notifyReply(reply: Activity) {
            notify(
                reply.id.hashCode(),
                builder(CHANNEL_MENTIONS)
                    .setContentTitle(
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
            val reposts = items.size - reactions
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
                )
            notify(
                ACTIVITY_ID,
                builder(CHANNEL_ACTIVITY)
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

        private fun builder(channel: String): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setAutoCancel(true)
                .setContentIntent(openApp())

        private fun openApp(): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(
                    context,
                    MainActivity::class.java
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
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

        /** Whether a Sigil screen is visible (a process woken for background work isn't). */
        private suspend fun appOnScreen(): Boolean =
            withContext(Dispatchers.Main.immediate) {
                ProcessLifecycleOwner
                    .get()
                    .lifecycle.currentState
                    .isAtLeast(Lifecycle.State.STARTED)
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
            private const val DM = "dm"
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
                ).forEach { (id, name, importance) ->
                    manager.createNotificationChannel(
                        NotificationChannelCompat.Builder(id, importance).setName(context.getString(name)).build(),
                    )
                }
            }
        }
    }
