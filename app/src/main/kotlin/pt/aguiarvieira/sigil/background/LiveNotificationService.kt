package pt.aguiarvieira.sigil.background

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.R
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.data.notifications.Notifications
import pt.aguiarvieira.sigil.navigation.LaunchTarget
import javax.inject.Inject

/**
 * The opt-in "live notifications" mode: a foreground service that keeps the account's inbox relays
 * open, so private messages, replies and zaps are announced as they arrive instead of at the next
 * ~15-minute check. Nostr has no push servers to wake the app, so this is the way to be immediate;
 * it costs a persistent notification and some battery.
 */
@AndroidEntryPoint
class LiveNotificationService : Service() {
    @Inject lateinit var accounts: AccountStore

    @Inject lateinit var dms: DirectMessages

    @Inject lateinit var notifications: Notifications

    @Inject lateinit var system: SystemNotifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(FlowPreview::class)
    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        ServiceCompat.startForeground(
            this,
            ONGOING_ID,
            ongoing(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
            } else {
                0
            },
        )
        if (job == null) {
            job =
                scope.launch {
                    accounts.account.distinctUntilChanged().collectLatest { account ->
                        if (account == null) {
                            stopSelf()
                            return@collectLatest
                        }
                        // Anything new on either subscription: post what hasn't been announced yet.
                        merge(dms.live(account, silent = true), notifications.live(account.key).map { })
                            .debounce(ANNOUNCE_DEBOUNCE_MS)
                            .collect { runCatching { system.post(account) } }
                    }
                }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun ongoing() =
        NotificationCompat
            .Builder(this, SystemNotifications.CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.live_title))
            .setContentText(getString(R.string.live_text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    ONGOING_ID,
                    LaunchTarget.intent(this, LaunchTarget.Notifications),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            ).build()

    companion object {
        private const val ONGOING_ID = 100
        private const val ANNOUNCE_DEBOUNCE_MS = 3_000L

        /** Starts the service; call only while Sigil is in the foreground (Android's rule for this type). */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LiveNotificationService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveNotificationService::class.java))
        }
    }
}
