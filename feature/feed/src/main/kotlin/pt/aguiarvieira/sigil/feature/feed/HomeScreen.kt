package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.lists.PeopleList
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.ArticleCard
import pt.aguiarvieira.sigil.core.ui.LocalOpenArticle
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.NoteInteractions
import pt.aguiarvieira.sigil.core.ui.rememberNoteInteractions

/**
 * Home: a flexible top bar with Following / Reads / Global tabs (swipe between them), the feed
 * with pull-to-refresh (the expressive loading indicator), and a floating toolbar whose FAB composes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeRoute(
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenRelays: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenCommunities: () -> Unit,
    onOpenFollowPacks: () -> Unit,
    onOpenLive: (owner: String, d: String) -> Unit,
    onCompose: () -> Unit,
    onWriteArticle: () -> Unit,
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeScreen(
        state = state,
        interactions = rememberNoteInteractions(onReply = onReply, onQuote = onQuote),
        liveStrip = { LiveStrip(onOpen = { onOpenLive(it.owner, it.d) }) },
        onSelect = viewModel::select,
        onRefresh = viewModel::refresh,
        onLoadMore = viewModel::loadMore,
        onOpenNote = onOpenNote,
        onOpenProfile = onOpenProfile,
        onOpenRelays = onOpenRelays,
        onOpenSearch = onOpenSearch,
        onOpenCommunities = onOpenCommunities,
        onFindPeople = onOpenFollowPacks,
        onCompose = onCompose,
        onWriteArticle = onWriteArticle,
        modifier = modifier,
    )
}

/**
 * Home as [state] has it: no view model, so previews and screenshot tests can draw it.
 * [liveStrip] heads the Following feed (the live streams, which load on their own).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    state: HomeState,
    interactions: NoteInteractions?,
    liveStrip: @Composable () -> Unit,
    onSelect: (Feed) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenRelays: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenCommunities: () -> Unit,
    onFindPeople: () -> Unit,
    onCompose: () -> Unit,
    onWriteArticle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val topBarScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var toolbarExpanded by rememberSaveable { mutableStateOf(true) }
    val listState = rememberLazyListState()
    // The effects below outlive one composition: they call whatever callbacks are current.
    val select by rememberUpdatedState(onSelect)
    val loadMore by rememberUpdatedState(onLoadMore)
    val openArticle = LocalOpenArticle.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = SWITCHER.indexOf(state.feed).coerceAtLeast(0)) { SWITCHER.size }
    // A swipe (or a tab) that settles on a page shows that feed; a list or hashtag chip keeps the page.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { select(SWITCHER[it]) }
    }

    val nearEnd by remember {
        derivedStateOf {
            val last =
                listState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - LOAD_MORE_AHEAD
        }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) loadMore() }

    Scaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            Column {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.feed_title)) },
                    subtitle = {
                        val list =
                            (state.feed as? Feed.People)?.let { feed -> state.lists.firstOrNull { it.d == feed.d } }
                        Text(list?.title ?: state.feed.label())
                    },
                    scrollBehavior = topBarScroll,
                )
                FeedTabs(
                    selected = SWITCHER.indexOf(state.feed),
                    onSelect = { page ->
                        // Back from a list or hashtag to the tab already under it: no swipe to wait for.
                        if (page == pager.currentPage) onSelect(SWITCHER[page])
                        scope.launch { pager.animateScrollToPage(page) }
                    },
                )
            }
        },
    ) { padding ->
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            beyondViewportPageCount = 0,
            key = { SWITCHER[it].toString() },
        ) { page ->
            // One feed is loaded at a time: the page being swiped in shows it once it settles.
            val shown = SWITCHER.indexOf(state.feed).let { it == page || (it < 0 && page == pager.currentPage) }
            if (!shown) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SigilLoadingIndicator(Modifier.size(56.dp))
                }
                return@HorizontalPager
            }
            FeedPage(
                state = state,
                listState = listState,
                onRefresh = onRefresh,
                onSelect = onSelect,
                liveStrip = liveStrip,
                onFindPeople = onFindPeople,
                bottomPadding = padding.calculateBottomPadding() + TOOLBAR_CLEARANCE,
                listModifier =
                    Modifier.floatingToolbarVerticalNestedScroll(
                        expanded = toolbarExpanded,
                        onExpand = { toolbarExpanded = true },
                        onCollapse = { toolbarExpanded = false },
                    ),
            ) {
                items(state.articles, key = { "article:${it.author.hex}:${it.d}" }, contentType = { "article" }) {
                    ArticleCard(it, onOpen = { openArticle(it.author, it.d) }, modifier = Modifier.animateItem())
                }
                items(state.notes, key = { it.id }, contentType = { if (it.isRepost) "repost" else "note" }) { note ->
                    NoteCard(
                        note = note,
                        onOpenNote = onOpenNote,
                        onOpenProfile = onOpenProfile,
                        interactions = interactions,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            HorizontalFloatingToolbar(
                expanded = toolbarExpanded,
                floatingActionButton = {
                    FloatingToolbarDefaults.VibrantFloatingActionButton(
                        // On Reads the button writes an article; elsewhere, a note.
                        onClick = if (state.feed == Feed.Reads) onWriteArticle else onCompose,
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_compose))
                    }
                },
                colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                modifier =
                    Modifier
                        // Bottom-end, like a FAB: collapsed, the toolbar leaves just the FAB in its usual place.
                        .align(Alignment.BottomEnd)
                        .padding(bottom = padding.calculateBottomPadding(), end = 16.dp)
                        .offset(y = -FloatingToolbarDefaults.ScreenOffset),
            ) {
                IconButton(onClick = onOpenSearch) {
                    Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.action_search))
                }
                IconButton(onClick = onOpenCommunities) {
                    Icon(Icons.Outlined.Forum, contentDescription = stringResource(R.string.action_communities))
                }
                IconButton(onClick = onOpenRelays) {
                    Icon(Icons.Outlined.Hub, contentDescription = stringResource(R.string.action_relays))
                }
            }
        }
    }
}

@Composable
private fun Feed.label(): String =
    when (this) {
        Feed.Following -> stringResource(R.string.feed_following)
        Feed.Global -> stringResource(R.string.feed_global)
        Feed.Reads -> stringResource(R.string.feed_reads)
        is Feed.Hashtag -> "#$tag"
        is Feed.People -> stringResource(R.string.feed_list)
    }

private val SWITCHER = listOf(Feed.Following, Feed.Reads, Feed.Global)

/** One feed: pull to refresh, the list and hashtag chips, then [content] (the notes or articles). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeedPage(
    state: HomeState,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onSelect: (Feed) -> Unit,
    liveStrip: @Composable () -> Unit,
    onFindPeople: () -> Unit,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    listModifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = pullState,
                isRefreshing = state.refreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = listModifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.feed == Feed.Following) {
                item(key = "live") { liveStrip() }
            }
            if (state.hashtags.isNotEmpty() || state.lists.isNotEmpty()) {
                item(key = "hashtags") { FeedChips(state.lists, state.hashtags, state.feed, onSelect) }
            }
            val empty = if (state.feed == Feed.Reads) state.articles.isEmpty() else state.notes.isEmpty()
            if (empty) {
                item(
                    key = "empty"
                ) { EmptyFeed(state, onShowGlobal = { onSelect(Feed.Global) }, onFindPeople = onFindPeople) }
            }
            content()
        }
    }
}

/**
 * Following / Reads / Global as primary tabs. While a list or hashtag chip is the feed shown, no
 * tab is marked.
 */
@Composable
private fun FeedTabs(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    PrimaryTabRow(
        selectedTabIndex = selected.coerceAtLeast(0),
        modifier = modifier,
        indicator = {
            if (selected >= 0) {
                TabRowDefaults.PrimaryIndicator(
                    Modifier.tabIndicatorOffset(selected, matchContentSize = true),
                    width = Dp.Unspecified,
                )
            }
        },
    ) {
        SWITCHER.forEachIndexed { index, feed ->
            Tab(
                selected = index == selected,
                onClick = { onSelect(index) },
                text = { Text(feed.label(), maxLines = 1) },
            )
        }
    }
}

/** One chip per people list, then per followed hashtag, below the switcher; the selected one is the feed shown. */
@Composable
private fun FeedChips(
    lists: List<PeopleList>,
    hashtags: List<String>,
    selected: Feed,
    onSelect: (Feed) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chips = lists.map { Feed.People(it.d) to it.title } + hashtags.map { Feed.Hashtag(it) to "#$it" }
    LazyRow(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(chips, key = { it.first.toString() }) { (feed, label) ->
            val checked = selected == feed
            FilterChip(
                selected = checked,
                onClick = { onSelect(feed) },
                label = { Text(label) },
                leadingIcon =
                    if (checked) {
                        { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyFeed(
    state: HomeState,
    onShowGlobal: () -> Unit,
    onFindPeople: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        if (state.followsNobody) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    stringResource(R.string.feed_follows_nobody_title),
                    style = MaterialTheme.typography.titleLargeEmphasized
                )
                Text(
                    stringResource(R.string.feed_follows_nobody),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = onFindPeople, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.feed_find_people))
                }
                FilledTonalButton(onClick = onShowGlobal, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.feed_explore_global))
                }
            }
        } else if (state.loading) {
            SigilLoadingIndicator(Modifier.size(64.dp))
        } else {
            val message =
                when (val feed = state.feed) {
                    Feed.Following -> stringResource(R.string.feed_empty_following)
                    Feed.Global -> stringResource(R.string.feed_empty_global)
                    Feed.Reads -> stringResource(R.string.feed_empty_reads)
                    is Feed.Hashtag -> stringResource(R.string.hashtag_empty, feed.tag)
                    is Feed.People -> stringResource(R.string.feed_empty_list)
                }
            Text(
                message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private const val LOAD_MORE_AHEAD = 10
private val TOOLBAR_CLEARANCE = 96.dp
