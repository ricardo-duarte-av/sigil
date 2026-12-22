package pt.aguiarvieira.sigil.feature.messages

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.canSign
import pt.aguiarvieira.sigil.core.data.dm.Attachment
import pt.aguiarvieira.sigil.core.data.dm.Delivery
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.data.dm.MessageFiles
import pt.aguiarvieira.sigil.core.data.dm.Nip17
import pt.aguiarvieira.sigil.core.data.dm.Outgoing
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.io.File

/** A message as the chat shows it. */
data class ChatMessage(
    val id: String,
    val sender: PublicKey,
    val mine: Boolean,
    val content: String,
    val createdAt: Long,
    /** [Nip17.KIND_MESSAGE] or [Nip17.KIND_FILE]; reactions name it. */
    val kind: Int = Nip17.KIND_MESSAGE,
    /** A file message's encrypted photo or video. */
    val attachment: Attachment? = null,
    /** Reactions by emoji, and how many chose each. */
    val reactions: Map<String, Int> = emptyMap(),
    /** The account's own reaction, if any. */
    val myReaction: String? = null,
)

data class ChatState(
    val people: List<Person> = emptyList(),
    /** Newest first: the list is laid out bottom-up. */
    val messages: List<ChatMessage> = emptyList(),
    val canSign: Boolean = true,
    val sending: Boolean = false,
    /** Participants without a DM inbox list: messages go to their read relays and may be missed. */
    val noInbox: List<Person> = emptyList(),
    /** Nobody in the room can be reached at all: there's nowhere to send. */
    val unreachable: Boolean = false,
)

/** Why a message didn't go out. */
enum class SendProblem { ReadOnly, Nowhere, Queued, Failed }

/** One conversation (a room key: the other participants), kept live while open. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = ChatViewModel.Factory::class)
class ChatViewModel
    @AssistedInject
    constructor(
        @Assisted private val room: String,
        accounts: AccountStore,
        private val dms: DirectMessages,
        private val files: MessageFiles,
        repository: NostrRepository,
    ) : ViewModel() {
        val input = TextFieldState()

        private val account = accounts.account.stateIn(viewModelScope, SharingStarted.Eagerly, null)
        private val sending = MutableStateFlow(false)
        private val delivery = MutableStateFlow<Delivery?>(null)
        private val _problems = MutableSharedFlow<SendProblem>(extraBufferCapacity = 1)
        val problems: SharedFlow<SendProblem> = _problems.asSharedFlow()

        private val members = roomMembers(room)
        private val profiles = repository.profiles(members)

        private val messages =
            account.flatMapLatest { acc ->
                if (acc == null) {
                    flowOf(emptyList())
                } else {
                    combine(dms.messages(room, LIMIT), files.reactions(room)) { rows, reactions ->
                        val byMessage = reactions.groupBy { it.messageId }
                        rows.mapNotNull { row ->
                            PublicKey.parse(row.sender)?.let { sender ->
                                val on = byMessage[row.id].orEmpty()
                                ChatMessage(
                                    id = row.id,
                                    sender = sender,
                                    mine = row.sender == acc.key.hex,
                                    content = row.content,
                                    createdAt = row.createdAt,
                                    kind = row.kind,
                                    attachment =
                                        if (row.kind ==
                                            Nip17.KIND_FILE
                                        ) {
                                            MessageFiles.attachment(row.content, row.tags)
                                        } else {
                                            null
                                        },
                                    reactions = on.groupingBy { it.content }.eachCount(),
                                    myReaction = on.firstOrNull { it.sender == acc.key.hex }?.content,
                                )
                            }
                        }
                    }
                }
            }

        val state: StateFlow<ChatState> =
            combine(account, profiles, messages, sending, delivery) { acc, profiles, messages, sending, delivery ->
                val people = members.mapNotNull { person(it, profiles) }
                ChatState(
                    people = people,
                    messages = messages,
                    canSign = acc?.canSign ?: false,
                    sending = sending,
                    noInbox = people.filter { it.key.hex in delivery?.noInbox.orEmpty() },
                    unreachable = delivery != null && delivery.unreachable.size == members.size,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ChatState())

        init {
            viewModelScope.launch {
                account.filterNotNull().distinctUntilChangedBy { it.key }.collectLatest { acc ->
                    dms.refreshPeople(members)
                    delivery.value = dms.delivery(acc, room)
                }
            }
        }

        /** Runs while the chat is visible: live delivery, and what's shown counts as seen. */
        suspend fun whileVisible() {
            val acc = account.filterNotNull().first()
            coroutineScope {
                launch { dms.live(acc).collect() }
                messages.collect { dms.markSeen(room) }
            }
        }

        fun send() {
            val text = input.text.toString().trim()
            if (text.isEmpty() || sending.value) return
            input.clearText()
            deliver(Outgoing.Text(text)) { problem ->
                // Not signed (refused, signer gone): give the text back so it isn't lost.
                if (problem == SendProblem.Failed || problem == SendProblem.ReadOnly) {
                    input.setTextAndPlaceCursorAtEnd(text)
                }
            }
        }

        /** Sends a picked photo or video, encrypted (NIP-17 kind 15). */
        fun sendFile(uri: Uri) {
            if (!sending.value) deliver(Outgoing.File(uri)) {}
        }

        /** Reacts to [message] with [emoji]; the same emoji again is left as it is. */
        fun react(
            message: ChatMessage,
            emoji: String,
        ) {
            if (message.myReaction == emoji) return
            deliver(Outgoing.Reaction(emoji, message.id, message.sender.hex, message.kind)) {}
        }

        /** The decrypted file of [message], or null when it can't be fetched or opened. */
        suspend fun open(message: ChatMessage): File? {
            val attachment = message.attachment ?: return null
            return runCatching { files.open(message.id, attachment) }.getOrNull()
        }

        private fun deliver(
            message: Outgoing,
            after: (SendProblem?) -> Unit,
        ) {
            val acc = account.value ?: return
            sending.value = true
            viewModelScope.launch {
                val problem =
                    try {
                        val outcome = dms.send(acc, room, message)
                        when {
                            outcome.tried == 0 -> SendProblem.Nowhere
                            outcome.queued -> SendProblem.Queued
                            else -> null
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: ReadOnlyAccountException) {
                        SendProblem.ReadOnly
                    } catch (
                        @Suppress("TooGenericExceptionCaught") _: Exception,
                    ) {
                        SendProblem.Failed
                    }
                after(problem)
                problem?.let { _problems.emit(it) }
                sending.update { false }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(room: String): ChatViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val LIMIT = 500
        }
    }
