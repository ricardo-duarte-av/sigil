package pt.aguiarvieira.sigil.feature.compose

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/**
 * Writing a note: new, a reply to [replyTo], or a quote of [quote]. Once sent it closes through
 * [onDone] with what to tell the user, for the caller to show after this screen is gone.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ComposeRoute(
    replyTo: String?,
    quote: String?,
    quoteAuthor: String?,
    onDone: (message: String?) -> Unit,
    modifier: Modifier = Modifier,
    sharedText: String? = null,
    sharedMedia: List<String> = emptyList(),
    viewModel: ComposeViewModel =
        hiltViewModel<ComposeViewModel, ComposeViewModel.Factory>(key = "$replyTo/$quote/${sharedMedia.hashCode()}") {
            it.create(replyTo, quote, quoteAuthor, sharedText, sharedMedia)
        },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val focus = remember { FocusRequester() }
    val messages =
        mapOf(
            WriteMessage.ReadOnly to stringResource(R.string.compose_read_only),
            WriteMessage.Queued to stringResource(R.string.compose_queued),
            WriteMessage.Failed to stringResource(R.string.compose_failed),
            WriteMessage.Reposted to "",
            WriteMessage.Muted to "",
            WriteMessage.Followed to "",
            WriteMessage.Deleted to "",
        )
    val resources = LocalResources.current
    val close by rememberUpdatedState(onDone)

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(result) {
        when (val done = result) {
            null -> {}

            is ComposeResult.Sent -> {
                val outcome = done.outcome
                close(
                    if (outcome.queued) {
                        messages.getValue(WriteMessage.Queued)
                    } else {
                        resources.getString(R.string.compose_posted, outcome.accepted, outcome.tried)
                    },
                )
            }

            is ComposeResult.NotSent -> {
                viewModel.result.value = null
                snackbar.showSnackbar(messages.getValue(done.message))
            }
        }
    }

    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
            viewModel.attach(uris)
        }
    Scaffold(
        modifier = modifier.imePadding(),
        bottomBar = {
            if (state.canWrite) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Attachments(
                        state.attachments,
                        onRetry = viewModel::retry,
                        onRemove = viewModel::remove,
                        onDescribe = viewModel::describe,
                    )
                    Tools(
                        poll = viewModel.pollOptions.isNotEmpty(),
                        canPoll = replyTo == null,
                        onPickMedia = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                        },
                        onTogglePoll = viewModel::togglePoll,
                        draft = viewModel.draftRestored,
                        onDiscardDraft = viewModel::discardDraft,
                    )
                }
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            when {
                                replyTo != null -> R.string.compose_reply
                                quote != null -> R.string.compose_quote
                                else -> R.string.compose_new
                            },
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onDone(null) }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.compose_close))
                    }
                },
                actions = {
                    Button(
                        onClick = viewModel::post,
                        enabled = state.canWrite && !state.sending && !state.uploading && viewModel.hasContent,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        AnimatedContent(state.sending, label = "post") { sending ->
                            if (sending) {
                                SigilLoadingIndicator(Modifier.size(LOADING_SIZE), color = LocalContentColor.current)
                            } else {
                                Text(stringResource(R.string.compose_post))
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.replyingTo?.let { parent ->
                NoteCard(note = parent, onOpenNote = { _, _ -> }, onOpenProfile = {})
            }
            if (!state.canWrite) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.compose_read_only), Modifier.padding(16.dp))
                }
            }
            TextField(
                state = viewModel.text,
                placeholder = { Text(stringResource(R.string.compose_hint)) },
                textStyle = MaterialTheme.typography.bodyLarge,
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            if (viewModel.pollOptions.isNotEmpty()) {
                PollEditor(
                    options = viewModel.pollOptions,
                    multiple = viewModel.pollMultiple,
                    onMultiple = { viewModel.pollMultiple = it },
                    onAdd = viewModel::addPollOption,
                    onRemove = viewModel::removePollOption,
                )
            }
        }
    }
}

/** Add media; make the note a poll (new notes only). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Tools(
    poll: Boolean,
    canPoll: Boolean,
    onPickMedia: () -> Unit,
    onTogglePoll: () -> Unit,
    draft: Boolean,
    onDiscardDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(onClick = onPickMedia, shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.compose_add_media))
        }
        if (canPoll) {
            FilledTonalIconToggleButton(
                checked = poll,
                onCheckedChange = { onTogglePoll() },
                shapes = IconButtonDefaults.toggleableShapes(),
            ) {
                Icon(Icons.Outlined.Poll, stringResource(R.string.compose_poll))
            }
        }
        if (draft) {
            TextButton(onClick = onDiscardDraft) { Text(stringResource(R.string.compose_discard_draft)) }
        }
    }
}

/** A poll's choices (two to ten), and whether more than one can be picked. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PollEditor(
    options: List<TextFieldState>,
    multiple: Boolean,
    onMultiple: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, option ->
            OutlinedTextField(
                state = option,
                label = { Text(stringResource(R.string.compose_poll_option, index + 1)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                trailingIcon =
                    if (options.size > 2) {
                        {
                            IconButton(onClick = { onRemove(index) }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.compose_remove))
                            }
                        }
                    } else {
                        null
                    },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onAdd, enabled = options.size < MAX_OPTIONS) {
                Text(stringResource(R.string.compose_poll_add))
            }
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.compose_poll_multiple), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = multiple, onCheckedChange = onMultiple, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** Picked media with their upload state: a spinner, a retry on failure, and remove. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Attachments(
    attachments: List<Attachment>,
    onRetry: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onDescribe: (Long, String) -> Unit,
) {
    if (attachments.isEmpty()) return
    var describing by remember { mutableStateOf<Attachment?>(null) }
    describing?.let { attachment ->
        AltTextDialog(
            initial = attachment.alt,
            onDismiss = { describing = null },
            onSave = { alt ->
                onDescribe(attachment.id, alt)
                describing = null
            },
        )
    }
    Column {
        val failure = attachments.firstNotNullOfOrNull { it.failure }
        if (failure != null) {
            Text(
                if (failure.isEmpty()) {
                    stringResource(R.string.compose_read_only)
                } else {
                    stringResource(R.string.compose_upload_failed, failure)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 3,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            items(attachments, key = { it.id }) { attachment ->
                Box(
                    Modifier
                        .size(THUMB_SIZE)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = attachment.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                    when {
                        attachment.uploading -> {
                            SigilLoadingIndicator(Modifier.size(LOADING_SIZE))
                        }

                        attachment.failure != null -> {
                            FilledTonalIconButton(onClick = { onRetry(attachment.id) }) {
                                Icon(Icons.Filled.Refresh, stringResource(R.string.compose_retry))
                            }
                        }
                    }
                    AltBadge(
                        described = attachment.alt.isNotEmpty(),
                        onClick = { describing = attachment },
                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                    )
                    if (!attachment.uploading) {
                        FilledTonalIconButton(
                            onClick = { onRemove(attachment.id) },
                            modifier = Modifier.align(Alignment.TopEnd).size(REMOVE_SIZE),
                        ) {
                            Icon(Icons.Filled.Close, stringResource(R.string.compose_remove), Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

/** "ALT" on a thumbnail: filled once the picture has a description. */
@Composable
private fun AltBadge(
    described: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(if (described) R.string.compose_alt_edit else R.string.compose_alt_add)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraSmall,
        color = if (described) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (described) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.semantics { contentDescription = label },
    ) {
        Text(
            stringResource(R.string.compose_alt),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun AltTextDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val text = rememberTextFieldState(initial)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.compose_alt_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.compose_alt_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    state = text,
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = ALT_LINES),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.text.toString()) }) { Text(stringResource(R.string.compose_alt_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.compose_alt_cancel)) } },
    )
}

private const val ALT_LINES = 6
private val LOADING_SIZE = 24.dp
private val THUMB_SIZE = 72.dp
private val REMOVE_SIZE = 28.dp
private const val MAX_PICK = 8

private const val MAX_OPTIONS = 10
