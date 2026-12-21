package pt.aguiarvieira.sigil.feature.relays

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.RelayEntry
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayPool
import pt.aguiarvieira.sigil.core.relay.RelayState
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

data class RelayRow(
    val entry: RelayEntry,
    val status: RelayState,
)

data class RelaysState(
    val rows: List<RelayRow> = emptyList(),
    /** True once the stored list (or its absence) is known. */
    val loaded: Boolean = false,
    val edited: Boolean = false,
    val canWrite: Boolean = false,
    val saving: Boolean = false,
    val addError: Boolean = false,
    val suggestions: List<RelayUrl> = emptyList(),
)

sealed interface RelaysMessage {
    data class Saved(
        val outcome: PublishOutcome,
    ) : RelaysMessage

    data class NotSaved(
        val message: WriteMessage,
    ) : RelaysMessage
}

/**
 * Edits the account's NIP-65 list locally (a draft over what's stored) and publishes it on save.
 * While the screen is open every listed relay holds a small subscription (the account's own relay
 * list), so each row shows live whether the relay answers.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RelaysViewModel
    @Inject
    constructor(
        private val accounts: AccountStore,
        repository: NostrRepository,
        private val pool: RelayPool,
        private val sync: NostrSync,
        private val actions: NostrActions,
    ) : ViewModel() {
        val input = TextFieldState()
        private val draft = MutableStateFlow<List<RelayEntry>?>(null)
        private val flags = MutableStateFlow(Flags())
        private val _messages = Channel<RelaysMessage>(Channel.BUFFERED)
        val messages: Flow<RelaysMessage> = _messages.receiveAsFlow()

        private data class Flags(
            val saving: Boolean = false,
            val addError: Boolean = false,
        )

        private val stored =
            accounts.account.flatMapLatest { account ->
                if (account == null) flowOf(null) else repository.relayList(account.key)
            }

        private val entries = combine(stored, draft) { stored, draft -> draft ?: stored }

        private val rows =
            entries.flatMapLatest { list ->
                val relays = list.orEmpty()
                if (relays.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(relays.map { pool.state(it.url) }) { states ->
                        relays.mapIndexed { i, entry -> RelayRow(entry, states[i]) }
                    }
                }
            }

        val state: StateFlow<RelaysState> =
            combine(rows, entries, draft, accounts.account, flags) { rows, entries, draft, account, flags ->
                val listed = entries.orEmpty().map { it.url }.toSet()
                RelaysState(
                    rows = rows,
                    loaded = true,
                    edited = draft != null,
                    canWrite = account?.signer is Signer.External,
                    saving = flags.saving,
                    addError = flags.addError,
                    suggestions = SUGGESTED.filterNot { it in listed },
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RelaysState())

        init {
            viewModelScope.launch {
                combine(accounts.account, entries) { account, list -> account to list.orEmpty().map { it.url } }
                    .distinctUntilChanged()
                    .collectLatest { (account, relays) ->
                        if (account != null && relays.isNotEmpty()) {
                            sync.live(relays, listOf(ownRelayList(account.key.hex))).collect {}
                        }
                    }
            }
        }

        fun add(url: RelayUrl? = RelayUrl.parse(input.text.toString())) {
            if (url == null) {
                flags.update { it.copy(addError = true) }
                return
            }
            input.clearText()
            flags.update { it.copy(addError = false) }
            edit { list -> if (list.any { it.url == url }) list else list + RelayEntry(url, read = true, write = true) }
        }

        fun onInputChanged() = flags.update { it.copy(addError = false) }

        fun remove(url: RelayUrl) = edit { list -> list.filterNot { it.url == url } }

        fun toggleRead(url: RelayUrl) = update(url) { it.copy(read = !it.read) }

        fun toggleWrite(url: RelayUrl) = update(url) { it.copy(write = !it.write) }

        private fun update(
            url: RelayUrl,
            change: (RelayEntry) -> RelayEntry,
        ) = edit { list -> list.map { if (it.url == url) change(it) else it } }

        fun save() {
            val list = state.value.rows.map { it.entry }
            if (flags.value.saving) return
            flags.update { it.copy(saving = true) }
            viewModelScope.launch {
                var outcome: PublishOutcome? = null
                val message =
                    NoteInteractionsViewModel.writeAndReport(done = null) {
                        actions.publishRelayList(list).also { outcome = it }
                    }
                val sent = outcome
                if (sent != null) {
                    draft.value = null
                    _messages.send(RelaysMessage.Saved(sent))
                } else {
                    _messages.send(RelaysMessage.NotSaved(message ?: WriteMessage.Failed))
                }
                flags.update { it.copy(saving = false) }
            }
        }

        private fun edit(change: (List<RelayEntry>) -> List<RelayEntry>) {
            viewModelScope.launch {
                val current = draft.value ?: stored.first().orEmpty()
                draft.value = change(current)
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val KIND_RELAY_LIST = 10002
            val SUGGESTED = (DefaultRelays.starters + DefaultRelays.indexers).distinct()

            fun ownRelayList(hex: String) = Filter(authors = listOf(hex), kinds = listOf(KIND_RELAY_LIST), limit = 1)
        }
    }
