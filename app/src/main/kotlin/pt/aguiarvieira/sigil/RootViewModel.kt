package pt.aguiarvieira.sigil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.quartz.nip55AndroidSigner.client.NostrSignerExternal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.PrivateBookmarks
import pt.aguiarvieira.sigil.core.data.PrivateMutes
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.settings.Settings
import pt.aguiarvieira.sigil.core.data.settings.SettingsValues
import pt.aguiarvieira.sigil.core.data.write.Publisher
import javax.inject.Inject

sealed interface RootState {
    /** Still reading the stored account: the splash screen stays up. */
    data object Loading : RootState

    data object SignedOut : RootState

    data class SignedIn(
        val account: Account,
    ) : RootState
}

@HiltViewModel
class RootViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        private val signers: SignerProvider,
        publisher: Publisher,
        settings: Settings,
        private val privateMutes: PrivateMutes,
        private val privateBookmarks: PrivateBookmarks,
    ) : ViewModel() {
        /** Appearance and the rest; null until first read, so the theme doesn't flash. */
        val settings: StateFlow<SettingsValues?> =
            settings.values.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        val state: StateFlow<RootState> =
            accounts.account
                .map { account -> account?.let { RootState.SignedIn(it) } ?: RootState.SignedOut }
                .stateIn(viewModelScope, SharingStarted.Eagerly, RootState.Loading)

        init {
            // Whatever no relay took last time (offline, app killed mid-send) goes out again.
            viewModelScope.launch {
                accounts.account
                    .filterNotNull()
                    .distinctUntilChanged()
                    .collect { publisher.retryQueued() }
            }
        }

        /** Web pages a NIP-46 bunker wants the user to open to approve a request. */
        val bunkerAuthUrls: Flow<String> = signers.authUrls

        /**
         * Keeps [account]'s private mutes and bookmarks open while collected: from the activity, so
         * a signer app can ask.
         */
        suspend fun openPrivateMutes(account: Account) =
            coroutineScope {
                launch { privateBookmarks.watch(account) }
                privateMutes.watch(account)
            }

        /** The signer app bridge for [account]: the activity launches its approval intents. */
        fun signerLauncher(account: Account): NostrSignerExternal? = signers.launcherFor(account)
    }
