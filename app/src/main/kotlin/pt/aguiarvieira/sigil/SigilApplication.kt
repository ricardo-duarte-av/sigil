package pt.aguiarvieira.sigil

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.background.LiveNotificationService
import pt.aguiarvieira.sigil.background.SyncWorker
import pt.aguiarvieira.sigil.background.SystemNotifications
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.settings.Settings
import pt.aguiarvieira.sigil.core.data.zap.ZapVerifier
import javax.inject.Inject

@HiltAndroidApp
class SigilApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var accounts: AccountStore

    @Inject lateinit var system: SystemNotifications

    @Inject lateinit var settings: Settings

    @Inject lateinit var zapVerifier: ZapVerifier

    private val scope = MainScope()

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    /** Coil's defaults plus animated GIF/WebP (Android's own decoder: API 28+, the min SDK). */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader
            .Builder(context)
            .components { add(AnimatedImageDecoder.Factory()) }
            .build()

    override fun onCreate() {
        super.onCreate()
        SystemNotifications.createChannels(this)
        zapVerifier.start()
        scope.launch {
            settings.values.map { it.backgroundChecks }.distinctUntilChanged().collect { on ->
                if (on) SyncWorker.schedule(this@SigilApplication) else SyncWorker.cancel(this@SigilApplication)
            }
        }
        // Live notifications: on while the setting is and someone is signed in. Android only lets the
        // service start from the foreground, which is where the switch is flipped (or Sigil is opened).
        scope.launch {
            combine(
                settings.values.map { it.liveNotifications },
                accounts.account.map { it != null }
            ) { live, signedIn ->
                live && signedIn
            }.distinctUntilChanged().collect { on ->
                if (!on) LiveNotificationService.stop(this@SigilApplication)
            }
        }
        // Leaving the screen: what was there to see counts as seen, so it isn't announced later.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    scope.launch { startLiveIfWanted() }
                }

                override fun onStop(owner: LifecycleOwner) {
                    scope.launch { accounts.account.first()?.let { system.markShown(it) } }
                }
            },
        )
        scope.launch {
            // Switched on while Sigil is open.
            settings.values
                .map { it.liveNotifications }
                .distinctUntilChanged()
                .collect { startLiveIfWanted() }
        }
    }

    private suspend fun startLiveIfWanted() {
        val foreground =
            ProcessLifecycleOwner
                .get()
                .lifecycle.currentState
                .isAtLeast(Lifecycle.State.STARTED)
        if (foreground && settings.values.first().liveNotifications && accounts.account.first() != null) {
            runCatching { LiveNotificationService.start(this) }
        }
    }
}
