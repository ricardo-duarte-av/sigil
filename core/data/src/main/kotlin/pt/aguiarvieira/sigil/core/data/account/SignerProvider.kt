package pt.aguiarvieira.sigil.core.data.account

import android.content.Context
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip55AndroidSigner.client.NostrSignerExternal
import dagger.hilt.android.qualifiers.ApplicationContext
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
    ) {
        private var cached: Pair<Account, NostrSignerExternal>? = null

        fun signerFor(account: Account): NostrSigner? =
            when (account.signer) {
                Signer.ReadOnly -> null
                Signer.Local -> if (localKey.exists()) KeystoreSigner(account.key.hex, localKey) else null
                is Signer.External -> external(account)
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
