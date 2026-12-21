package pt.aguiarvieira.sigil.core.data.account

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

private val Context.accountStore by preferencesDataStore(name = "account")

/**
 * The signed-in account. Holds only public information (the pubkey and which signer app to
 * ask): private keys never reach this store. A built-in key lives in [LocalKeyStore].
 */
@Singleton
class AccountStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        val account: Flow<Account?> =
            context.accountStore.data
                .map(::read)
                .distinctUntilChanged()

        suspend fun signIn(account: Account) {
            context.accountStore.edit { prefs ->
                prefs[PUBKEY] = account.key.hex
                when (val signer = account.signer) {
                    Signer.ReadOnly -> {
                        prefs[SIGNER] = READ_ONLY
                        prefs.remove(SIGNER_PACKAGE)
                    }

                    is Signer.External -> {
                        prefs[SIGNER] = EXTERNAL
                        prefs[SIGNER_PACKAGE] = signer.packageName
                    }

                    Signer.Local -> {
                        prefs[SIGNER] = LOCAL
                        prefs.remove(SIGNER_PACKAGE)
                    }

                    is Signer.Bunker -> {
                        prefs[SIGNER] = BUNKER
                        prefs[BUNKER_REMOTE] = signer.remote
                        prefs[BUNKER_RELAYS] = signer.relays.joinToString("\n")
                    }
                }
            }
        }

        suspend fun signOut() {
            context.accountStore.edit { it.clear() }
        }

        private fun read(prefs: Preferences): Account? {
            val key = prefs[PUBKEY]?.let(PublicKey::parse) ?: return null
            val signer =
                when (prefs[SIGNER]) {
                    EXTERNAL -> prefs[SIGNER_PACKAGE]?.let(Signer::External) ?: Signer.ReadOnly
                    LOCAL -> Signer.Local
                    BUNKER -> bunker(prefs) ?: Signer.ReadOnly
                    else -> Signer.ReadOnly
                }
            return Account(key, signer)
        }

        private fun bunker(prefs: Preferences): Signer.Bunker? {
            val remote = prefs[BUNKER_REMOTE] ?: return null
            val relays = prefs[BUNKER_RELAYS]?.lines()?.filter { it.isNotBlank() }.orEmpty()
            return Signer.Bunker(remote, relays).takeIf { relays.isNotEmpty() }
        }

        private companion object {
            val PUBKEY = stringPreferencesKey("pubkey")
            val SIGNER = stringPreferencesKey("signer")
            val SIGNER_PACKAGE = stringPreferencesKey("signer_package")
            const val READ_ONLY = "read_only"
            const val EXTERNAL = "external"
            const val LOCAL = "local"
            const val BUNKER = "bunker"
            val BUNKER_REMOTE = stringPreferencesKey("bunker_remote")
            val BUNKER_RELAYS = stringPreferencesKey("bunker_relays")
        }
    }
