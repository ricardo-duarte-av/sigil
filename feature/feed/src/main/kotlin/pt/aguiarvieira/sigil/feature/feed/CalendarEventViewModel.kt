package pt.aguiarvieira.sigil.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.calendar.CalendarEvent
import pt.aguiarvieira.sigil.core.data.calendar.CalendarEvents
import pt.aguiarvieira.sigil.core.data.calendar.RsvpStatus
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage

data class CalendarEventState(
    val event: CalendarEvent? = null,
    val loading: Boolean = true,
    val rsvps: Map<PublicKey, RsvpStatus> = emptyMap(),
    /** The author, participants and people who answered, by hex key. */
    val profiles: Map<String, Profile> = emptyMap(),
    /** The signed-in account's own answer. */
    val mine: RsvpStatus? = null,
    val answering: Boolean = false,
)

/** A NIP-52 calendar event by its address, who's coming, and the account's answer. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = CalendarEventViewModel.Factory::class)
class CalendarEventViewModel
    @AssistedInject
    constructor(
        @Assisted kind: Int,
        @Assisted("author") author: String,
        @Assisted("d") d: String,
        private val calendar: CalendarEvents,
        private val accounts: AccountStore,
        private val refresh: NostrRefresh,
        repository: NostrRepository,
    ) : ViewModel() {
        private val base = MutableStateFlow(CalendarEventState())
        private val _messages = Channel<WriteMessage>(Channel.BUFFERED)
        val messages: Flow<WriteMessage> = _messages.receiveAsFlow()

        val state: StateFlow<CalendarEventState> =
            combine(base, accounts.account) { state, account -> state to account?.key }
                .flatMapLatest { (state, me) ->
                    val event = state.event
                    val keys =
                        if (event == null) {
                            emptyList()
                        } else {
                            (listOf(event.author) + event.participants + state.rsvps.keys).map { it.hex }.distinct()
                        }
                    (if (keys.isEmpty()) flowOf(emptyMap()) else repository.profiles(keys)).map { profiles ->
                        state.copy(profiles = profiles, mine = me?.let(state.rsvps::get))
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CalendarEventState())

        init {
            viewModelScope.launch {
                val key = PublicKey.parse(author)
                val event = key?.let { runCatching { calendar.event(kind, it, d) }.getOrNull() }
                base.value = CalendarEventState(event = event, loading = false)
                if (event != null) {
                    val rsvps = runCatching { calendar.rsvps(event) }.getOrDefault(emptyMap())
                    base.value = base.value.copy(rsvps = rsvps)
                    val keys = (listOf(event.author) + event.participants + rsvps.keys).map { it.hex }.distinct()
                    runCatching { refresh.syncMissingProfiles(keys) }
                }
            }
        }

        fun answer(status: RsvpStatus) {
            val event = base.value.event ?: return
            if (base.value.answering) return
            viewModelScope.launch {
                base.value = base.value.copy(answering = true)
                val message = NoteInteractionsViewModel.writeAndReport(done = null) { calendar.rsvp(event, status) }
                val me = accounts.account.first()?.key
                base.value =
                    base.value.copy(
                        answering = false,
                        rsvps =
                            if (message == null &&
                                me != null
                            ) {
                                base.value.rsvps + (me to status)
                            } else {
                                base.value.rsvps
                            },
                    )
                message?.let { _messages.send(it) }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                kind: Int,
                @Assisted("author") author: String,
                @Assisted("d") d: String,
            ): CalendarEventViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
