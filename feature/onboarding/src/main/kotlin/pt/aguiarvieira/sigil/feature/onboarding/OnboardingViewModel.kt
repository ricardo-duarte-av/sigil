package pt.aguiarvieira.sigil.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject

data class OnboardingState(
    val npubInput: String = "",
    val npubError: Boolean = false,
    val signerFailed: Boolean = false,
)

@HiltViewModel
class OnboardingViewModel
    @Inject
    constructor(
        private val accounts: AccountStore,
    ) : ViewModel() {
        private val _state = MutableStateFlow(OnboardingState())
        val state: StateFlow<OnboardingState> = _state.asStateFlow()

        fun onNpubChange(value: String) = _state.update { it.copy(npubInput = value, npubError = false) }

        fun signInReadOnly() {
            val key = PublicKey.parse(_state.value.npubInput)
            if (key == null) {
                _state.update { it.copy(npubError = true) }
                return
            }
            viewModelScope.launch { accounts.signIn(Account(key, Signer.ReadOnly)) }
        }

        fun onSignerResult(
            key: String?,
            packageName: String?,
        ) {
            val parsed = key?.let(PublicKey::parse)
            if (parsed == null || packageName.isNullOrBlank()) {
                _state.update { it.copy(signerFailed = true) }
                return
            }
            viewModelScope.launch { accounts.signIn(Account(parsed, Signer.External(packageName))) }
        }
    }
