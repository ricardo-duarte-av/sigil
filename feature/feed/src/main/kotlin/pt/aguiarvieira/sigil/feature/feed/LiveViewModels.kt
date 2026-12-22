package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.live.LiveChat
import pt.aguiarvieira.sigil.core.data.live.LiveChatItem
import pt.aguiarvieira.sigil.core.data.live.LiveStream
import pt.aguiarvieira.sigil.core.data.live.LiveStreams
import javax.inject.Inject

/** Streams live now from people the account follows, for the strip above the Following feed. */
@HiltViewModel
class LiveStripViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        streams: LiveStreams,
    ) : ViewModel() {
        private val _live = MutableStateFlow<List<LiveStream>>(emptyList())
        val live: StateFlow<List<LiveStream>> = _live.asStateFlow()

        init {
            viewModelScope.launch {
                val account = accounts.account.first() ?: return@launch
                _live.value = runCatching { streams.followed(account.key) }.getOrDefault(emptyList())
            }
        }
    }

data class LiveStreamState(
    val stream: LiveStream? = null,
    val host: Profile? = null,
    val loading: Boolean = true,
)

/** The stream's chat and zaps, with the profiles of who wrote them. */
data class LiveChatState(
    val items: List<LiveChatItem> = emptyList(),
    val profiles: Map<String, Profile> = emptyMap(),
    val sending: Boolean = false,
    val sendFailed: Boolean = false,
)

/** One live event, fetched by its address, and its chat. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = LiveStreamViewModel.Factory::class)
class LiveStreamViewModel
    @AssistedInject
    constructor(
        @Assisted("owner") owner: String,
        @Assisted("d") d: String,
        streams: LiveStreams,
        repository: NostrRepository,
        private val chat: LiveChat,
        private val refresh: NostrRefresh,
    ) : ViewModel() {
        private val found = MutableStateFlow<LiveStream?>(null)
        private val loading = MutableStateFlow(true)
        private val items = MutableStateFlow<List<LiveChatItem>>(emptyList())
        private val sending = MutableStateFlow(false)
        private val sendFailed = MutableStateFlow(false)

        /** What the account is typing into the chat. */
        val draft = TextFieldState()

        val chatState: StateFlow<LiveChatState> =
            items
                .flatMapLatest { list ->
                    val keys = list.mapNotNull { it.author?.hex }.distinct()
                    (if (keys.isEmpty()) flowOf(emptyMap()) else repository.profiles(keys)).map { list to it }
                }.combine(combine(sending, sendFailed, ::Pair)) { (list, profiles), (isSending, failed) ->
                    LiveChatState(list, profiles, isSending, failed)
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LiveChatState())

        val state: StateFlow<LiveStreamState> =
            combine(found, loading) { stream, loading -> stream to loading }
                .flatMapLatest { (stream, loading) ->
                    val host = stream?.host?.hex
                    (if (host == null) flowOf(emptyMap()) else repository.profiles(listOf(host))).map { profiles ->
                        LiveStreamState(stream, host?.let(profiles::get), loading = loading)
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LiveStreamState())

        init {
            viewModelScope.launch {
                val stream = runCatching { streams.stream(owner, d) }.getOrNull()
                found.value = stream
                loading.value = false
                if (stream != null) follow(stream)
            }
        }

        /** Loads the chat, then keeps adding to it while the screen lives. */
        private suspend fun follow(stream: LiveStream) {
            val zapSigner = chat.zapSigner(stream)
            val since = System.currentTimeMillis() / MILLIS
            items.value = runCatching { chat.history(stream, zapSigner) }.getOrDefault(emptyList())
            missingProfiles(items.value)
            chat.live(stream, since, zapSigner).collect { item ->
                if (items.value.none { it.id == item.id }) {
                    items.value = (items.value + item).sortedBy { it.createdAt }.takeLast(MAX_ITEMS)
                    missingProfiles(listOf(item))
                }
            }
        }

        private fun missingProfiles(list: List<LiveChatItem>) {
            val keys = list.mapNotNull { it.author?.hex }.distinct()
            if (keys.isNotEmpty()) viewModelScope.launch { runCatching { refresh.syncMissingProfiles(keys) } }
        }

        fun send() {
            val stream = found.value ?: return
            val text = draft.text.toString().trim()
            if (text.isEmpty() || sending.value) return
            viewModelScope.launch {
                sending.value = true
                val outcome = runCatching { chat.send(stream, text) }.getOrNull()
                val sent = outcome != null && !outcome.queued
                if (sent) draft.clearText()
                sendFailed.value = !sent
                sending.value = false
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("owner") owner: String,
                @Assisted("d") d: String,
            ): LiveStreamViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val MILLIS = 1000L
            const val MAX_ITEMS = 500
        }
    }
