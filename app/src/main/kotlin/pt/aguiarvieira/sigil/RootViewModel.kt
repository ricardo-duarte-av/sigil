package pt.aguiarvieira.sigil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject

sealed interface RootState {
    /** Still reading the stored account: the splash screen stays up. */
    data object Loading : RootState

    data object SignedOut : RootState

    data class SignedIn(
        val key: PublicKey,
    ) : RootState
}

@HiltViewModel
class RootViewModel
    @Inject
    constructor(
        accounts: AccountStore,
    ) : ViewModel() {
        val state: StateFlow<RootState> =
            accounts.account
                .map { account -> account?.let { RootState.SignedIn(it.key) } ?: RootState.SignedOut }
                .stateIn(viewModelScope, SharingStarted.Eagerly, RootState.Loading)
    }
