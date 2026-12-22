package pt.aguiarvieira.sigil.feature.compose

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.canSign
import pt.aguiarvieira.sigil.core.data.media.Blossom
import pt.aguiarvieira.sigil.core.data.media.Uploaded
import pt.aguiarvieira.sigil.core.data.write.Drafts
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage

data class ComposeState(
    val replyingTo: Note? = null,
    val canWrite: Boolean = true,
    val sending: Boolean = false,
    val attachments: List<Attachment> = emptyList(),
) {
    val uploading: Boolean get() = attachments.any { it.uploading }
}

/** A picked photo or video: uploading, uploaded (its URL is in the text), or failed. */
data class Attachment(
    val id: Long,
    val uri: Uri,
    val uploaded: Uploaded? = null,
    val failure: String? = null,
    /** Alt text: what the picture shows, for whoever can't see it. */
    val alt: String = "",
) {
    val uploading: Boolean get() = uploaded == null && failure == null
}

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
        @Assisted("sharedText") sharedText: String?,
        @Assisted("sharedMedia") sharedMedia: List<String>,
        repository: NostrRepository,
        private val accounts: AccountStore,
        private val actions: NostrActions,
        private val drafts: Drafts,
        private val blossom: Blossom,
    ) : ViewModel() {
        /** A quote starts as the quoted note's `nostr:` link below an empty line, cursor on top. */
        val text =
            TextFieldState(
                initialText = sharedText ?: quote?.let { "\n\nnostr:" + nevent(it, quoteAuthor) }.orEmpty(),
                initialSelection = TextRange.Zero,
            )
        private val sending = MutableStateFlow(false)
        private val attachments = MutableStateFlow<List<Attachment>>(emptyList())
        private var nextId = 0L
        val result = MutableStateFlow<ComposeResult?>(null)

        /** A NIP-88 poll's choices, while the note is one (new notes only, not replies). */
        val pollOptions = mutableStateListOf<TextFieldState>()
        var pollMultiple by mutableStateOf(false)

        /** There's text, and a poll (if it is one) has at least two choices. */
        val hasContent: Boolean
            get() = text.text.isNotBlank() && (pollOptions.isEmpty() || pollOptions.count { it.text.isNotBlank() } >= 2)

        val state: StateFlow<ComposeState> =
            combine(
                replyTo?.let(repository::note) ?: flowOf(null),
                accounts.account,
                sending,
                attachments,
            ) { parent, account, sending, attachments ->
                ComposeState(parent, canWrite = account?.canSign == true, sending = sending, attachments = attachments)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ComposeState())

        /** The text came back from a draft, so the screen can offer to discard it. */
        var draftRestored by mutableStateOf(false)
            private set

        /** Where the draft is kept: new notes and replies have one; quotes and shares start fresh. */
        private val keepsDraft = quote == null && sharedText == null && sharedMedia.isEmpty()

        init {
            // Shared photos and videos upload at once, while the sharing app's grant to read them lasts.
            if (sharedMedia.isNotEmpty()) attach(sharedMedia.map(Uri::parse))
            if (keepsDraft) viewModelScope.launch { keepDraft() }
        }

        @OptIn(FlowPreview::class)
        private suspend fun keepDraft() {
            val me =
                accounts.account
                    .first()
                    ?.key
                    ?.hex ?: return
            drafts.get(me, replyTo)?.let { saved ->
                if (text.text.isEmpty()) {
                    text.setTextAndPlaceCursorAtEnd(saved)
                    draftRestored = true
                }
            }
            snapshotFlow { text.text.toString() }
                .drop(1)
                .debounce(DRAFT_SAVE_MS)
                .collect { if (!sending.value) drafts.save(me, replyTo, it) }
        }

        /** Empties the composer and forgets its draft. */
        fun discardDraft() {
            text.clearText()
            draftRestored = false
            viewModelScope.launch {
                accounts.account
                    .first()
                    ?.key
                    ?.hex
                    ?.let { drafts.save(it, replyTo, "") }
            }
        }

        /** Uploads [uris] to Blossom; each URL goes into the text as its upload finishes. */
        fun attach(uris: List<Uri>) {
            uris.forEach { uri ->
                val attachment = Attachment(nextId++, uri)
                attachments.update { it + attachment }
                upload(attachment)
            }
        }

        fun retry(id: Long) {
            val attachment = attachments.value.firstOrNull { it.id == id && it.failure != null } ?: return
            val fresh = attachment.copy(failure = null)
            attachments.update { list -> list.map { if (it.id == id) fresh else it } }
            upload(fresh)
        }

        /** Sets [id]'s alt text. */
        fun describe(
            id: Long,
            alt: String,
        ) {
            attachments.update { list -> list.map { if (it.id == id) it.copy(alt = alt.trim()) else it } }
        }

        /** Drops the attachment and its URL from the text. */
        fun remove(id: Long) {
            val attachment = attachments.value.firstOrNull { it.id == id } ?: return
            attachments.update { list -> list.filterNot { it.id == id } }
            attachment.uploaded?.url?.let { url ->
                val without =
                    text.text
                        .toString()
                        .replace("\n$url", "")
                        .replace(url, "")
                text.setTextAndPlaceCursorAtEnd(without)
            }
        }

        private fun upload(attachment: Attachment) {
            viewModelScope.launch {
                val done =
                    try {
                        val uploaded = blossom.upload(attachment.uri)
                        text.edit {
                            val separator = if (length == 0 || toString().endsWith("\n")) "" else "\n"
                            append(separator + uploaded.url)
                        }
                        attachment.copy(uploaded = uploaded)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: ReadOnlyAccountException) {
                        attachment.copy(failure = "")
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        attachment.copy(failure = e.message ?: e::class.simpleName.orEmpty())
                    }
                attachments.update { list -> list.map { if (it.id == attachment.id) done else it } }
            }
        }

        /** Makes the note a poll (two empty choices to start), or plain again. */
        fun togglePoll() {
            if (pollOptions.isEmpty()) {
                repeat(2) { pollOptions += TextFieldState() }
            } else {
                pollOptions.clear()
            }
        }

        fun addPollOption() {
            if (pollOptions.size < MAX_POLL_OPTIONS) pollOptions += TextFieldState()
        }

        fun removePollOption(index: Int) {
            if (pollOptions.size > 2) pollOptions.removeAt(index)
        }

        fun post() {
            val content = text.text.toString().trim()
            if (content.isEmpty() || sending.value || state.value.uploading) return
            val choices = pollOptions.map { it.text.toString().trim() }.filter { it.isNotEmpty() }
            if (pollOptions.isNotEmpty() && choices.size < 2) return
            // imeta (NIP-92) for each upload whose URL is still in the text.
            val imeta =
                attachments.value
                    .filter { it.uploaded?.url?.let(content::contains) == true }
                    .mapNotNull { it.uploaded?.imeta(it.alt) }
            sending.value = true
            viewModelScope.launch {
                var outcome: PublishOutcome? = null
                val message =
                    NoteInteractionsViewModel.writeAndReport(done = null) {
                        if (pollOptions.isEmpty()) {
                            actions.post(content, replyTo, imeta)
                        } else {
                            actions.post(content, null, imeta + pollTags(choices), kind = KIND_POLL)
                        }.also { outcome = it }
                    }
                if (outcome != null && keepsDraft) {
                    accounts.account
                        .first()
                        ?.key
                        ?.hex
                        ?.let { drafts.save(it, replyTo, "") }
                }
                result.value =
                    outcome?.let(ComposeResult::Sent) ?: ComposeResult.NotSent(message ?: WriteMessage.Failed)
                sending.update { false }
            }
        }

        /** NIP-88 option tags (ids "0", "1", …) and the poll type. */
        private fun pollTags(choices: List<String>): List<List<String>> =
            choices.mapIndexed { index, label -> listOf("option", index.toString(), label) } +
                listOf(listOf("polltype", if (pollMultiple) "multiplechoice" else "singlechoice"))

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("replyTo") replyTo: String?,
                @Assisted("quote") quote: String?,
                @Assisted("quoteAuthor") quoteAuthor: String?,
                @Assisted("sharedText") sharedText: String?,
                @Assisted("sharedMedia") sharedMedia: List<String>,
            ): ComposeViewModel
        }

        private companion object {
            const val DRAFT_SAVE_MS = 600L
            const val STOP_TIMEOUT_MS = 5_000L
            const val KIND_NOTE = 1
            const val KIND_POLL = 1068
            const val MAX_POLL_OPTIONS = 10

            fun nevent(
                id: String,
                author: String?,
            ): String = NEvent.create(id, author, KIND_NOTE, relays = emptyList())
        }
    }
