package pt.aguiarvieira.sigil.feature.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.canSign
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

/** One row of the conversation list. */
data class Conversation(
    val room: String,
    val people: List<Person>,
    val preview: String,
    val createdAt: Long,
    val fromMe: Boolean,
    /** Messages in it the user hasn't looked at yet. */
    val unread: Int = 0,
)

data class ConversationsState(
    val conversations: List<Conversation> = emptyList(),
    val canSign: Boolean = true,
    /** The account never said where to deliver its DMs (kind 10050), so most clients can't reach it. */
    val inboxMissing: Boolean = false,
    /** Messages fetched but not opened yet: the signer app hasn't approved decrypting them. */
    val unopened: Int = 0,
    val syncing: Boolean = true,
    val settingUpInbox: Boolean = false,
)

/** Conversations, newest first, kept live while the screen is open. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ConversationsViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        private val dms: DirectMessages,
        private val repository: NostrRepository,
        private val refresh: NostrRefresh,
    ) : ViewModel() {
        private val account = accounts.account.stateIn(viewModelScope, SharingStarted.Eagerly, null)
        private val status = MutableStateFlow(Status())
        private val _messages = MutableSharedFlow<WriteMessage?>(extraBufferCapacity = 1)

        /** What setting up the inbox came to: null when it was published, else why not. */
        val messages: SharedFlow<WriteMessage?> = _messages.asSharedFlow()

        private data class Status(
            val syncing: Boolean = true,
            val settingUp: Boolean = false,
        )

        private val conversations =
            account.filterNotNull().distinctUntilChangedBy { it.key }.flatMapLatest { acc ->
                dms.rooms.flatMapLatest { rows ->
                    val keys = rows.flatMap { roomMembers(it.room) }.distinct()
                    repository.profiles(keys).map { profiles ->
                        rows.map { row ->
                            Conversation(
                                room = row.room,
                                people = roomMembers(row.room).mapNotNull { person(it, profiles) },
                                preview = row.content,
                                createdAt = row.createdAt,
                                fromMe = row.sender == acc.key.hex,
                                unread = row.unread,
                            )
                        }
                    }
                }
            }

        private val inbox = account.flatMapLatest { acc -> if (acc == null) flowOf(null) else dms.inbox(acc) }

        val state: StateFlow<ConversationsState> =
            combine(account, conversations, inbox, dms.unopened, status) { acc, list, inbox, unopened, status ->
                val canSign = acc?.canSign ?: false
                ConversationsState(
                    conversations = list,
                    canSign = canSign,
                    inboxMissing = canSign && !status.syncing && inbox == null,
                    unopened = unopened,
                    syncing = status.syncing,
                    settingUpInbox = status.settingUp,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ConversationsState())

        init {
            viewModelScope.launch {
                account.filterNotNull().distinctUntilChangedBy { it.key }.collectLatest { acc ->
                    try {
                        refresh.syncAccount(acc.key)
                        dms.sync(acc)
                    } finally {
                        status.update { it.copy(syncing = false) }
                    }
                }
            }
            viewModelScope.launch {
                dms.rooms
                    .map { rows -> rows.flatMap { roomMembers(it.room) }.toSet() }
                    .distinctUntilChanged()
                    .collectLatest { dms.refreshPeople(it) }
            }
        }

        /** Runs while the screen is visible: live delivery, and everything shown counts as seen. */
        suspend fun whileVisible() {
            val acc = account.filterNotNull().first()
            coroutineScope {
                launch { dms.live(acc).collect() }
                combine(dms.rooms, dms.unopened) { _, _ -> }.collect { dms.markSeen() }
            }
        }

        /** Publishes an inbox list: the account's read relays, or the starter relays if it has none. */
        fun setUpInbox() {
            val acc = account.value ?: return
            if (status.value.settingUp) return
            status.update { it.copy(settingUp = true) }
            viewModelScope.launch {
                try {
                    val read =
                        repository
                            .relayList(acc.key)
                            .first()
                            ?.filter { it.read }
                            ?.map { it.url }
                            .orEmpty()
                    // Indexers like purplepag.es only keep profiles and lists: they refuse gift wraps.
                    val directories = DefaultRelays.indexers - DefaultRelays.starters.toSet()
                    val relays = (read - directories.toSet()).ifEmpty { DefaultRelays.starters }.take(INBOX_RELAYS)
                    _messages.emit(NoteInteractionsViewModel.writeAndReport(null) { dms.publishInbox(acc, relays) })
                } finally {
                    status.update { it.copy(settingUp = false) }
                }
            }
        }

        /** Asks the signer again to open the messages waiting for it. */
        fun openWaiting() {
            val acc = account.value ?: return
            viewModelScope.launch { dms.open(acc) }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val INBOX_RELAYS = 3
        }
    }
