package pt.aguiarvieira.sigil.feature.messages

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject

data class NewChatState(
    /** A key pasted into the search field (npub, nprofile or hex). */
    val pasted: PublicKey? = null,
    /** Followed people matching the search, by name. */
    val people: List<Person> = emptyList(),
)

/** Picking who to message: someone followed, or any key pasted in. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NewChatViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        repository: NostrRepository,
    ) : ViewModel() {
        val search = TextFieldState()

        private val followed =
            accounts.account.flatMapLatest { acc ->
                if (acc == null) {
                    flowOf(emptyList())
                } else {
                    repository.follows(acc.key).flatMapLatest { keys ->
                        repository.profiles(keys).map { profiles -> keys.mapNotNull { person(it, profiles) } }
                    }
                }
            }

        val state: StateFlow<NewChatState> =
            combine(followed, snapshotFlow { search.text.toString().trim() }) { people, query ->
                val pasted = PublicKey.parse(query.removePrefix("nostr:"))
                val matches =
                    if (query.isEmpty()) {
                        people
                    } else {
                        people.filter { it.name?.contains(query, ignoreCase = true) == true }
                    }
                NewChatState(pasted, matches.sortedBy { it.name?.lowercase() ?: "\uFFFF" })
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), NewChatState())

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
