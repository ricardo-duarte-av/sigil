package pt.aguiarvieira.sigil.feature.onboarding

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.RelayEntry
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.ImportError
import pt.aguiarvieira.sigil.core.data.account.ImportException
import pt.aguiarvieira.sigil.core.data.account.LocalAccounts
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject

/** Which of the secondary ways in is open below the signer-app button. */
enum class OnboardingMode { None, Create, Import, Bunker, ReadOnly }

data class OnboardingState(
    val mode: OnboardingMode = OnboardingMode.None,
    val npubError: Boolean = false,
    val signerFailed: Boolean = false,
    val importError: ImportError? = null,
    val busy: Boolean = false,
    /** Changing how this signed-in account signs (same key, data kept), rather than signing in. */
    val changing: Account? = null,
    /** The change went through. */
    val changed: Boolean = false,
)

@HiltViewModel
class OnboardingViewModel
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val localAccounts: LocalAccounts,
        private val actions: NostrActions,
    ) : ViewModel() {
        private val _state = MutableStateFlow(OnboardingState())
        val state: StateFlow<OnboardingState> = _state.asStateFlow()

        /** The read-only npub field. */
        val npub = TextFieldState()

        /** A new account's name. */
        val name = TextFieldState()

        /** An nsec, hex key or ncryptsec to import, and the ncryptsec's password. */
        val secret = TextFieldState()
        val password = TextFieldState()

        /** A bunker:// address. */
        val bunker = TextFieldState()

        val secretIsEncrypted: Boolean get() = secret.text.trim().startsWith("ncryptsec1")

        init {
            viewModelScope.launch {
                merge(
                    snapshotFlow { npub.text.toString() },
                    snapshotFlow { secret.text.toString() },
                    snapshotFlow { password.text.toString() },
                    snapshotFlow { bunker.text.toString() },
                ).collect { _state.update { it.copy(npubError = false, importError = null) } }
            }
        }

        /** Switches to changing how the signed-in account signs: every way in must give its key. */
        fun beginChange() {
            viewModelScope.launch {
                val current = accounts.account.first() ?: return@launch
                _state.update { it.copy(changing = current) }
            }
        }

        private val expected: PublicKey? get() = _state.value.changing?.key

        /** Opens [mode]'s form, or closes it when it is already open. */
        fun open(mode: OnboardingMode) =
            _state.update { it.copy(mode = if (it.mode == mode) OnboardingMode.None else mode) }

        fun signInReadOnly() {
            val key = PublicKey.parse(npub.text.toString())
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
            if (expected != null && parsed != expected) {
                _state.update { it.copy(signerFailed = false, importError = ImportError.OtherAccount) }
                return
            }
            viewModelScope.launch {
                localAccounts.signIn(Account(parsed, Signer.External(packageName)))
                _state.update { it.copy(changed = it.changing != null) }
            }
        }

        /**
         * A new built-in key, then (best effort, queued if offline) a profile with the chosen name and
         * a starter relay list, so others can find the account.
         */
        fun createAccount() {
            val chosen = name.text.toString().trim()
            if (chosen.isEmpty() || _state.value.busy) return
            _state.update { it.copy(busy = true) }
            viewModelScope.launch {
                localAccounts.create()
                runCatching {
                    actions.publishNewProfile(chosen)
                    actions.publishRelayList(DefaultRelays.starters.map { RelayEntry(it, read = true, write = true) })
                }
            }
        }

        /** NIP-46 login; the bunker may open an approval page first. */
        fun connectBunker() {
            if (_state.value.busy) return
            _state.update { it.copy(busy = true) }
            viewModelScope.launch {
                val result = localAccounts.connectBunker(bunker.text.toString(), expected)
                finish(result)
            }
        }

        fun importKey() {
            if (_state.value.busy) return
            _state.update { it.copy(busy = true) }
            viewModelScope.launch {
                val result = localAccounts.import(secret.text.toString(), password.text.toString(), expected)
                finish(result)
            }
        }

        private fun finish(result: Result<PublicKey>) {
            val error = (result.exceptionOrNull() as? ImportException)?.error
            _state.update {
                it.copy(busy = false, importError = error, changed = it.changing != null && result.isSuccess)
            }
        }
    }
