package pt.aguiarvieira.sigil.background

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.background.BackgroundStatus
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.data.notifications.Notifications
import java.util.concurrent.TimeUnit

/**
 * Every ~15 minutes on a network: fetches private messages and notifications, then posts what's
 * new. Messages for a signer app are only fetched (it needs Sigil on screen to ask the user to
 * decrypt); a built-in key or a bunker opens them here.
 */
@HiltWorker
class SyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val accounts: AccountStore,
        private val dms: DirectMessages,
        private val notifications: Notifications,
        private val system: SystemNotifications,
        private val status: BackgroundStatus,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val account = accounts.account.first() ?: return Result.success()
            attempt { dms.sync(account, open = account.signer !is Signer.External) }
            attempt { notifications.sync(account.key) }
            attempt { status.record(system.post(account)) }
            return Result.success()
        }

        /** One step failing (a relay down, a bunker away) mustn't stop the others. */
        @Suppress("TooGenericExceptionCaught")
        private suspend fun attempt(step: suspend () -> Unit) {
            try {
                step()
            } catch (e: CancellationException) {
                if (isStopped) throw e
            } catch (_: Exception) {
                // Next run tries again.
            }
        }

        companion object {
            private const val NAME = "sync"
            private const val INTERVAL_MINUTES = 15L

            fun schedule(context: Context) {
                val request =
                    PeriodicWorkRequestBuilder<SyncWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .build()
                WorkManager
                    .getInstance(
                        context
                    ).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
    }
