package pt.aguiarvieira.sigil.feature.profile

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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.FOLLOWERS_LIMIT
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/** Someone in a follow list: their profile once known. */
data class ListedPerson(
    val key: PublicKey,
    val profile: Profile?,
)

data class FollowsState(
    val people: List<ListedPerson> = emptyList(),
    val loading: Boolean = true,
    /** The relays may know more followers than were asked for. */
    val capped: Boolean = false,
)

/** Who a profile follows (its kind-3 list), or who follows it (lists that name it, per the indexers). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = FollowsViewModel.Factory::class)
class FollowsViewModel
    @AssistedInject
    constructor(
        @Assisted keyHex: String,
        @Assisted followers: Boolean,
        repository: NostrRepository,
        refresh: NostrRefresh,
    ) : ViewModel() {
        private val key = requireNotNull(PublicKey.parse(keyHex)) { "Not a public key: $keyHex" }
        private val loading = MutableStateFlow(true)
        private val followerKeys = MutableStateFlow<List<String>>(emptyList())

        private val keys = if (followers) followerKeys else repository.follows(key)

        val state: StateFlow<FollowsState> =
            keys
                .flatMapLatest { list ->
                    combine(repository.profiles(list), loading) { profiles, loading ->
                        FollowsState(
                            people =
                                list.mapNotNull { hex ->
                                    PublicKey.parse(hex)?.let { ListedPerson(it, profiles[hex]) }
                                },
                            loading = loading,
                            capped = followers && list.size >= FOLLOWERS_LIMIT,
                        )
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FollowsState())

        init {
            viewModelScope.launch {
                try {
                    if (followers) {
                        followerKeys.value = refresh.followers(key)
                    } else {
                        refresh.syncAccount(key)
                        refresh.syncMissingProfiles(keys.first())
                    }
                } finally {
                    loading.value = false
                }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                keyHex: String,
                followers: Boolean,
            ): FollowsViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
