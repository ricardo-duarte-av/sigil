package pt.aguiarvieira.sigil

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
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
    Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var accounts: AccountStore

    @Inject lateinit var system: SystemNotifications

    private val scope = MainScope()

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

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
