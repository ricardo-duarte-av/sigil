package pt.aguiarvieira.sigil.feature.compose

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage

data class ComposeState(
    val replyingTo: Note? = null,
    val canWrite: Boolean = true,
    val sending: Boolean = false,
)

/** The outcome the screen reports before closing (or, for a failure, while staying open). */
sealed interface ComposeResult {
    data class Sent(
        val outcome: PublishOutcome,
    ) : ComposeResult

    data class NotSent(
        val message: WriteMessage,
    ) : ComposeResult
}

@HiltViewModel(assistedFactory = ComposeViewModel.Factory::class)
class ComposeViewModel
    @AssistedInject
    constructor(
        @Assisted("replyTo") private val replyTo: String?,
        @Assisted("quote") quote: String?,
        @Assisted("quoteAuthor") quoteAuthor: String?,
        repository: NostrRepository,
        accounts: AccountStore,
        private val actions: NostrActions,
    ) : ViewModel() {
        /** A quote starts as the quoted note's `nostr:` link below an empty line, cursor on top. */
        val text =
            TextFieldState(
                initialText = quote?.let { "\n\nnostr:" + nevent(it, quoteAuthor) }.orEmpty(),
                initialSelection = TextRange.Zero,
            )
        private val sending = MutableStateFlow(false)
        val result = MutableStateFlow<ComposeResult?>(null)

        val state: StateFlow<ComposeState> =
            combine(
                replyTo?.let(repository::note) ?: flowOf(null),
                accounts.account,
                sending,
            ) { parent, account, sending ->
                ComposeState(parent, canWrite = account?.signer is Signer.External, sending = sending)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ComposeState())

        fun post() {
            val content = text.text.toString().trim()
            if (content.isEmpty() || sending.value) return
            sending.value = true
            viewModelScope.launch {
                var outcome: PublishOutcome? = null
                val message =
                    NoteInteractionsViewModel.writeAndReport(done = null) {
                        actions.post(content, replyTo).also { outcome = it }
                    }
                result.value =
                    outcome?.let(ComposeResult::Sent) ?: ComposeResult.NotSent(message ?: WriteMessage.Failed)
                sending.update { false }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("replyTo") replyTo: String?,
                @Assisted("quote") quote: String?,
                @Assisted("quoteAuthor") quoteAuthor: String?,
            ): ComposeViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val KIND_NOTE = 1

            fun nevent(
                id: String,
                author: String?,
            ): String = NEvent.create(id, author, KIND_NOTE, relays = emptyList())
        }
    }
