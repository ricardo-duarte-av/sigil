package pt.aguiarvieira.sigil.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.article.Article
import pt.aguiarvieira.sigil.core.data.article.Articles
import pt.aguiarvieira.sigil.core.data.lists.PeopleList
import pt.aguiarvieira.sigil.core.data.lists.PeopleLists
import javax.inject.Inject

/** What Home shows: people the account follows, the starter relays' Global, or a followed hashtag. */
sealed interface Feed {
    data object Following : Feed

    data object Global : Feed

    /** NIP-23 long-form articles by the people followed. */
    data object Reads : Feed

    data class Hashtag(
        val tag: String,
    ) : Feed

    /** One of the account's people lists (NIP-51 follow set), by its `d` tag. */
    data class People(
        val d: String,
    ) : Feed
}

data class HomeState(
    val feed: Feed = Feed.Following,
    /** The account's followed hashtags, each a chip of its own. */
    val hashtags: List<String> = emptyList(),
    /** The account's people lists, each a chip of its own. */
    val lists: List<PeopleList> = emptyList(),
    val notes: List<Note> = emptyList(),
    /** The Reads feed. */
    val articles: List<Article> = emptyList(),
    val refreshing: Boolean = false,
    /** True until the first refresh of this feed has finished, so empty means "nothing yet". */
    val loading: Boolean = true,
    /** The account follows nobody (as far as the relays said): Following can only be empty. */
    val followsNobody: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        private val repository: NostrRepository,
        private val refresh: NostrRefresh,
        private val articles: Articles,
        private val peopleLists: PeopleLists,
    ) : ViewModel() {
        private val account = accounts.account.map { it?.key }.distinctUntilChanged()
        private val feed = MutableStateFlow<Feed>(Feed.Following)
        private val limit = MutableStateFlow(PAGE)
        private val status = MutableStateFlow(Status())

        private data class Status(
            val refreshing: Boolean = false,
            val refreshed: Set<Feed> = emptySet(),
        )

        private val lists =
            account
                .flatMapLatest { peopleLists.lists(it) }
                .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

        private val notes =
            combine(account, feed, limit) { key, feed, limit -> Triple(key, feed, limit) }
                .flatMapLatest { (key, feed, limit) ->
                    when {
                        feed is Feed.People && key != null -> {
                            members(feed.d).flatMapLatest { repository.homeFeed(key, limit, members = it) }
                        }

                        feed is Feed.Hashtag -> {
                            repository.hashtagFeed(feed.tag, limit)
                        }

                        feed == Feed.Global -> {
                            repository.globalFeed(limit)
                        }

                        feed == Feed.Reads -> {
                            flowOf(emptyList())
                        }

                        key != null -> {
                            repository.homeFeed(key, limit)
                        }

                        else -> {
                            flowOf(emptyList())
                        }
                    }
                }.shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

        private val reads =
            combine(account, feed, limit) { key, feed, limit -> Triple(key, feed, limit) }
                .flatMapLatest { (key, feed, limit) ->
                    if (feed == Feed.Reads && key != null) articles.feed(key, limit) else flowOf(emptyList())
                }

        private val hashtags =
            repository.followedHashtags.shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

        private val followCount =
            account.flatMapLatest { key -> if (key == null) flowOf(0) else repository.follows(key).map { it.size } }

        val state: StateFlow<HomeState> =
            combine(feed, notes, status, followCount, hashtags) { feed, notes, status, follows, hashtags ->
                val refreshed = feed in status.refreshed
                HomeState(
                    feed = feed,
                    hashtags = hashtags,
                    notes = notes,
                    refreshing = status.refreshing,
                    loading = !refreshed,
                    followsNobody = feed == Feed.Following && refreshed && follows == 0,
                )
            }.combine(reads) { state, reads -> state.copy(articles = reads) }
                .combine(lists) { state, lists -> state.copy(lists = lists) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HomeState())

        init {
            refresh()
            // Live: new notes from followed authors while the app is open.
            viewModelScope.launch {
                account.filterNotNull().collectLatest { key ->
                    refresh.liveHome(key, sinceSeconds = System.currentTimeMillis() / MILLIS).collect {}
                }
            }
            // Live: new notes in the hashtag chip being looked at.
            viewModelScope.launch {
                feed.collectLatest { feed ->
                    if (feed is Feed.Hashtag) {
                        refresh.liveHashtag(feed.tag, sinceSeconds = System.currentTimeMillis() / MILLIS).collect {}
                    }
                }
            }
            // A hashtag unfollowed (here or in another client) takes its chip away: back to Following.
            viewModelScope.launch {
                hashtags.collect { tags ->
                    val current = feed.value
                    if (current is Feed.Hashtag && current.tag !in tags) select(Feed.Following)
                }
            }
            // So does a people list deleted.
            viewModelScope.launch {
                lists.collect { lists ->
                    val current = feed.value
                    if (current is Feed.People && lists.none { it.d == current.d }) select(Feed.Following)
                }
            }
            // Names and pictures for authors the cache doesn't know yet.
            viewModelScope.launch {
                notes
                    .map { list -> list.flatMap { listOfNotNull(it, it.reposted) }.filter { it.authorName == null } }
                    .map { list -> list.map { it.author.hex }.toSet() }
                    .distinctUntilChanged()
                    .debounce(PROFILE_DEBOUNCE_MS)
                    .collect { missing -> runCatching { refresh.syncMissingProfiles(missing) } }
            }
        }

        fun select(feed: Feed) {
            if (this.feed.value == feed) return
            this.feed.value = feed
            limit.value = PAGE
            if (feed !in status.value.refreshed) refresh()
        }

        fun refresh() {
            if (status.value.refreshing) return
            val target = feed.value
            status.update { it.copy(refreshing = true) }
            viewModelScope.launch {
                try {
                    when (target) {
                        Feed.Following -> {
                            account.first()?.let { key ->
                                refresh.syncAccount(key)
                                refresh.syncHome(key)
                            }
                        }

                        Feed.Global -> {
                            refresh.syncGlobal()
                        }

                        is Feed.Hashtag -> {
                            refresh.syncHashtag(target.tag)
                        }

                        Feed.Reads -> {
                            account.first()?.let { articles.syncFeed(it) }
                        }

                        is Feed.People -> {
                            account.first()?.let { refresh.syncHome(it, members = members(target.d).first()) }
                        }
                    }
                } finally {
                    status.update { it.copy(refreshing = false, refreshed = it.refreshed + target) }
                }
            }
        }

        private fun members(d: String) =
            lists.map { lists -> lists.firstOrNull { it.d == d }?.members.orEmpty() }.distinctUntilChanged()

        /** The list is near its end: show more of what the cache holds. */
        fun loadMore() {
            val shown = with(state.value) { if (feed == Feed.Reads) articles.size else notes.size }
            if (shown >= limit.value) limit.update { it + PAGE }
        }

        private companion object {
            const val PAGE = 60
            const val STOP_TIMEOUT_MS = 5_000L
            const val PROFILE_DEBOUNCE_MS = 600L
            const val MILLIS = 1000L
        }
    }
