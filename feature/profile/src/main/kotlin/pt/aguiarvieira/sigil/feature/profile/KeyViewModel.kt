package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.LocalAccounts
import javax.inject.Inject

data class KeyState(
    val backup: String? = null,
    val nsec: String? = null,
    val passwordProblem: PasswordProblem? = null,
    val working: Boolean = false,
)

enum class PasswordProblem { TooShort, Mismatch }

/** The built-in key's backup and removal (see docs/DESIGN.md §3.5). */
@HiltViewModel
class KeyViewModel
    @Inject
    constructor(
        private val localAccounts: LocalAccounts,
    ) : ViewModel() {
        private val _state = MutableStateFlow(KeyState())
        val state: StateFlow<KeyState> = _state.asStateFlow()

        val password = TextFieldState()
        val confirm = TextFieldState()

        init {
            viewModelScope.launch {
                merge(snapshotFlow { password.text.toString() }, snapshotFlow { confirm.text.toString() })
                    .collect { _state.update { it.copy(passwordProblem = null) } }
            }
        }

        /** NIP-49 backup; scrypt takes a moment, hence [KeyState.working]. */
        fun createBackup() {
            val chosen = password.text.toString()
            val problem =
                when {
                    !Nip49.isLongEnough(chosen) -> PasswordProblem.TooShort
                    chosen != confirm.text.toString() -> PasswordProblem.Mismatch
                    else -> null
                }
            if (problem != null || _state.value.working) {
                _state.update { it.copy(passwordProblem = problem) }
                return
            }
            _state.update { it.copy(working = true) }
            viewModelScope.launch {
                val backup = localAccounts.exportEncrypted(chosen)
                _state.update { it.copy(backup = backup, working = false) }
            }
        }

        fun revealNsec() {
            viewModelScope.launch { _state.update { it.copy(nsec = localAccounts.revealNsec()) } }
        }

        fun hideNsec() = _state.update { it.copy(nsec = null) }

        fun forget() {
            viewModelScope.launch { localAccounts.forget() }
        }

        companion object {
            const val MIN_PASSWORD = Nip49.MIN_PASSWORD_LENGTH
        }
    }
