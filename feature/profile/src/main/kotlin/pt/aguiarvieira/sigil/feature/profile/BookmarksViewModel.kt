package pt.aguiarvieira.sigil.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import javax.inject.Inject

data class BookmarksState(
    val notes: List<Note> = emptyList(),
    val loading: Boolean = true,
)

/** The account's NIP-51 bookmarks, most recently bookmarked first. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BookmarksViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        repository: NostrRepository,
        private val refresh: NostrRefresh,
    ) : ViewModel() {
        private val account = accounts.account.map { it?.key }.distinctUntilChanged()
        private val ids =
            account.flatMapLatest { key ->
                if (key ==
                    null
                ) {
                    flowOf(emptyList())
                } else {
                    repository.bookmarks(key)
                }
            }
        private val loading = MutableStateFlow(true)

        val state: StateFlow<BookmarksState> =
            ids
                .flatMapLatest { ids ->
                    combine(repository.notes(ids), loading) { notes, loading ->
                        val order = ids.withIndex().associate { (index, id) -> id to index }
                        BookmarksState(notes.sortedBy { order[it.id] ?: Int.MAX_VALUE }, loading)
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), BookmarksState())

        init {
            viewModelScope.launch {
                try {
                    val key = account.filterNotNull().first()
                    refresh.syncAccount(key)
                    refresh.syncNotes(ids.first(), key)
                } finally {
                    loading.value = false
                }
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
