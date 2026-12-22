package pt.aguiarvieira.sigil.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.feeds.CustomFeeds
import pt.aguiarvieira.sigil.core.data.feeds.FeedProvider
import pt.aguiarvieira.sigil.core.data.feeds.FeedResult
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import javax.inject.Inject

data class CustomFeedsState(
    val providers: List<FeedProvider> = emptyList(),
    val loading: Boolean = true,
)

/** Custom feed services to pick from. */
@HiltViewModel
class CustomFeedsViewModel
    @Inject
    constructor(
        feeds: CustomFeeds,
    ) : ViewModel() {
        private val _state = MutableStateFlow(CustomFeedsState())
        val state: StateFlow<CustomFeedsState> = _state.asStateFlow()

        init {
            viewModelScope.launch {
                _state.value =
                    CustomFeedsState(runCatching { feeds.providers() }.getOrDefault(emptyList()), loading = false)
            }
        }
    }

/** Where a custom feed stands. */
sealed interface FeedStatus {
    data object Asking : FeedStatus

    data object Ready : FeedStatus

    data object ReadOnly : FeedStatus

    data object PaymentRequired : FeedStatus

    data object NoAnswer : FeedStatus

    data class Failed(
        val reason: String?,
    ) : FeedStatus
}

data class CustomFeedState(
    val provider: FeedProvider? = null,
    val notes: List<Note> = emptyList(),
    val status: FeedStatus = FeedStatus.Asking,
)

/** One custom feed: asks its service, then shows the notes it picked, in its order. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = CustomFeedViewModel.Factory::class)
class CustomFeedViewModel
    @AssistedInject
    constructor(
        @Assisted("key") private val key: String,
        @Assisted("d") private val d: String,
        private val feeds: CustomFeeds,
        private val refresh: NostrRefresh,
        repository: NostrRepository,
    ) : ViewModel() {
        private val provider = MutableStateFlow<FeedProvider?>(null)
        private val ids = MutableStateFlow<List<String>>(emptyList())
        private val status = MutableStateFlow<FeedStatus>(FeedStatus.Asking)

        val state: StateFlow<CustomFeedState> =
            ids
                .flatMapLatest { list ->
                    val order = list.withIndex().associate { (index, id) -> id to index }
                    (if (list.isEmpty()) flowOf(emptyList()) else repository.notes(list))
                        .map { notes -> notes.sortedBy { order[it.id] ?: Int.MAX_VALUE } }
                }.combine(combine(provider, status, ::Pair)) { notes, (provider, status) ->
                    CustomFeedState(provider, notes, status)
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CustomFeedState())

        init {
            load()
        }

        /** Asks the service again for a fresh feed. */
        fun load() {
            if (status.value == FeedStatus.Asking && provider.value != null) return
            status.value = FeedStatus.Asking
            viewModelScope.launch {
                val found =
                    provider.value
                        ?: feeds.provider(key, d)
                        ?: runCatching { feeds.providers() }.getOrDefault(emptyList()).firstOrNull {
                            it.key.hex == key &&
                                it.d == d
                        }
                provider.value = found
                status.value = if (found == null) FeedStatus.Failed(null) else ask(found)
            }
        }

        private suspend fun ask(found: FeedProvider): FeedStatus =
            try {
                when (val result = feeds.request(found)) {
                    is FeedResult.Notes -> {
                        runCatching { refresh.syncNotes(result.ids, null) }
                        ids.value = result.ids
                        FeedStatus.Ready
                    }

                    FeedResult.PaymentRequired -> {
                        FeedStatus.PaymentRequired
                    }

                    FeedResult.NoAnswer -> {
                        FeedStatus.NoAnswer
                    }

                    is FeedResult.Failed -> {
                        FeedStatus.Failed(result.reason)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ReadOnlyAccountException) {
                FeedStatus.ReadOnly
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                FeedStatus.Failed(e.message)
            }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("key") key: String,
                @Assisted("d") d: String,
            ): CustomFeedViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
