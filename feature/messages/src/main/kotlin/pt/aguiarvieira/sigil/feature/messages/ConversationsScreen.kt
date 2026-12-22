package pt.aguiarvieira.sigil.feature.messages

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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Badge
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import pt.aguiarvieira.sigil.core.ui.relativeTime

/** The Messages tab: conversations newest first, an inbox set-up prompt, and New message. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConversationsRoute(
    onOpenChat: (room: String) -> Unit,
    onNewChat: () -> Unit,
    onEditInbox: () -> Unit,
    onOpenGroups: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ConversationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.whileVisible() }
    }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = LocalSnackbar.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text =
                when (message) {
                    null -> R.string.messages_inbox_ready
                    WriteMessage.Queued -> R.string.messages_inbox_queued
                    else -> R.string.messages_inbox_failed
                }
            snackbar.showSnackbar(resources.getString(text))
        }
    }

    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.messages_title)) },
                subtitle = { Text(stringResource(R.string.messages_subtitle)) },
                actions = {
                    IconButton(onClick = onOpenGroups) {
                        Icon(Icons.Outlined.Groups, contentDescription = stringResource(R.string.groups_open))
                    }
                    if (state.canSign) {
                        IconButton(onClick = onEditInbox) {
                            Icon(Icons.Outlined.Inbox, contentDescription = stringResource(R.string.inbox_edit))
                        }
                    }
                },
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            if (state.canSign) {
                ExtendedFloatingActionButton(
                    onClick = onNewChat,
                    icon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                    text = { Text(stringResource(R.string.messages_new)) },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 96.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            notices(state, onSetUpInbox = viewModel::setUpInbox, onOpenWaiting = viewModel::openWaiting)
            if (state.conversations.isEmpty()) {
                item(key = "empty") { Empty(state.syncing) }
            }
            itemsIndexed(state.conversations, key = { _, item -> item.room }) { index, conversation ->
                ConversationItem(
                    conversation = conversation,
                    shape = segmentShape(index, state.conversations.size),
                    onClick = { onOpenChat(conversation.room) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

private fun LazyListScope.notices(
    state: ConversationsState,
    onSetUpInbox: () -> Unit,
    onOpenWaiting: () -> Unit,
) {
    if (!state.canSign) {
        item(key = "readonly") { Notice(stringResource(R.string.messages_read_only)) }
    }
    if (state.inboxMissing) {
        item(key = "inbox") {
            Notice(
                text = stringResource(R.string.messages_inbox_missing),
                action = stringResource(R.string.messages_inbox_set_up),
                busy = state.settingUpInbox,
                onAction = onSetUpInbox,
            )
        }
    }
    if (state.unopened > 0 && state.canSign) {
        item(key = "waiting") {
            Notice(
                text = pluralText(R.plurals.messages_waiting, state.unopened),
                action = stringResource(R.string.messages_open_waiting),
                onAction = onOpenWaiting,
            )
        }
    }
}

@Composable
private fun pluralText(
    id: Int,
    count: Int,
): String = LocalResources.current.getQuantityString(id, count, count)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Notice(
    text: String,
    action: String? = null,
    busy: Boolean = false,
    onAction: () -> Unit = {},
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (action != null) {
                FilledTonalButton(onClick = onAction, enabled = !busy, shapes = ButtonDefaults.shapes()) {
                    if (busy) SigilLoadingIndicator(Modifier.size(20.dp)) else Text(action)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Empty(syncing: Boolean) {
    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        if (syncing) {
            SigilLoadingIndicator(Modifier.size(64.dp))
        } else {
            Text(
                stringResource(R.string.messages_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ConversationItem(
    conversation: Conversation,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = conversation.people.firstOrNull()
    val unread = conversation.unread > 0
    val colors = MaterialTheme.colorScheme
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (first != null) SigilAvatar(first.key, name = first.name, picture = first.picture, size = 48.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title(conversation.people),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        relativeTime(conversation.createdAt),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (unread) colors.primary else colors.onSurfaceVariant,
                    )
                }
                val preview =
                    if (conversation.fromMe) {
                        stringResource(R.string.messages_you, conversation.preview)
                    } else {
                        conversation.preview
                    }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (unread) FontWeight.SemiBold else null,
                        color = if (unread) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (unread) {
                        Badge(Modifier.padding(start = 8.dp)) { Text(conversation.unread.toString()) }
                    }
                }
            }
        }
    }
}

/** A conversation's title: its people's names, or a short key for anyone without one. */
@Composable
internal fun title(people: List<Person>): String =
    people
        .joinToString(", ") { it.name ?: it.key.npub.take(NPUB_PREVIEW) + "…" }
        .ifEmpty { stringResource(R.string.messages_notes_to_self) }

private const val NPUB_PREVIEW = 12

/** Grouped-list corners: large at the group's ends, small between items. */
private fun segmentShape(
    index: Int,
    count: Int,
): RoundedCornerShape {
    val large = 24.dp
    val small = 6.dp
    val top = if (index == 0) large else small
    val bottom = if (index == count - 1) large else small
    return RoundedCornerShape(top, top, bottom, bottom)
}
