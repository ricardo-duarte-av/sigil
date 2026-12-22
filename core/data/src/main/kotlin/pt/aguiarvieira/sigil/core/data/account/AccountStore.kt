package pt.aguiarvieira.sigil.core.data.account

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

private val Context.accountStore by preferencesDataStore(name = "account")
private val Context.savedAccountStore by preferencesDataStore(name = "saved_accounts")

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

        /** The other accounts on this device, to switch to (public information only, like [account]). */
        val saved: Flow<List<Account>> =
            context.savedAccountStore.data
                .map { prefs ->
                    prefs
                        .asMap()
                        .values
                        .filterIsInstance<String>()
                        .mapNotNull(::decode)
                        .sortedBy { it.key.hex }
                }.distinctUntilChanged()

        suspend fun save(account: Account) {
            context.savedAccountStore.edit { it[stringPreferencesKey(account.key.hex)] = encode(account) }
        }

        suspend fun unsave(key: PublicKey) {
            context.savedAccountStore.edit { it.remove(stringPreferencesKey(key.hex)) }
        }

        suspend fun signIn(account: Account) {
            unsave(account.key)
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

        /** One saved account, as a line of JSON. */
        private fun encode(account: Account): String {
            val fields =
                when (val signer = account.signer) {
                    Signer.ReadOnly -> {
                        mapOf(SIGNER.name to READ_ONLY)
                    }

                    Signer.Local -> {
                        mapOf(SIGNER.name to LOCAL)
                    }

                    is Signer.External -> {
                        mapOf(SIGNER.name to EXTERNAL, SIGNER_PACKAGE.name to signer.packageName)
                    }

                    is Signer.Bunker -> {
                        mapOf(
                            SIGNER.name to BUNKER,
                            BUNKER_REMOTE.name to signer.remote,
                            BUNKER_RELAYS.name to signer.relays.joinToString("\n"),
                        )
                    }
                }
            return JsonObject(
                (fields + (PUBKEY.name to account.key.hex)).mapValues { JsonPrimitive(it.value) }
            ).toString()
        }

        private fun decode(line: String): Account? {
            val json = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return null
            val prefs = mutablePreferencesOf()
            listOf(PUBKEY, SIGNER, SIGNER_PACKAGE, BUNKER_REMOTE, BUNKER_RELAYS).forEach { key ->
                (json[key.name] as? JsonPrimitive)?.content?.let { prefs[key] = it }
            }
            return read(prefs)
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
