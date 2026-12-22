package pt.aguiarvieira.sigil.feature.messages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import pt.aguiarvieira.sigil.core.data.dm.Nip17
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.ReactionSheet
import pt.aguiarvieira.sigil.core.ui.relativeTime
import java.io.File

/** One conversation: bubbles bottom-up, newest at the bottom, and a composer. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatRoute(
    room: String,
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ChatViewModel =
        hiltViewModel<ChatViewModel, ChatViewModel.Factory>(key = room) { it.create(room) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.whileVisible() }
    }
    val snackbar = LocalSnackbar.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.problems.collect { problem ->
            val text =
                when (problem) {
                    SendProblem.ReadOnly -> R.string.messages_read_only
                    SendProblem.Nowhere -> R.string.chat_nowhere
                    SendProblem.Queued -> R.string.chat_queued
                    SendProblem.Failed -> R.string.chat_failed
                }
            snackbar.showSnackbar(resources.getString(text))
        }
    }

    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let(viewModel::sendFile)
        }
    var reactingTo by remember { mutableStateOf<ChatMessage?>(null) }
    reactingTo?.let { message ->
        ReactionSheet(
            onDismiss = { reactingTo = null },
            onPick = {
                reactingTo = null
                viewModel.react(message, it.content)
            },
            loadCustom = { emptyList() },
        )
    }
    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { ChatTitle(state.people, onOpenProfile) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        bottomBar = {
            if (state.canSign) {
                Composer(
                    viewModel.input,
                    state.sending,
                    onSend = viewModel::send,
                    onAttach = {
                        pick.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            reverseLayout = true,
            contentPadding =
                PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 8.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(state.messages, key = { _, message -> message.id }) { index, message ->
                // Reversed: the item before this one in the list is the message after it in time.
                val newer = state.messages.getOrNull(index - 1)
                val older = state.messages.getOrNull(index + 1)
                Bubble(
                    message = message,
                    firstOfRun = older?.sender != message.sender,
                    lastOfRun = newer?.sender != message.sender,
                    open = viewModel::open,
                    onReact = { if (state.canSign) reactingTo = message },
                    modifier = Modifier.animateItem(),
                )
            }
            item(key = "notice") { DeliveryNotice(state) }
        }
    }
}

@Composable
private fun ChatTitle(
    people: List<Person>,
    onOpenProfile: (PublicKey) -> Unit,
) {
    val first = people.firstOrNull()
    Row(
        Modifier.clickable(enabled = first != null) { first?.let { onOpenProfile(it.key) } },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (first != null) SigilAvatar(first.key, name = first.name, picture = first.picture, size = 36.dp)
        Text(title(people), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DeliveryNotice(state: ChatState) {
    val text =
        when {
            !state.canSign -> stringResource(R.string.messages_read_only)
            state.unreachable -> stringResource(R.string.chat_unreachable)
            state.noInbox.isNotEmpty() -> stringResource(R.string.chat_no_inbox, title(state.noInbox))
            else -> stringResource(R.string.chat_private)
        }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun Bubble(
    message: ChatMessage,
    firstOfRun: Boolean,
    lastOfRun: Boolean,
    open: suspend (ChatMessage) -> File?,
    onReact: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val large = 20.dp
    val small = 6.dp
    // Runs of one sender's messages hug each other on the sender's side.
    val shape =
        if (message.mine) {
            RoundedCornerShape(large, if (firstOfRun) large else small, if (lastOfRun) large else small, large)
        } else {
            RoundedCornerShape(if (firstOfRun) large else small, large, large, if (lastOfRun) large else small)
        }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(top = if (firstOfRun) 8.dp else 0.dp),
        horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = if (message.mine) colors.primaryContainer else colors.surfaceContainerHigh,
            contentColor = if (message.mine) colors.onPrimaryContainer else colors.onSurface,
            shape = shape,
            modifier =
                Modifier
                    .widthIn(max = 320.dp)
                    .clip(shape)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = onReact,
                        onLongClickLabel = stringResource(R.string.chat_react)
                    ),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (message.kind == Nip17.KIND_FILE) {
                    AttachmentView(message, open)
                } else {
                    Text(message.content, style = MaterialTheme.typography.bodyLarge)
                }
                if (lastOfRun) {
                    Text(
                        relativeTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(if (message.mine) Alignment.End else Alignment.Start),
                    )
                }
            }
        }
        MessageReactions(message, Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Composer(
    input: TextFieldState,
    sending: Boolean,
    onSend: () -> Unit,
    onAttach: (() -> Unit)? = null,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onAttach != null) {
                IconButton(onClick = onAttach, enabled = !sending) {
                    Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = stringResource(R.string.chat_attach))
                }
            }
            OutlinedTextField(
                state = input,
                placeholder = { Text(stringResource(R.string.chat_placeholder)) },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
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
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.chat_send))
                }
            }
        }
    }
}
