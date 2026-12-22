package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.feeds.FeedProvider
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.rememberNoteInteractions

/** Custom feeds (NIP-90 services) to pick from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomFeedsRoute(
    onBack: () -> Unit,
    onOpen: (FeedProvider) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CustomFeedsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feeds_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.communities_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 24.dp),
        ) {
            item(key = "intro") { Hint(stringResource(R.string.feeds_intro)) }
            when {
                state.loading -> item(key = "loading") { Centered { SigilLoadingIndicator(Modifier.size(56.dp)) } }
                state.providers.isEmpty() -> item(key = "none") { Hint(stringResource(R.string.feeds_none)) }
                else -> items(state.providers, key = { "${it.key.hex}:${it.d}" }) { Provider(it, onOpen) }
            }
        }
    }
}

@Composable
private fun Provider(
    provider: FeedProvider,
    onOpen: (FeedProvider) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(provider) }.padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            provider.picture,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(48.dp).clip(CircleShape),
        )
        Column(Modifier.weight(1f)) {
            Text(
                provider.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            provider.about?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (provider.personalized) {
            AssistChip(onClick = {
                onOpen(provider)
            }, label = { Text(stringResource(R.string.feeds_personal)) })
        }
    }
}

/** One custom feed: the notes its service picked, in its order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomFeedRoute(
    providerKey: String,
    d: String,
    onBack: () -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CustomFeedViewModel =
        hiltViewModel<CustomFeedViewModel, CustomFeedViewModel.Factory>(
            key = "$providerKey:$d"
        ) { it.create(providerKey, d) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val interactions = rememberNoteInteractions(onReply = onReply, onQuote = onQuote)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.provider?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.communities_back))
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::load, enabled = state.status != FeedStatus.Asking) {
                        Icon(Icons.Outlined.Refresh, stringResource(R.string.feeds_refresh))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding(),
                    bottom = 24.dp
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.notes.isEmpty() || state.status != FeedStatus.Ready) {
                item(key = "status") { FeedStatusView(state.status, empty = state.notes.isEmpty()) }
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

@Composable
private fun FeedStatusView(
    status: FeedStatus,
    empty: Boolean,
) {
    when (status) {
        FeedStatus.Asking -> {
            Centered {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SigilLoadingIndicator(Modifier.size(56.dp))
                    Text(stringResource(R.string.feeds_asking), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        FeedStatus.Ready -> {
            if (empty) Hint(stringResource(R.string.feeds_empty))
        }

        FeedStatus.ReadOnly -> {
            Hint(stringResource(R.string.feeds_read_only))
        }

        FeedStatus.PaymentRequired -> {
            Hint(stringResource(R.string.feeds_payment))
        }

        FeedStatus.NoAnswer -> {
            Hint(stringResource(R.string.feeds_no_answer))
        }

        is FeedStatus.Failed -> {
            Hint(
                status.reason?.let { stringResource(R.string.feeds_failed_reason, it) }
                    ?: stringResource(R.string.feeds_failed)
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { content() }
}
