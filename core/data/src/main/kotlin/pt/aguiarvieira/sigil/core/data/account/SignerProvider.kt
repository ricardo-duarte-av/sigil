package pt.aguiarvieira.sigil.core.data.account

import android.content.Context
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip55AndroidSigner.client.NostrSignerExternal
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayPool
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The signer for an account: a NIP-55 signer app for [Signer.External], the Keystore-encrypted
 * built-in key for [Signer.Local], none for read-only.
 *
 * Quartz's [NostrSignerExternal] first asks the signer app in the background (its content
 * provider, for permissions granted with "remember"), then falls back to an intent the user
 * approves. That intent needs an activity: the app registers one through [launcherFor].
 */
@Singleton
class SignerProvider
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val localKey: LocalKeyStore,
        // Lazy: the pool's NIP-42 authenticator needs this provider, so this can't need the pool up front.
        private val pool: Lazy<RelayPool>,
    ) {
        private val _authUrls = MutableSharedFlow<String>(extraBufferCapacity = 1)

        /** Pages a bunker wants the user to open to approve a request (NIP-46 `auth_url`). */
        val authUrls: SharedFlow<String> = _authUrls.asSharedFlow()

        private var bunker: Pair<Account, BunkerSigner>? = null

        private var cached: Pair<Account, NostrSignerExternal>? = null

        fun signerFor(account: Account): NostrSigner? =
            when (account.signer) {
                Signer.ReadOnly -> null
                Signer.Local -> if (localKey.exists()) KeystoreSigner(account.key.hex, localKey) else null
                is Signer.External -> external(account)
                is Signer.Bunker -> bunkerFor(account, account.signer)
            }

        @Synchronized
        private fun bunkerFor(
            account: Account,
            signer: Signer.Bunker,
        ): BunkerSigner? {
            bunker?.let { (forAccount, cached) -> if (forAccount == account) return cached }
            if (!localKey.exists(KeySlot.BunkerClient)) return null
            return bunkerSigner(account.key.hex, signer.remote, signer.relays.mapNotNull(RelayUrl::parse))
                .also { bunker = account to it }
        }

        /** A bunker client for [userKey] (the remote key itself while logging in, before it's known). */
        fun bunkerSigner(
            userKey: String,
            remote: String,
            relays: List<RelayUrl>,
        ): BunkerSigner = BunkerSigner(userKey, remote, relays, localKey, pool.get()) { _authUrls.tryEmit(it) }

        /**
         * A signer that never shows UI, for background work. A signer app here only answers what
         * the user told it to remember (its content provider); anything else fails with
         * [com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions.RunningOnBackgroundWithoutAutomaticPermissionException]
         * instead of launching the app from the background. It's a fresh instance because the
         * shared one may have the activity's launcher registered.
         */
        fun silentSignerFor(account: Account): NostrSigner? =
            when (val signer = account.signer) {
                is Signer.External -> NostrSignerExternal(account.key.hex, signer.packageName, context.contentResolver)
                else -> signerFor(account)
            }

        /** The activity bridge for [account]'s signer app, or null when it has none. */
        fun launcherFor(account: Account): NostrSignerExternal? = external(account)

        @Synchronized
        private fun external(account: Account): NostrSignerExternal? {
            val signer = account.signer as? Signer.External ?: return null
            cached?.let { (forAccount, external) -> if (forAccount == account) return external }
            return NostrSignerExternal(account.key.hex, signer.packageName, context.contentResolver)
                .also { cached = account to it }
        }
    }
