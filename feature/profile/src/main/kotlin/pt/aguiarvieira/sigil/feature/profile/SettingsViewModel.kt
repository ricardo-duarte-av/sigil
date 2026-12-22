package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.settings.Settings
import pt.aguiarvieira.sigil.core.data.settings.SettingsValues
import pt.aguiarvieira.sigil.core.data.zap.Wallet
import pt.aguiarvieira.sigil.core.data.zap.WalletInfo
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject

data class SettingsState(
    val values: SettingsValues = SettingsValues(),
    val wallet: WalletInfo? = null,
    /** The pasted wallet URI wasn't one. */
    val walletError: Boolean = false,
    val account: Account? = null,
    /** How asking the signer app for every permission went; null before asking. */
    val permissions: PermissionsAnswer? = null,
)

/** The signer app's answer to "allow everything Sigil does": sent, or it gave another account. */
enum class PermissionsAnswer { Sent, OtherAccount }

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val settings: Settings,
        private val wallet: Wallet,
        accounts: AccountStore,
    ) : ViewModel() {
        /** Where a `nostr+walletconnect://` URI is pasted. */
        val walletUri = TextFieldState()

        /** The default zap amount, saved as it's typed (when it's a positive number). */
        val zapAmount = TextFieldState()

        private val walletError = MutableStateFlow(false)

        private val permissions = MutableStateFlow<PermissionsAnswer?>(null)

        val state: StateFlow<SettingsState> =
            combine(settings.values, wallet.info, walletError, accounts.account, permissions) {
                values,
                info,
                error,
                account,
                permissions,
                ->
                SettingsState(values, info, error, account, permissions)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsState())

        /** The signer app answered the permissions request with [key] (null: it was dismissed). */
        fun onPermissionsAnswer(key: String?) {
            val answered = key?.let(PublicKey::parse) ?: return
            permissions.value =
                if (answered == state.value.account?.key) PermissionsAnswer.Sent else PermissionsAnswer.OtherAccount
        }

        init {
            viewModelScope.launch {
                zapAmount.setTextAndPlaceCursorAtEnd(
                    settings.values
                        .first()
                        .defaultZapSats
                        .toString()
                )
                snapshotFlow { zapAmount.text.toString().toLongOrNull() }
                    .filterNotNull()
                    .filter { it > 0 }
                    .collect { sats -> settings.update { it.copy(defaultZapSats = sats) } }
            }
        }

        fun update(change: (SettingsValues) -> SettingsValues) {
            viewModelScope.launch { settings.update(change) }
        }

        /** Connects [uri], or what was pasted when null. */
        fun connectWallet(uri: String? = null) {
            val text = (uri ?: walletUri.text.toString()).trim()
            if (text.isEmpty()) return
            viewModelScope.launch {
                // Anything that isn't a well-formed connection (bad URI, bad secret) is the same to the user.
                val failed = runCatching { wallet.connect(text) }.isFailure
                if (!failed) walletUri.clearText()
                walletError.value = failed
            }
        }

        fun disconnectWallet() {
            viewModelScope.launch { wallet.disconnect() }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
