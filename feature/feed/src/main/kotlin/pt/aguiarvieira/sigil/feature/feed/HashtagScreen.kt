package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import pt.aguiarvieira.sigil.core.ui.rememberNoteInteractions

/** A hashtag's notes, live, with a Follow toggle that adds it to the account's interests list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HashtagRoute(
    tag: String,
    onBack: () -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HashtagViewModel =
        hiltViewModel<HashtagViewModel, HashtagViewModel.Factory>(key = tag) { it.create(tag) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val topBarScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    val pullState = rememberPullToRefreshState()
    val interactions = rememberNoteInteractions(onReply = onReply, onQuote = onQuote)
    val snackbar = LocalSnackbar.current
    val followed = stringResource(R.string.hashtag_followed, state.tag)
    val readOnly = stringResource(R.string.hashtag_read_only)
    val queued = stringResource(R.string.hashtag_queued)
    val failed = stringResource(R.string.hashtag_failed)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text =
                when (message) {
                    WriteMessage.Followed -> followed
                    WriteMessage.ReadOnly -> readOnly
                    WriteMessage.Queued -> queued
                    WriteMessage.Failed -> failed
                    else -> null
                }
            text?.let { snackbar.showSnackbar(it) }
        }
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
    LaunchedEffect(nearEnd) { if (nearEnd) viewModel.loadMore() }

    Scaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("#" + state.tag) },
                subtitle = { Text(stringResource(R.string.hashtag_subtitle)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    FollowToggle(
                        followed = state.followed,
                        enabled = !state.followBusy,
                        onToggle = viewModel::toggleFollow,
                        modifier = Modifier.padding(end = 8.dp),
                    )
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
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 8.dp,
                        bottom =
                            padding.calculateBottomPadding() + 24.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.notes.isEmpty()) {
                    item(key = "empty") { EmptyHashtag(state) }
                }
                items(state.notes, key = { it.id }) { note ->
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
    }
}

/** Follow / Following: an expressive toggle button that morphs to round when checked. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FollowToggle(
    followed: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ToggleButton(
        checked = followed,
        onCheckedChange = { onToggle() },
        enabled = enabled,
        modifier = modifier,
        icon = {
            Icon(
                if (followed) Icons.Filled.Check else Icons.Outlined.Add,
                contentDescription = null,
                modifier = Modifier.size(ToggleButtonDefaults.IconSize),
            )
        },
    ) {
        Text(stringResource(if (followed) R.string.hashtag_following else R.string.hashtag_follow))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyHashtag(
    state: HashtagState,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        if (state.loading) {
            SigilLoadingIndicator(Modifier.size(64.dp))
        } else {
            Text(
                stringResource(R.string.hashtag_empty, state.tag),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private const val LOAD_MORE_AHEAD = 10
