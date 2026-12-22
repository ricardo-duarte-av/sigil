package pt.aguiarvieira.sigil.feature.profile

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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.MuteTarget
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.LocalAccounts
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage

data class ProfileState(
    val key: PublicKey,
    val profile: Profile? = null,
    val notes: List<Note> = emptyList(),
    val following: Int = 0,
    val isOwn: Boolean = false,
    val readOnly: Boolean = false,
    val loading: Boolean = true,
    /** This is the signed-in account and its key is the built-in one. */
    val localKey: Boolean = false,
    /** Whether the signed-in account follows this one. */
    val followed: Boolean = false,
    /** A follow or unfollow is being signed and sent. */
    val followBusy: Boolean = false,
    /** The signed-in account muted this one: its notes are hidden from feeds. */
    val muted: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = ProfileViewModel.Factory::class)
class ProfileViewModel
    @AssistedInject
    constructor(
        @Assisted keyHex: String,
        repository: NostrRepository,
        private val refresh: NostrRefresh,
        private val accounts: AccountStore,
        private val actions: NostrActions,
        private val localAccounts: LocalAccounts,
    ) : ViewModel() {
        private val key = requireNotNull(PublicKey.parse(keyHex)) { "Not a public key: $keyHex" }
        private val loading = MutableStateFlow(true)
        private val followBusy = MutableStateFlow(false)
        private val _messages = Channel<WriteMessage>(Channel.BUFFERED)
        val messages: Flow<WriteMessage> = _messages.receiveAsFlow()

        private val followedByMe =
            accounts.account.flatMapLatest { account ->
                if (account == null) flowOf(false) else repository.follows(account.key).map { key.hex in it }
            }

        /** Whether the account follows this one, and whether it muted it. */
        private val relation =
            combine(
                followedByMe,
                repository.mutes.map { key.hex in it.people }
            ) { followed, muted -> followed to muted }

        private val content =
            combine(repository.profile(key), repository.notesBy(key, NOTES_LIMIT), repository.follows(key)) {
                profile,
                notes,
                follows,
                ->
                ProfileState(key = key, profile = profile, notes = notes, following = follows.size)
            }

        val state: StateFlow<ProfileState> =
            combine(
                content,
                accounts.account,
                loading,
                relation,
                followBusy,
            ) { base, account, loading, (followed, muted), busy ->
                base.copy(
                    isOwn = account?.key == key,
                    readOnly = account?.key == key && account.signer == Signer.ReadOnly,
                    localKey = account?.key == key && account.signer == Signer.Local,
                    loading = loading,
                    followed = followed,
                    followBusy = busy,
                    muted = muted,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ProfileState(key))

        fun toggleFollow() {
            if (followBusy.value) return
            val follow = !state.value.followed
            followBusy.value = true
            viewModelScope.launch {
                val message =
                    NoteInteractionsViewModel.writeAndReport(done = null) {
                        if (follow) actions.follow(key) else actions.unfollow(key)
                    }
                followBusy.value = false
                message?.let { _messages.send(it) }
            }
        }

        fun toggleMute() {
            val target = MuteTarget.Person(key.hex)
            val mute = !state.value.muted
            viewModelScope.launch {
                NoteInteractionsViewModel
                    .writeAndReport(done = if (mute) WriteMessage.Muted else null) {
                        if (mute) actions.mute(target) else actions.unmute(target)
                    }?.let { _messages.send(it) }
            }
        }

        init {
            viewModelScope.launch {
                try {
                    refresh.syncProfile(key)
                } finally {
                    loading.value = false
                }
            }
        }

        fun signOut() {
            viewModelScope.launch { localAccounts.signOut() }
        }

        @AssistedFactory
        interface Factory {
            fun create(keyHex: String): ProfileViewModel
        }

        private companion object {
            const val NOTES_LIMIT = 100
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
