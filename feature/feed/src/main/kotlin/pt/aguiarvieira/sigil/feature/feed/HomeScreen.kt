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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.lists.PeopleList
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.ArticleCard
import pt.aguiarvieira.sigil.core.ui.LocalOpenArticle
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.rememberNoteInteractions

/**
 * Home: a flexible top bar, the Following/Global switch, the feed with pull-to-refresh (the
 * expressive loading indicator), and a floating toolbar whose FAB composes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeRoute(
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenRelays: () -> Unit,
    onOpenSearch: () -> Unit,
    onCompose: () -> Unit,
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val topBarScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var toolbarExpanded by rememberSaveable { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val pullState = rememberPullToRefreshState()
    val interactions = rememberNoteInteractions(onReply = onReply, onQuote = onQuote)
    val openArticle = LocalOpenArticle.current

    val nearEnd by remember {
        derivedStateOf {
            val last =
                listState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - LOAD_MORE_AHEAD
        }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) viewModel.loadMore() }

    Scaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.feed_title)) },
                subtitle = {
                    val list = (state.feed as? Feed.People)?.let { feed -> state.lists.firstOrNull { it.d == feed.d } }
                    Text(list?.title ?: state.feed.label())
                },
                scrollBehavior = topBarScroll,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            state = pullState,
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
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
                modifier =
                    Modifier
                        .fillMaxSize()
                        .floatingToolbarVerticalNestedScroll(
                            expanded = toolbarExpanded,
                            onExpand = { toolbarExpanded = true },
                            onCollapse = { toolbarExpanded = false },
                        ),
                contentPadding =
                    PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        bottom = padding.calculateBottomPadding() + TOOLBAR_CLEARANCE,
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "switcher") {
                    FeedSwitcher(state.feed, viewModel::select, Modifier.padding(vertical = 4.dp))
                }
                if (state.hashtags.isNotEmpty() || state.lists.isNotEmpty()) {
                    item(key = "hashtags") { FeedChips(state.lists, state.hashtags, state.feed, viewModel::select) }
                }
                val empty = if (state.feed == Feed.Reads) state.articles.isEmpty() else state.notes.isEmpty()
                if (empty) {
                    item(key = "empty") { EmptyFeed(state, onShowGlobal = { viewModel.select(Feed.Global) }) }
                }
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
                    FloatingToolbarDefaults.VibrantFloatingActionButton(onClick = onCompose) {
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

/** Following / Reads / Global as a connected button group: the checked one takes the round shape. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeedSwitcher(
    selected: Feed,
    onSelect: (Feed) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        SWITCHER.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes =
                    when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        SWITCHER.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
            ) {
                Text(option.label())
            }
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
