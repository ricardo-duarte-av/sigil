package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.data.live.LiveStream
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.StreamPlayer

/** Live streams from followed people, as a row of cards above the Following feed; nothing when none. */
@Composable
internal fun LiveStrip(
    onOpen: (LiveStream) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LiveStripViewModel = hiltViewModel(),
) {
    val live by viewModel.live.collectAsStateWithLifecycle()
    if (live.isEmpty()) return
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(live, key = { "${it.owner}:${it.d}" }) { stream ->
            ElevatedCard(onClick = { onOpen(stream) }, modifier = Modifier.width(LIVE_CARD_WIDTH)) {
                Box {
                    AsyncImage(
                        stream.image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(VIDEO_RATIO).background(Color.Black),
                    )
                    LiveBadge(Modifier.padding(8.dp))
                }
                Text(
                    stream.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun LiveBadge(modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.error, shape = MaterialTheme.shapes.small, modifier = modifier) {
        Text(
            stringResource(R.string.live_badge),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onError,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** A live stream: the player, its title and description, and who hosts it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveStreamRoute(
    owner: String,
    d: String,
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LiveStreamViewModel =
        hiltViewModel<LiveStreamViewModel, LiveStreamViewModel.Factory>(key = "$owner:$d") { it.create(owner, d) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.stream?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.communities_back))
                    }
                },
            )
        },
    ) { padding ->
        val stream = state.stream
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            when {
                state.loading -> {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        SigilLoadingIndicator(Modifier.size(56.dp))
                    }
                }

                stream == null -> {
                    Text(stringResource(R.string.live_not_found), Modifier.padding(24.dp))
                }

                else -> {
                    StreamArea(stream)
                    StreamDetails(stream, state.host?.name, state.host?.picture, onOpenProfile)
                }
            }
        }
    }
}

@Composable
private fun StreamArea(stream: LiveStream) {
    val url = stream.streaming
    Box(Modifier.fillMaxWidth().aspectRatio(VIDEO_RATIO).background(Color.Black), contentAlignment = Alignment.Center) {
        if (url != null && stream.status == LiveStream.Status.Live) {
            StreamPlayer(url, Modifier.fillMaxSize())
        } else {
            AsyncImage(stream.image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                Text(
                    stringResource(
                        if (stream.status ==
                            LiveStream.Status.Ended
                        ) {
                            R.string.live_ended
                        } else {
                            R.string.live_planned
                        }
                    ),
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun StreamDetails(
    stream: LiveStream,
    hostName: String?,
    hostPicture: String?,
    onOpenProfile: (PublicKey) -> Unit,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (stream.status == LiveStream.Status.Live) LiveBadge()
            stream.participants?.let {
                Text(
                    pluralStringResource(R.plurals.live_watching, it, it),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(stream.title, style = MaterialTheme.typography.titleLarge)
        stream.host?.let { host ->
            Row(
                Modifier.clip(MaterialTheme.shapes.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(onClick = { onOpenProfile(host) }) {
                    SigilAvatar(host, name = hostName, picture = hostPicture, size = 36.dp)
                }
                Text(hostName ?: host.shortNpub, style = MaterialTheme.typography.titleSmall)
            }
        }
        stream.summary?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
}

private const val VIDEO_RATIO = 16f / 9f
private val LIVE_CARD_WIDTH = 220.dp
