package pt.aguiarvieira.sigil.feature.messages

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.groups.GroupInfo
import pt.aguiarvieira.sigil.core.data.groups.GroupRef
import pt.aguiarvieira.sigil.core.data.groups.Groups
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

data class GroupsState(
    val groups: List<GroupRef> = emptyList(),
    val info: Map<GroupRef, GroupInfo> = emptyMap(),
    val loading: Boolean = true,
    val canSign: Boolean = false,
    /** The typed address isn't `host'id`. */
    val invalidAddress: Boolean = false,
    val joining: Boolean = false,
    /** What the last join reported, if it wasn't plain success. */
    val problem: WriteMessage? = null,
)

/** The account's NIP-29 groups, and joining one by its address. */
@HiltViewModel
class GroupsViewModel
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val groups: Groups,
    ) : ViewModel() {
        private val _state = MutableStateFlow(GroupsState())
        val state: StateFlow<GroupsState> = _state.asStateFlow()

        /** Where a group's `host'id` address is typed or pasted. */
        val address = TextFieldState()

        init {
            refresh()
        }

        fun refresh() {
            viewModelScope.launch {
                val account = accounts.account.first()
                val joined = account?.let { runCatching { groups.joined(it.key) }.getOrNull() }.orEmpty()
                _state.update {
                    it.copy(groups = joined, loading = false, canSign = account?.signer != Signer.ReadOnly)
                }
                val info = runCatching { groups.info(joined) }.getOrDefault(emptyMap())
                _state.update { it.copy(info = info) }
            }
        }

        fun join() {
            val ref = GroupRef.parse(address.text.toString())
            _state.update { it.copy(invalidAddress = ref == null, problem = null) }
            ref ?: return
            _state.update { it.copy(joining = true) }
            viewModelScope.launch {
                val problem = NoteInteractionsViewModel.writeAndReport(null) { groups.join(ref) }
                if (problem == null) address.clearText()
                _state.update { it.copy(joining = false, problem = problem) }
                refresh()
            }
        }

        fun leave(ref: GroupRef) {
            viewModelScope.launch {
                NoteInteractionsViewModel.writeAndReport(null) { groups.leave(ref) }
                refresh()
            }
        }
    }
