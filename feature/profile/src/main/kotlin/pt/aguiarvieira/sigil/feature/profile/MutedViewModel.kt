package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.MuteTarget
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.canSign
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

/** A muted person, with whatever profile has been seen. */
data class MutedPerson(
    val key: PublicKey,
    val profile: Profile?,
)

data class MutedState(
    val people: List<MutedPerson> = emptyList(),
    /** Words, and hashtags as `#tag`. */
    val words: List<String> = emptyList(),
    val threads: List<String> = emptyList(),
    /** Entries from the list's private, encrypted part, as `tag:value` (word, t, p, e). */
    val private: Set<String> = emptySet(),
    val canSign: Boolean = true,
    val busy: Boolean = false,
)

/** The account's mute list: what's in it, and taking things out or adding words. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MutedViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        repository: NostrRepository,
        refresh: NostrRefresh,
        private val actions: NostrActions,
    ) : ViewModel() {
        val input = TextFieldState()
        private val busy = MutableStateFlow(false)
        private val _messages = Channel<WriteMessage>(Channel.BUFFERED)
        val messages: Flow<WriteMessage> = _messages.receiveAsFlow()

        private val people =
            repository.mutes.flatMapLatest { mutes ->
                repository.profiles(mutes.people.toList()).map { profiles ->
                    mutes.people.mapNotNull { hex -> PublicKey.parse(hex)?.let { MutedPerson(it, profiles[hex]) } }
                }
            }

        val state: StateFlow<MutedState> =
            combine(repository.mutes, people, accounts.account, busy) { mutes, people, account, busy ->
                MutedState(
                    people = people.sortedBy { it.profile?.name?.lowercase() ?: "~" + it.key.npub },
                    words = (mutes.words.sorted() + mutes.hashtags.sorted().map { "#$it" }),
                    threads = mutes.threads.toList(),
                    private = mutes.private,
                    canSign = account?.canSign ?: false,
                    busy = busy,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), MutedState())

        init {
            viewModelScope.launch {
                accounts.account.map { it?.key }.collect { key ->
                    key?.let { refresh.syncAccount(it) }
                }
            }
        }

        fun unmutePerson(key: PublicKey) = write { actions.unmute(MuteTarget.Person(key.hex)) }

        fun unmuteWord(word: String) =
            write {
                actions.unmute(if (word.startsWith("#")) MuteTarget.Hashtag(word) else MuteTarget.Word(word))
            }

        fun unmuteThreads() =
            write {
                actions.unmute(
                    *state.value.threads
                        .map(MuteTarget::Thread)
                        .toTypedArray()
                )
            }

        /** Mutes what's typed: a `#hashtag`, or a word or phrase. */
        fun add() {
            val text = input.text.toString().trim()
            if (text.isEmpty() || text == "#") return
            input.clearText()
            write { actions.mute(if (text.startsWith("#")) MuteTarget.Hashtag(text) else MuteTarget.Word(text)) }
        }

        private fun write(action: suspend () -> PublishOutcome) {
            if (busy.value) return
            busy.value = true
            viewModelScope.launch {
                NoteInteractionsViewModel.writeAndReport(done = null, action)?.let { _messages.send(it) }
                busy.value = false
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
