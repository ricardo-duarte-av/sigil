package pt.aguiarvieira.sigil.feature.messages

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.groups.GroupInfo
import pt.aguiarvieira.sigil.core.data.groups.GroupMessage
import pt.aguiarvieira.sigil.core.data.groups.GroupRef
import pt.aguiarvieira.sigil.core.data.groups.Groups
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage

data class GroupChatState(
    val info: GroupInfo? = null,
    /** Newest first, for a reversed list. */
    val messages: List<GroupMessage> = emptyList(),
    val profiles: Map<String, Profile> = emptyMap(),
    val me: String? = null,
    val canSign: Boolean = false,
    val loading: Boolean = true,
    val sending: Boolean = false,
    val problem: WriteMessage? = null,
)

/** One NIP-29 group's chat: its history from the relay, then new messages live while open. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = GroupChatViewModel.Factory::class)
class GroupChatViewModel
    @AssistedInject
    constructor(
        @Assisted("relay") relay: String,
        @Assisted("id") id: String,
        accounts: AccountStore,
        repository: NostrRepository,
        private val refresh: NostrRefresh,
        private val groups: Groups,
    ) : ViewModel() {
        private val ref = RelayUrl.parse(relay)?.let { GroupRef(it, id) }
        private val local = MutableStateFlow(GroupChatState())
        private val messages = MutableStateFlow<Map<String, GroupMessage>>(emptyMap())

        val input = TextFieldState()

        val state: StateFlow<GroupChatState> =
            combine(local, messages, accounts.account) { state, messages, account ->
                state.copy(
                    messages = messages.values.sortedByDescending { it.createdAt },
                    me = account?.key?.hex,
                    canSign = account != null && account.signer != Signer.ReadOnly,
                )
            }.flatMapLatest { state ->
                repository.profiles(state.messages.map { it.author.hex }.distinct()).map { state.copy(profiles = it) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), GroupChatState())

        init {
            ref?.let { group ->
                viewModelScope.launch {
                    val info = runCatching { groups.info(listOf(group))[group] }.getOrNull()
                    local.update { it.copy(info = info) }
                }
                viewModelScope.launch {
                    val history = runCatching { groups.messages(group) }.getOrDefault(emptyList())
                    messages.update { current -> current + history.associateBy { it.id } }
                    local.update { it.copy(loading = false) }
                    runCatching { refresh.syncMissingProfiles(history.map { it.author.hex }) }
                }
                viewModelScope.launch {
                    groups.live(group, since = System.currentTimeMillis() / MILLIS).collect { message ->
                        messages.update { it + (message.id to message) }
                    }
                }
            }
        }

        fun send() {
            val group = ref ?: return
            val content = input.text.toString().trim()
            if (content.isEmpty() || local.value.sending) return
            local.update { it.copy(sending = true, problem = null) }
            viewModelScope.launch {
                val problem = NoteInteractionsViewModel.writeAndReport(null) { groups.send(group, content) }
                if (problem == null || problem == WriteMessage.Queued) input.clearText()
                local.update { it.copy(sending = false, problem = problem) }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("relay") relay: String,
                @Assisted("id") id: String,
            ): GroupChatViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val MILLIS = 1000L
        }
    }
