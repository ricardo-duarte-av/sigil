package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.search.Search
import pt.aguiarvieira.sigil.core.data.search.SearchResults
import pt.aguiarvieira.sigil.core.data.search.SearchTarget
import javax.inject.Inject

enum class SearchTab { People, Notes }

data class SearchState(
    val query: String = "",
    val tab: SearchTab = SearchTab.People,
    val people: List<Profile> = emptyList(),
    val notes: List<Note> = emptyList(),
    val searching: Boolean = false,
)

/**
 * Explore: people (cached matches at once, then the search relays') and notes. A query that names
 * one profile or note (npub, nevent, NIP-05…) opens it instead, through [targets].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel
    @Inject
    constructor(
        private val search: Search,
        private val repository: NostrRepository,
        private val refresh: NostrRefresh,
    ) : ViewModel() {
        val input = TextFieldState()

        private val query = MutableStateFlow("")
        private val tab = MutableStateFlow(SearchTab.People)
        private val results = MutableStateFlow(SearchResults())
        private val searching = MutableStateFlow(false)
        private var job: Job? = null

        private val _targets = Channel<SearchTarget>(Channel.BUFFERED)
        val targets: Flow<SearchTarget> = _targets.receiveAsFlow()

        private val people =
            combine(query, results) { query, results -> query to results.people }.flatMapLatest { (query, remote) ->
                combine(repository.searchProfiles(query, LOCAL_PEOPLE), repository.profiles(remote), repository.mutes) {
                    local,
                    found,
                    mutes,
                    ->
                    // The relays' ranking first, then cached matches they didn't return.
                    (remote.mapNotNull { found[it] } + local)
                        .distinctBy { it.key }
                        .filterNot { it.key.hex in mutes.people }
                }
            }

        private val notes = results.flatMapLatest { repository.notes(it.notes) }

        val state: StateFlow<SearchState> =
            combine(query, tab, people, notes, searching) { query, tab, people, notes, searching ->
                SearchState(query, tab, people, notes, searching)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchState())

        fun select(selected: SearchTab) = tab.update { selected }

        fun submit() {
            val text = input.text.toString().trim()
            if (text.isEmpty()) return
            job?.cancel()
            query.value = text
            results.value = SearchResults()
            if (text.startsWith("#")) tab.value = SearchTab.Notes
            job =
                viewModelScope.launch {
                    searching.value = true
                    try {
                        val target = search.target(text)
                        if (target != null) {
                            _targets.send(target)
                        } else {
                            results.value = search.run(text)
                            // Names and pictures for the notes' authors not cached yet.
                            refresh.syncMissingProfiles(results.value.authors)
                        }
                    } finally {
                        searching.value = false
                    }
                }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val LOCAL_PEOPLE = 20
        }
    }
