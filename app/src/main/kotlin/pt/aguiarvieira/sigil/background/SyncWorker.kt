package pt.aguiarvieira.sigil.background

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.background.BackgroundRun
import pt.aguiarvieira.sigil.core.data.background.BackgroundStatus
import pt.aguiarvieira.sigil.core.data.background.QuietReason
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
            val now = System.currentTimeMillis() / MILLIS
            val account = accounts.account.first()
            if (account == null) {
                status.record(BackgroundRun(now, 0, 0, QuietReason.NoAccount))
                return Result.success()
            }
            val errors = mutableListOf<String>()
            attempt("messages", errors) { dms.sync(account, open = account.signer !is Signer.External) }
            attempt("notifications", errors) { notifications.sync(account.key) }
            var run = BackgroundRun(now, 0, 0, null)
            attempt("posting", errors) { run = system.post(account) }
            status.record(run.copy(errors = errors.joinToString("; ").ifEmpty { null }))
            return Result.success()
        }

        /** One step failing (a relay down, a bunker away) mustn't stop the others; it's recorded. */
        @Suppress("TooGenericExceptionCaught")
        private suspend fun attempt(
            name: String,
            errors: MutableList<String>,
            step: suspend () -> Unit,
        ) {
            try {
                step()
            } catch (e: CancellationException) {
                if (isStopped) throw e
                errors += "$name: ${e::class.simpleName}"
            } catch (e: Exception) {
                errors += "$name: ${e::class.simpleName}: ${e.message?.take(ERROR_LENGTH)}"
            }
        }

        companion object {
            private const val INTERVAL_MINUTES = 15L
            private const val TEST_DELAY_SECONDS = 60L
            private const val MILLIS = 1000
            private const val ERROR_LENGTH = 120

            fun schedule(context: Context) {
                val request =
                    PeriodicWorkRequestBuilder<SyncWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .build()
                WorkManager
                    .getInstance(
                        context
                    ).enqueueUniquePeriodicWork(
                        BackgroundStatus.PERIODIC_WORK,
                        ExistingPeriodicWorkPolicy.KEEP,
                        request
                    )
            }

            /** A one-off check in a minute, to test the whole path with Sigil off screen. */
            fun testSoon(context: Context) {
                val request =
                    OneTimeWorkRequestBuilder<SyncWorker>()
                        .setInitialDelay(TEST_DELAY_SECONDS, TimeUnit.SECONDS)
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .build()
                WorkManager
                    .getInstance(context)
                    .enqueueUniqueWork(BackgroundStatus.TEST_WORK, ExistingWorkPolicy.REPLACE, request)
            }
        }
    }
