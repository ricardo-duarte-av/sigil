package pt.aguiarvieira.sigil.core.data.settings

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore by preferencesDataStore(name = "settings")

enum class ThemeMode { System, Light, Dark }

/** When images and videos load by themselves; otherwise they wait for a tap. */
enum class MediaLoading { Always, WifiOnly, Never }

/**
 * The user's choices. Every default is what the app did before there were settings, except that new
 * mutes are private: nobody else needs to see them.
 */
data class SettingsValues(
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val amoled: Boolean = false,
    val reducedMotion: Boolean = false,
    val mediaLoading: MediaLoading = MediaLoading.Always,
    /** GIFs and animated images play by themselves. */
    val animateImages: Boolean = true,
    val defaultZapSats: Long = DEFAULT_ZAP_SATS,
    /** The periodic background check (WorkManager). */
    val backgroundChecks: Boolean = true,
    /** A foreground service that keeps the inbox relays open, for messages and replies as they come. */
    val liveNotifications: Boolean = false,
    val notifyMessages: Boolean = true,
    val notifyReplies: Boolean = true,
    /** Likes, reposts and zaps. */
    val notifyActivity: Boolean = true,
    /** New mutes go in the mute list's encrypted part, seen only by the account's own clients. */
    val privateMutes: Boolean = true,
    /** New bookmarks go in the bookmark list's encrypted part, likewise. */
    val privateBookmarks: Boolean = true,
) {
    companion object {
        const val DEFAULT_ZAP_SATS = 21L
    }
}

/** App settings, in preferences: nothing here is secret. */
@Singleton
class Settings
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        val values: Flow<SettingsValues> =
            context.settingsStore.data
                .map(::read)
                .distinctUntilChanged()

        suspend fun update(change: (SettingsValues) -> SettingsValues) {
            context.settingsStore.edit { prefs -> write(prefs, change(read(prefs))) }
        }

        private fun read(prefs: Preferences): SettingsValues {
            val defaults = SettingsValues()

            fun flag(
                key: Preferences.Key<Boolean>,
                default: Boolean,
            ) = prefs[key] ?: default
            return SettingsValues(
                theme = ThemeMode.entries.firstOrNull { it.name == prefs[THEME] } ?: defaults.theme,
                dynamicColor = flag(DYNAMIC, defaults.dynamicColor),
                amoled = flag(AMOLED, defaults.amoled),
                reducedMotion = flag(REDUCED_MOTION, defaults.reducedMotion),
                mediaLoading = MediaLoading.entries.firstOrNull { it.name == prefs[MEDIA] } ?: defaults.mediaLoading,
                animateImages = flag(ANIMATE, defaults.animateImages),
                defaultZapSats = prefs[ZAP_SATS]?.takeIf { it > 0 } ?: defaults.defaultZapSats,
                backgroundChecks = flag(BACKGROUND, defaults.backgroundChecks),
                liveNotifications = flag(LIVE, defaults.liveNotifications),
                notifyMessages = flag(NOTIFY_MESSAGES, defaults.notifyMessages),
                notifyReplies = flag(NOTIFY_REPLIES, defaults.notifyReplies),
                notifyActivity = flag(NOTIFY_ACTIVITY, defaults.notifyActivity),
                privateMutes = flag(PRIVATE_MUTES, defaults.privateMutes),
                privateBookmarks = flag(PRIVATE_BOOKMARKS, defaults.privateBookmarks),
            )
        }

        private fun write(
            prefs: MutablePreferences,
            values: SettingsValues,
        ) {
            prefs[THEME] = values.theme.name
            prefs[DYNAMIC] = values.dynamicColor
            prefs[AMOLED] = values.amoled
            prefs[REDUCED_MOTION] = values.reducedMotion
            prefs[MEDIA] = values.mediaLoading.name
            prefs[ANIMATE] = values.animateImages
            prefs[ZAP_SATS] = values.defaultZapSats
            prefs[BACKGROUND] = values.backgroundChecks
            prefs[LIVE] = values.liveNotifications
            prefs[NOTIFY_MESSAGES] = values.notifyMessages
            prefs[NOTIFY_REPLIES] = values.notifyReplies
            prefs[NOTIFY_ACTIVITY] = values.notifyActivity
            prefs[PRIVATE_MUTES] = values.privateMutes
            prefs[PRIVATE_BOOKMARKS] = values.privateBookmarks
        }

        private companion object {
            val THEME = stringPreferencesKey("theme")
            val DYNAMIC = booleanPreferencesKey("dynamic_color")
            val AMOLED = booleanPreferencesKey("amoled")
            val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
            val MEDIA = stringPreferencesKey("media_loading")
            val ANIMATE = booleanPreferencesKey("animate_images")
            val ZAP_SATS = longPreferencesKey("default_zap_sats")
            val BACKGROUND = booleanPreferencesKey("background_checks")
            val LIVE = booleanPreferencesKey("live_notifications")
            val NOTIFY_MESSAGES = booleanPreferencesKey("notify_messages")
            val NOTIFY_REPLIES = booleanPreferencesKey("notify_replies")
            val NOTIFY_ACTIVITY = booleanPreferencesKey("notify_activity")
            val PRIVATE_MUTES = booleanPreferencesKey("private_mutes")
            val PRIVATE_BOOKMARKS = booleanPreferencesKey("private_bookmarks")
        }
    }
