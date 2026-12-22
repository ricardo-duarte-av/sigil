package pt.aguiarvieira.sigil.core.data.write

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private val Context.draftStore by preferencesDataStore(name = "drafts")

/**
 * Unsent notes, kept on the device: one per account for a new note, and one per note being replied
 * to. Saved as they're typed, gone once posted or emptied, and wiped on sign-out.
 */
@Singleton
class Drafts
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        suspend fun get(
            account: String,
            replyTo: String?,
        ): String? =
            context.draftStore.data
                .first()[key(account, replyTo)]
                ?.takeIf { it.isNotBlank() }

        /** Keeps [text] as the draft; blank text removes it. */
        suspend fun save(
            account: String,
            replyTo: String?,
            text: String,
        ) {
            context.draftStore.edit { prefs ->
                if (text.isBlank()) prefs.remove(key(account, replyTo)) else prefs[key(account, replyTo)] = text
            }
        }

        suspend fun clear() {
            context.draftStore.edit { it.clear() }
        }

        private fun key(
            account: String,
            replyTo: String?,
        ) = stringPreferencesKey("$account/${replyTo ?: "new"}")
    }
