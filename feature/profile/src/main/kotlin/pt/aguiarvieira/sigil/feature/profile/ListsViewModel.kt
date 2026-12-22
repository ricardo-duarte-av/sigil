package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.lists.PeopleList
import pt.aguiarvieira.sigil.core.data.lists.PeopleLists
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

/** The account's people lists: made, filled, emptied and deleted from profiles and the Lists screen. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ListsViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        private val peopleLists: PeopleLists,
    ) : ViewModel() {
        val lists: StateFlow<List<PeopleList>> =
            accounts.account
                .flatMapLatest { peopleLists.lists(it?.key) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

        /** The name of a new list. */
        val newTitle = TextFieldState()

        private val _messages = Channel<WriteMessage>(Channel.BUFFERED)
        val messages: Flow<WriteMessage> = _messages.receiveAsFlow()

        /** A new list from [newTitle], holding [member] (hex) when given. */
        fun create(member: String? = null) {
            val title = newTitle.text.toString().trim()
            if (title.isEmpty()) return
            newTitle.clearText()
            write { peopleLists.create(title, listOfNotNull(member)) }
        }

        fun toggle(
            d: String,
            member: String,
            add: Boolean,
        ) {
            write { peopleLists.edit(d, member, add) }
        }

        fun delete(d: String) {
            write { peopleLists.delete(d) }
        }

        private fun write(action: suspend () -> PublishOutcome) {
            viewModelScope.launch { NoteInteractionsViewModel.writeAndReport(null, action)?.let { _messages.send(it) } }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
