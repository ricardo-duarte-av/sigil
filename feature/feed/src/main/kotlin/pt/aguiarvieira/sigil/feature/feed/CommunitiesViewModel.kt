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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.canSign
import pt.aguiarvieira.sigil.core.data.communities.Communities
import pt.aguiarvieira.sigil.core.data.communities.Community
import pt.aguiarvieira.sigil.core.data.communities.CommunityPost
import pt.aguiarvieira.sigil.core.data.communities.CommunityRef
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

data class CommunitiesState(
    val joined: List<Community> = emptyList(),
    val discover: List<Community> = emptyList(),
    val loading: Boolean = true,
    val canSign: Boolean = false,
    val invalidAddress: Boolean = false,
)

/** The account's NIP-72 communities, recent ones to discover, and opening one by its address. */
@HiltViewModel
class CommunitiesViewModel
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val communities: Communities,
    ) : ViewModel() {
        private val _state = MutableStateFlow(CommunitiesState())
        val state: StateFlow<CommunitiesState> = _state.asStateFlow()
        val address = TextFieldState()

        init {
            viewModelScope.launch {
                val account = accounts.account.first()
                val refs = account?.let { runCatching { communities.joined(it.key) }.getOrNull() }.orEmpty()
                val info = runCatching { communities.info(refs) }.getOrDefault(emptyMap())
                _state.update {
                    it.copy(joined = refs.mapNotNull(info::get), loading = false, canSign = account?.canSign == true)
                }
                val found = runCatching { communities.discover() }.getOrDefault(emptyList())
                _state.update { state -> state.copy(discover = found.filterNot { it.ref in refs }) }
            }
        }

        /** The typed address, if it's one; otherwise marks the field. */
        fun parsedAddress(): CommunityRef? {
            val ref = CommunityRef.parse(address.text.toString())
            _state.update { it.copy(invalidAddress = ref == null) }
            if (ref != null) address.clearText()
            return ref
        }
    }

data class CommunityState(
    val community: Community? = null,
    val posts: List<CommunityPost> = emptyList(),
    val profiles: Map<String, Profile> = emptyMap(),
    val loading: Boolean = true,
    val joined: Boolean = false,
    val canSign: Boolean = false,
    /** Show posts no moderator approved too. */
    val showAll: Boolean = false,
    val posting: Boolean = false,
    val problem: WriteMessage? = null,
    val me: String? = null,
) {
    /** Approved posts and the account's own, or every post when asked. */
    val shown: List<CommunityPost> get() = posts.filter { showAll || it.approved || it.author.hex == me }

    /** How many posts no moderator approved are hidden. */
    val hidden: Int get() = posts.size - shown.size
}

/** One community: its posts (approved ones unless asked), joining or leaving it, and posting to it. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = CommunityViewModel.Factory::class)
class CommunityViewModel
    @AssistedInject
    constructor(
        @Assisted("owner") owner: String,
        @Assisted("d") d: String,
        private val accounts: AccountStore,
        private val communities: Communities,
        repository: NostrRepository,
    ) : ViewModel() {
        private val ref = CommunityRef(owner, d)
        private val local = MutableStateFlow(CommunityState())
        val input = TextFieldState()

        val state: StateFlow<CommunityState> =
            combine(local, accounts.account) { state, account ->
                state.copy(canSign = account?.canSign == true, me = account?.key?.hex)
            }.flatMapLatest { state ->
                repository.profiles(state.posts.map { it.author.hex }.distinct()).map { state.copy(profiles = it) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CommunityState())

        init {
            viewModelScope.launch { load() }
        }

        private suspend fun load() {
            val community = runCatching { communities.info(listOf(ref))[ref] }.getOrNull()
            val me = accounts.account.first()?.key
            val joined = me?.let { runCatching { ref in communities.joined(it) }.getOrNull() } == true
            local.update { it.copy(community = community, joined = joined, loading = community != null) }
            community ?: return
            val posts = runCatching { communities.posts(community) }.getOrDefault(emptyList())
            local.update { it.copy(posts = posts, loading = false) }
        }

        fun toggleShowAll() {
            local.update { it.copy(showAll = !it.showAll) }
        }

        fun toggleJoined() {
            val joined = local.value.joined
            local.update { it.copy(joined = !joined) }
            viewModelScope.launch {
                val problem =
                    NoteInteractionsViewModel.writeAndReport(null) {
                        if (joined) communities.leave(ref) else communities.join(ref)
                    }
                if (problem != null && problem != WriteMessage.Queued) local.update { it.copy(joined = joined) }
                local.update { it.copy(problem = problem) }
            }
        }

        fun post() {
            val community = local.value.community ?: return
            val content = input.text.toString().trim()
            if (content.isEmpty() || local.value.posting) return
            local.update { it.copy(posting = true, problem = null) }
            viewModelScope.launch {
                val problem = NoteInteractionsViewModel.writeAndReport(null) { communities.post(community, content) }
                if (problem == null || problem == WriteMessage.Queued) {
                    input.clearText()
                    val posts = runCatching { communities.posts(community) }.getOrDefault(local.value.posts)
                    local.update { it.copy(posts = posts) }
                }
                local.update { it.copy(posting = false, problem = problem) }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("owner") owner: String,
                @Assisted("d") d: String,
            ): CommunityViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
