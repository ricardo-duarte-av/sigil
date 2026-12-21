package pt.aguiarvieira.sigil

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import pt.aguiarvieira.sigil.background.SyncWorker
import pt.aguiarvieira.sigil.background.SystemNotifications
import javax.inject.Inject

@HiltAndroidApp
class SigilApplication :
    Application(),
    Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        SystemNotifications.createChannels(this)
        SyncWorker.schedule(this)
    }
}
