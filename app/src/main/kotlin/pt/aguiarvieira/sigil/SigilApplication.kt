package pt.aguiarvieira.sigil

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.background.SyncWorker
import pt.aguiarvieira.sigil.background.SystemNotifications
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import javax.inject.Inject

@HiltAndroidApp
class SigilApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var accounts: AccountStore

    @Inject lateinit var system: SystemNotifications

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
        SyncWorker.schedule(this)
        // Leaving the screen: what was there to see counts as seen, so it isn't announced later.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    scope.launch { accounts.account.first()?.let { system.markShown(it) } }
                }
            },
        )
    }
}
