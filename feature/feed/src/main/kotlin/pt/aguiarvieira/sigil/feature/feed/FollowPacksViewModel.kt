package pt.aguiarvieira.sigil.feature.feed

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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.follow.FollowPack
import pt.aguiarvieira.sigil.core.data.follow.FollowPacks
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

data class FollowPacksState(
    val packs: List<FollowPack> = emptyList(),
    /** The packs' authors and first few members, by hex key, for their pictures. */
    val profiles: Map<String, Profile> = emptyMap(),
    val loading: Boolean = true,
)

/** Follow packs to discover. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FollowPacksViewModel
    @Inject
    constructor(
        packs: FollowPacks,
        repository: NostrRepository,
        refresh: NostrRefresh,
    ) : ViewModel() {
        private val found = MutableStateFlow(FollowPacksState())

        val state: StateFlow<FollowPacksState> =
            found
                .flatMapLatest { state ->
                    val keys = faces(state.packs)
                    (
                        if (keys.isEmpty()) {
                            flowOf(
                                emptyMap()
                            )
                        } else {
                            repository.profiles(keys)
                        }
                    ).map { state.copy(profiles = it) }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FollowPacksState())

        init {
            viewModelScope.launch {
                val list = runCatching { packs.discover() }.getOrDefault(emptyList())
                found.value = FollowPacksState(list, loading = false)
                runCatching { refresh.syncMissingProfiles(faces(list)) }
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val FACES = 5

            fun faces(packs: List<FollowPack>) =
                packs.flatMap { pack -> listOf(pack.author) + pack.members.take(FACES) }.map { it.hex }.distinct()
        }
    }

data class FollowPackState(
    val pack: FollowPack? = null,
    val profiles: Map<String, Profile> = emptyMap(),
    /** Who the account follows already, by hex key. */
    val followed: Set<String> = emptySet(),
    val loading: Boolean = true,
    /** A follow is being signed and sent. */
    val busy: Boolean = false,
)

/** One follow pack: its people, each followed on its own or all at once. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = FollowPackViewModel.Factory::class)
class FollowPackViewModel
    @AssistedInject
    constructor(
        @Assisted("author") author: String,
        @Assisted("d") d: String,
        packs: FollowPacks,
        repository: NostrRepository,
        refresh: NostrRefresh,
        accounts: AccountStore,
        private val actions: NostrActions,
    ) : ViewModel() {
        private val found = MutableStateFlow(FollowPackState())
        private val busy = MutableStateFlow(false)
        private val _problem = MutableStateFlow<WriteMessage?>(null)
        val problem: StateFlow<WriteMessage?> = _problem.asStateFlow()

        private val followed =
            accounts.account.flatMapLatest { account ->
                if (account == null) flowOf(emptySet()) else repository.follows(account.key).map { it.toSet() }
            }

        val state: StateFlow<FollowPackState> =
            found
                .flatMapLatest { state ->
                    val keys =
                        state.pack
                            ?.members
                            ?.map { it.hex }
                            .orEmpty()
                    (
                        if (keys.isEmpty()) {
                            flowOf(
                                emptyMap()
                            )
                        } else {
                            repository.profiles(keys)
                        }
                    ).map { state.copy(profiles = it) }
                }.combine(combine(followed, busy, ::Pair)) { state, (followed, busy) ->
                    state.copy(followed = followed, busy = busy)
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FollowPackState())

        init {
            viewModelScope.launch {
                val pack = PublicKey.parse(author)?.let { runCatching { packs.pack(it, d) }.getOrNull() }
                found.value = FollowPackState(pack = pack, loading = false)
                pack?.let { runCatching { refresh.syncMissingProfiles(it.members.map { key -> key.hex }) } }
            }
        }

        fun followAll() {
            val pack = state.value.pack ?: return
            val missing = pack.members.filter { it.hex !in state.value.followed }
            if (missing.isNotEmpty()) write { actions.follow(*missing.toTypedArray()) }
        }

        fun toggle(key: PublicKey) {
            val follow = key.hex !in state.value.followed
            write { if (follow) actions.follow(key) else actions.unfollow(key) }
        }

        private fun write(action: suspend () -> PublishOutcome) {
            if (busy.value) return
            busy.value = true
            viewModelScope.launch {
                _problem.value = NoteInteractionsViewModel.writeAndReport(done = null, action = action)
                busy.value = false
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("author") author: String,
                @Assisted("d") d: String,
            ): FollowPackViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
