package pt.aguiarvieira.sigil.core.data.background

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.backgroundStore by preferencesDataStore(name = "background")

/** Why a background check posted nothing, when it didn't. */
enum class QuietReason { FirstRun, AppOnScreen, NotificationsOff, NothingNew }

/** The last background check: when it ran, what it found, and whether it could say so. */
data class BackgroundRun(
    val at: Long,
    val messages: Int,
    val activity: Int,
    val quiet: QuietReason?,
)

/** Remembers the last background check, so the app can show that the job is alive. */
@Singleton
class BackgroundStatus
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        val last: Flow<BackgroundRun?> =
            context.backgroundStore.data.map { prefs ->
                prefs[AT]?.let { at ->
                    BackgroundRun(
                        at = at,
                        messages = prefs[MESSAGES] ?: 0,
                        activity = prefs[ACTIVITY] ?: 0,
                        quiet = prefs[QUIET]?.let { name -> QuietReason.entries.firstOrNull { it.name == name } },
                    )
                }
            }

        suspend fun record(run: BackgroundRun) {
            context.backgroundStore.edit {
                it[AT] = run.at
                it[MESSAGES] = run.messages
                it[ACTIVITY] = run.activity
                if (run.quiet == null) it.remove(QUIET) else it[QUIET] = run.quiet.name
            }
        }

        private companion object {
            val AT = longPreferencesKey("at")
            val MESSAGES = intPreferencesKey("messages")
            val ACTIVITY = intPreferencesKey("activity")
            val QUIET = stringPreferencesKey("quiet")
        }
    }
