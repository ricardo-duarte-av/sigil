package pt.aguiarvieira.sigil.feature.thread

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.nostr.PublicKey

data class ThreadState(
    val focusId: String,
    val notes: List<Note> = emptyList(),
    val loading: Boolean = true,
)

@HiltViewModel(assistedFactory = ThreadViewModel.Factory::class)
class ThreadViewModel
    @AssistedInject
    constructor(
        @Assisted("noteId") private val noteId: String,
        @Assisted("author") private val author: String?,
        repository: NostrRepository,
        private val refresh: NostrRefresh,
    ) : ViewModel() {
        private val loading = MutableStateFlow(true)

        val state: StateFlow<ThreadState> =
            combine(repository.thread(noteId), loading) { notes, loading ->
                ThreadState(noteId, notes, loading)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ThreadState(noteId))

        init {
            viewModelScope.launch {
                try {
                    refresh.syncThread(noteId, author?.let(PublicKey::parse))
                } finally {
                    loading.value = false
                }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("noteId") noteId: String,
                @Assisted("author") author: String?,
            ): ThreadViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
