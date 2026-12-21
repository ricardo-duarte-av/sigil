package pt.aguiarvieira.sigil.feature.messages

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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.canSign
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.data.dm.Nip17
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayPool
import pt.aguiarvieira.sigil.core.relay.RelayState
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

data class InboxRow(
    val url: RelayUrl,
    val status: RelayState,
    /** A directory relay (profiles and lists only): it refuses gift wraps. */
    val refusesMessages: Boolean,
)

data class InboxState(
    val rows: List<InboxRow> = emptyList(),
    val loaded: Boolean = false,
    val edited: Boolean = false,
    val canWrite: Boolean = false,
    val saving: Boolean = false,
    val addError: Boolean = false,
    /** The account's own relays and the starters, not yet listed. */
    val suggestions: List<RelayUrl> = emptyList(),
)

/** What saving came to: the outcome if it was published, else why not. */
sealed interface InboxMessage {
    data class Saved(
        val outcome: PublishOutcome,
    ) : InboxMessage

    data class NotSaved(
        val message: WriteMessage,
    ) : InboxMessage
}

/**
 * Edits the account's NIP-17 inbox list (kind 10050): the relays others deliver private messages
 * to. A draft over what's stored, published on save; rows show live whether each relay answers.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class InboxViewModel
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val dms: DirectMessages,
        repository: NostrRepository,
        private val pool: RelayPool,
        private val sync: NostrSync,
    ) : ViewModel() {
        val input = TextFieldState()
        private val draft = MutableStateFlow<List<RelayUrl>?>(null)
        private val flags = MutableStateFlow(Flags())
        private val _messages = Channel<InboxMessage>(Channel.BUFFERED)
        val messages: Flow<InboxMessage> = _messages.receiveAsFlow()

        private data class Flags(
            val saving: Boolean = false,
            val addError: Boolean = false,
        )

        private val stored: Flow<List<RelayUrl>> =
            accounts.account.flatMapLatest { acc ->
                if (acc ==
                    null
                ) {
                    flowOf(emptyList())
                } else {
                    dms.inbox(acc).map { it.orEmpty() }
                }
            }

        private val relays = combine(stored, draft) { stored, draft -> draft ?: stored }

        private val ownRelays =
            accounts.account.flatMapLatest { acc ->
                if (acc ==
                    null
                ) {
                    flowOf(emptyList())
                } else {
                    repository.relayList(acc.key).map { list -> list.orEmpty().map { it.url } }
                }
            }

        private val rows =
            relays.flatMapLatest { list ->
                if (list.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(list.map { pool.state(it) }) { states ->
                        list.mapIndexed { i, url -> InboxRow(url, states[i], url in DIRECTORIES) }
                    }
                }
            }

        val state: StateFlow<InboxState> =
            combine(rows, relays, draft, combine(accounts.account, ownRelays) { a, o -> a to o }, flags) {
                rows,
                relays,
                draft,
                (account, own),
                flags,
                ->
                InboxState(
                    rows = rows,
                    loaded = true,
                    edited = draft != null,
                    canWrite = account?.canSign == true,
                    saving = flags.saving,
                    addError = flags.addError,
                    suggestions =
                        (own + DefaultRelays.starters).distinct().filterNot {
                            it in relays ||
                                it in DIRECTORIES
                        },
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), InboxState())

        init {
            // A small subscription on each listed relay while the screen is open, so rows show whether it answers.
            viewModelScope.launch {
                combine(accounts.account, relays) { acc, list -> acc?.key?.hex to list }
                    .distinctUntilChanged()
                    .collectLatest { (hex, list) ->
                        if (hex != null && list.isNotEmpty()) {
                            val own = Filter(authors = listOf(hex), kinds = listOf(Nip17.KIND_DM_RELAYS), limit = 1)
                            sync.live(list, listOf(own)).collect {}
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
            edit { list -> if (url in list) list else list + url }
        }

        fun onInputChanged() = flags.update { it.copy(addError = false) }

        fun remove(url: RelayUrl) = edit { list -> list - url }

        fun save() {
            if (flags.value.saving) return
            flags.update { it.copy(saving = true) }
            viewModelScope.launch {
                val account = accounts.account.first()
                val list = state.value.rows.map { it.url }
                var outcome: PublishOutcome? = null
                val message =
                    if (account == null) {
                        WriteMessage.ReadOnly
                    } else {
                        NoteInteractionsViewModel.writeAndReport(done = null) {
                            dms.publishInbox(account, list).also { outcome = it }
                        }
                    }
                val sent = outcome
                if (sent != null) {
                    draft.value = null
                    _messages.send(InboxMessage.Saved(sent))
                } else {
                    _messages.send(InboxMessage.NotSaved(message ?: WriteMessage.Failed))
                }
                flags.update { it.copy(saving = false) }
            }
        }

        private fun edit(change: (List<RelayUrl>) -> List<RelayUrl>) {
            viewModelScope.launch { draft.value = change(draft.value ?: stored.first()) }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L

            /** Indexers that aren't also general relays: they keep profiles and lists, nothing else. */
            val DIRECTORIES = (DefaultRelays.indexers - DefaultRelays.starters.toSet()).toSet()
        }
    }
