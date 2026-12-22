package pt.aguiarvieira.sigil.core.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.CustomEmoji
import pt.aguiarvieira.sigil.core.data.Interactions
import pt.aguiarvieira.sigil.core.data.MuteTarget
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Reaction
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.reaction.Reactions
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject

data class InteractionState(
    val interactions: Interactions = Interactions(),
    val canWrite: Boolean = false,
    /** The signed-in account (hex): its own notes can be deleted. */
    val me: String? = null,
)

/** What a write attempt has to tell the user. */
enum class WriteMessage { ReadOnly, Queued, Failed, Reposted, Muted, Followed, Deleted }

/** Likes and reposts from any list of notes, shared by every screen that shows them. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NoteInteractionsViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        repository: NostrRepository,
        private val actions: NostrActions,
        private val reactions: Reactions,
    ) : ViewModel() {
        val state: StateFlow<InteractionState> =
            accounts.account
                .flatMapLatest { account ->
                    if (account == null) {
                        flowOf(InteractionState())
                    } else {
                        repository.interactions(account.key).map {
                            InteractionState(it, canWrite = account.signer != Signer.ReadOnly, me = account.key.hex)
                        }
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), InteractionState())

        private val _messages = Channel<WriteMessage>(Channel.BUFFERED)
        val messages: Flow<WriteMessage> = _messages.receiveAsFlow()

        fun react(
            noteId: String,
            reaction: Reaction = Reaction.Like,
        ) {
            if (noteId in state.value.interactions.liked) return
            write { actions.react(noteId, reaction) }
        }

        /** The account's NIP-30 custom emoji, for the reaction picker (empty if it has none). */
        suspend fun customEmoji(): List<CustomEmoji> {
            val me = state.value.me ?: return emptyList()
            return runCatching { reactions.customEmoji(checkNotNull(PublicKey.parse(me))) }.getOrDefault(emptyList())
        }

        fun repost(noteId: String) {
            if (noteId in state.value.interactions.reposted) return
            write(done = WriteMessage.Reposted) { actions.repost(noteId) }
        }

        /** Adds [target] to the mute list; what it hides disappears from every feed. */
        fun mute(target: MuteTarget) {
            write(done = WriteMessage.Muted) { actions.mute(target) }
        }

        fun bookmark(
            noteId: String,
            add: Boolean,
        ) {
            write { actions.bookmark(noteId, add) }
        }

        /** NIP-09: retracts one of the account's own notes. */
        fun delete(noteId: String) {
            write(done = WriteMessage.Deleted) { actions.delete(noteId) }
        }

        private fun write(
            done: WriteMessage? = null,
            action: suspend () -> PublishOutcome,
        ) {
            viewModelScope.launch { writeAndReport(done, action)?.let { _messages.send(it) } }
        }

        companion object {
            private const val STOP_TIMEOUT_MS = 5_000L

            /** Runs a write and says what the user should hear about it (null: nothing). */
            @Suppress("TooGenericExceptionCaught") // The signer app can fail in any way; all mean "not signed".
            suspend fun writeAndReport(
                done: WriteMessage?,
                action: suspend () -> PublishOutcome,
            ): WriteMessage? =
                try {
                    if (action().queued) WriteMessage.Queued else done
                } catch (e: CancellationException) {
                    throw e
                } catch (_: ReadOnlyAccountException) {
                    WriteMessage.ReadOnly
                } catch (_: Exception) {
                    WriteMessage.Failed
                }
        }
    }
