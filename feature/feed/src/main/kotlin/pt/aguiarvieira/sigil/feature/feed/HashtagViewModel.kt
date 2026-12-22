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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.Interests
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage

data class HashtagState(
    val tag: String,
    val notes: List<Note> = emptyList(),
    val followed: Boolean = false,
    val followBusy: Boolean = false,
    val refreshing: Boolean = false,
    /** True until the first refresh has finished, so empty means "nothing yet". */
    val loading: Boolean = true,
)

/** One hashtag's feed, kept live while open, and whether the account follows it. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = HashtagViewModel.Factory::class)
class HashtagViewModel
    @AssistedInject
    constructor(
        @Assisted rawTag: String,
        repository: NostrRepository,
        private val refresh: NostrRefresh,
        private val actions: NostrActions,
    ) : ViewModel() {
        private val tag = Interests.normalize(rawTag)
        private val limit = MutableStateFlow(PAGE)
        private val refreshing = MutableStateFlow(false)
        private val loading = MutableStateFlow(true)
        private val followBusy = MutableStateFlow(false)

        private val _messages = Channel<WriteMessage>(Channel.BUFFERED)
        val messages: Flow<WriteMessage> = _messages.receiveAsFlow()

        private val notes = limit.flatMapLatest { repository.hashtagFeed(tag, it) }
        private val followed = repository.followedHashtags.map { tag in it }

        val state: StateFlow<HashtagState> =
            combine(notes, followed, followBusy, refreshing, loading) { notes, followed, busy, refreshing, loading ->
                HashtagState(tag, notes, followed, busy, refreshing, loading)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HashtagState(tag))

        init {
            refresh()
            viewModelScope.launch {
                refresh.liveHashtag(tag, sinceSeconds = System.currentTimeMillis() / MILLIS).collect {}
            }
        }

        fun refresh() {
            if (refreshing.value) return
            refreshing.value = true
            viewModelScope.launch {
                try {
                    refresh.syncHashtag(tag)
                } finally {
                    refreshing.value = false
                    loading.value = false
                }
            }
        }

        fun loadMore() {
            if (state.value.notes.size >= limit.value) limit.update { it + PAGE }
        }

        fun toggleFollow() {
            if (followBusy.value) return
            val follow = !state.value.followed
            followBusy.value = true
            viewModelScope.launch {
                val message =
                    NoteInteractionsViewModel.writeAndReport(done = if (follow) WriteMessage.Followed else null) {
                        actions.followHashtag(tag, follow)
                    }
                followBusy.value = false
                message?.let { _messages.send(it) }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(rawTag: String): HashtagViewModel
        }

        private companion object {
            const val PAGE = 60
            const val STOP_TIMEOUT_MS = 5_000L
            const val MILLIS = 1000L
        }
    }
