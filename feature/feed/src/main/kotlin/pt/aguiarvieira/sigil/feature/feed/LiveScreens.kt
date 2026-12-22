package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.live.LiveChatItem
import pt.aguiarvieira.sigil.core.data.live.LiveStream
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalOpenZap
import pt.aguiarvieira.sigil.core.ui.StreamPlayer
import pt.aguiarvieira.sigil.core.ui.ZapTarget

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
    val chat by viewModel.chatState.collectAsStateWithLifecycle()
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
        bottomBar = {
            if (state.stream != null) {
                ChatComposer(viewModel.draft, chat.sending, chat.sendFailed, viewModel::send)
            }
        },
    ) { padding ->
        val stream = state.stream
        Column(Modifier.fillMaxSize().padding(padding)) {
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
                    StreamChat(stream, state.host, chat, onOpenProfile, Modifier.weight(1f))
                }
            }
        }
    }
}

/** The stream's details, then its chat and zaps, newest at the bottom. */
@Composable
private fun StreamChat(
    stream: LiveStream,
    host: Profile?,
    chat: LiveChatState,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    LaunchedEffect(chat.items.size) {
        if (chat.items.isNotEmpty()) list.animateScrollToItem(chat.items.size)
    }
    LazyColumn(modifier.fillMaxWidth(), state = list) {
        item(key = "details") { StreamDetails(stream, host?.name, host?.picture, onOpenProfile) }
        if (chat.items.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.live_chat_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(chat.items, key = { it.id }) { item ->
            ChatLine(item, item.author?.hex?.let(chat.profiles::get), onOpenProfile)
        }
    }
}

@Composable
private fun ChatLine(
    item: LiveChatItem,
    author: Profile?,
    onOpenProfile: (PublicKey) -> Unit,
) {
    val name = author?.name ?: item.author?.shortNpub ?: stringResource(R.string.live_anonymous)
    val zap = item.msats
    val background = if (zap != null) MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(background)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val key = item.author
        if (key != null) {
            SigilAvatar(
                key,
                name = author?.name,
                picture = author?.picture,
                size = 28.dp,
                modifier = Modifier.clip(CircleShape).clickable { onOpenProfile(key) },
            )
        } else {
            Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f)) {
            val sats = zap?.let { (it / MSATS_PER_SAT).toInt() }
            Text(
                if (sats != null) pluralStringResource(R.plurals.live_zapped, sats, name, sats) else name,
                style = MaterialTheme.typography.labelLarge,
                color =
                    if (zap !=
                        null
                    ) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
            )
            if (item.content.isNotBlank()) Text(item.content, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ChatComposer(
    input: TextFieldState,
    sending: Boolean,
    failed: Boolean,
    onSend: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                state = input,
                placeholder = { Text(stringResource(R.string.live_chat_placeholder)) },
                supportingText = if (failed) ({ Text(stringResource(R.string.live_chat_failed)) }) else null,
                isError = failed,
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.weight(1f),
            )
            FilledIconButton(
                onClick = onSend,
                enabled = !sending && input.text.isNotBlank(),
                shapes = IconButtonDefaults.shapes(),
            ) {
                if (sending) {
                    SigilLoadingIndicator(Modifier.size(24.dp))
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.live_chat_send))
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
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(onClick = { onOpenProfile(host) }) {
                    SigilAvatar(host, name = hostName, picture = hostPicture, size = 36.dp)
                }
                Text(
                    hostName ?: host.shortNpub,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                val openZap = LocalOpenZap.current
                FilledTonalButton(
                    onClick = { openZap(ZapTarget(host, eventAddress = stream.address)) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.live_zap), Modifier.padding(start = 6.dp))
                }
            }
        }
        stream.summary?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
}

private const val VIDEO_RATIO = 16f / 9f
private const val MSATS_PER_SAT = 1000L
private val LIVE_CARD_WIDTH = 220.dp
