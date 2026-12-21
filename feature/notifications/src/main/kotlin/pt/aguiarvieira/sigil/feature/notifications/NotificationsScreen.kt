package pt.aguiarvieira.sigil.feature.notifications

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.background.BackgroundRun
import pt.aguiarvieira.sigil.core.data.background.QuietReason
import pt.aguiarvieira.sigil.core.data.notifications.Notification
import pt.aguiarvieira.sigil.core.data.notifications.NotificationKind
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.relativeTime

/** Replies and mentions, and reactions and reposts gathered per note. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NotificationsRoute(
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NotificationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pull = rememberPullToRefreshState()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.notifications_title)) },
                subtitle = { Text(backgroundLine(state.background)) },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            state = pull,
            modifier = Modifier.padding(top = padding.calculateTopPadding()),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pull,
                    isRefreshing = state.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, padding.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.groups.isEmpty()) {
                    item(key = "empty") { Empty(state.loading) }
                }
                items(state.groups, key = { it.key }) { group ->
                    GroupItem(
                        group = group,
                        onOpen = { group.latest.noteId?.let { onOpenNote(it, null) } },
                        onOpenProfile = onOpenProfile,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Empty(loading: Boolean) {
    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        if (loading) {
            LoadingIndicator(Modifier.size(64.dp))
        } else {
            Text(
                stringResource(R.string.notifications_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun GroupItem(
    group: NotificationGroup,
    onOpen: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (group.new) colors.secondaryContainer else colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.clickable(onClick = onOpen).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            KindBadge(group)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                    group.items.distinctBy { it.actor }.take(AVATARS).forEach { item ->
                        SigilAvatar(
                            item.actor,
                            name = item.actorName,
                            picture = item.actorPicture,
                            size = 32.dp,
                            modifier = Modifier.clickable { onOpenProfile(item.actor) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        headline(group),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        relativeTime(group.latest.createdAt),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                val body = if (group.kind == NotificationKind.Reply) group.latest.content else group.latest.noteContent
                if (!body.isNullOrBlank()) {
                    Text(
                        body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (group.kind == NotificationKind.Reply) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = if (group.kind == NotificationKind.Reply) REPLY_LINES else NOTE_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun KindBadge(group: NotificationGroup) {
    val emoji = group.latest.content.takeIf { group.kind == NotificationKind.Reaction && isEmojiReaction(it) }
    if (emoji != null) {
        Text(emoji, style = MaterialTheme.typography.titleLarge, modifier = Modifier.size(28.dp))
        return
    }
    val (icon: ImageVector, tint) =
        when (group.kind) {
            NotificationKind.Reply -> Icons.AutoMirrored.Outlined.Reply to MaterialTheme.colorScheme.primary
            NotificationKind.Repost -> Icons.Filled.Repeat to MaterialTheme.colorScheme.tertiary
            NotificationKind.Reaction -> Icons.Filled.Favorite to MaterialTheme.colorScheme.error
        }
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
}

@Composable
private fun headline(group: NotificationGroup): String {
    val first = group.latest.displayName()
    val others = group.items.distinctBy { it.actor }.size - 1
    return when (group.kind) {
        NotificationKind.Reply -> {
            stringResource(R.string.notifications_replied, first)
        }

        NotificationKind.Reaction -> {
            if (others == 0) {
                stringResource(R.string.notifications_reacted, first)
            } else {
                pluralStringResource(R.plurals.notifications_reacted_many, others, first, others)
            }
        }

        NotificationKind.Repost -> {
            if (others == 0) {
                stringResource(R.string.notifications_reposted, first)
            } else {
                pluralStringResource(R.plurals.notifications_reposted_many, others, first, others)
            }
        }
    }
}

/** A custom emoji reaction shows itself; "+" (or empty, or something long) is a like. */
private fun isEmojiReaction(content: String): Boolean =
    content.isNotBlank() && content != "+" && content.length <= EMOJI_MAX

/** "Checked in the background 4m ago", plus why it stayed quiet when that's worth knowing. */
@Composable
private fun backgroundLine(run: BackgroundRun?): String {
    if (run == null) return stringResource(R.string.background_never)
    val checked = stringResource(R.string.background_checked, relativeTime(run.at))
    val reason =
        when (run.quiet) {
            QuietReason.NotificationsOff -> R.string.background_notifications_off
            QuietReason.FirstRun -> R.string.background_first_run
            else -> null
        }
    return if (reason == null) checked else "$checked · ${stringResource(reason)}"
}

private fun Notification.displayName(): String = actorName ?: (actor.npub.take(NPUB_PREVIEW) + "…")

private const val AVATARS = 5
private const val REPLY_LINES = 4
private const val NOTE_LINES = 2
private const val EMOJI_MAX = 8
private const val NPUB_PREVIEW = 12
