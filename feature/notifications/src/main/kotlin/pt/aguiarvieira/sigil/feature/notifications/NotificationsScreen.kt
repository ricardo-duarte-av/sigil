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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.background.BackgroundRun
import pt.aguiarvieira.sigil.core.data.background.BackgroundSchedule
import pt.aguiarvieira.sigil.core.data.background.QuietReason
import pt.aguiarvieira.sigil.core.data.notifications.Notification
import pt.aguiarvieira.sigil.core.data.notifications.NotificationKind
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.relativeTime
import java.text.DateFormat
import java.util.Date

/** Replies and mentions, and reactions and reposts gathered per note. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NotificationsRoute(
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onTestBackground: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NotificationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NotificationsScreen(
        state = state,
        onRefresh = viewModel::refresh,
        onOpenNote = onOpenNote,
        onOpenProfile = onOpenProfile,
        onTestBackground = onTestBackground,
        modifier = modifier,
    )
}

/** The notifications as [state] has them: no view model, so previews and screenshot tests can draw them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NotificationsScreen(
    state: NotificationsState,
    onRefresh: () -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onTestBackground: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = LocalSnackbar.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pull = rememberPullToRefreshState()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.notifications_title)) },
                subtitle = { Text(backgroundLine(state.background, state.schedule)) },
                actions = {
                    BackgroundMenu(
                        state = state,
                        onTest = {
                            onTestBackground()
                            scope.launch {
                                snackbar.showSnackbar(
                                    resources.getString(R.string.background_test_started)
                                )
                            }
                        },
                    )
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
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
            SigilLoadingIndicator(Modifier.size(64.dp))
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
                            modifier = Modifier.clickable(enabled = !item.anonymous) { onOpenProfile(item.actor) },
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
                val body =
                    when {
                        group.kind == NotificationKind.Reply -> group.latest.content
                        group.kind == NotificationKind.Zap && group.latest.content.isNotBlank() -> group.latest.content
                        else -> group.latest.noteContent
                    }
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
            NotificationKind.Zap -> Icons.Filled.Bolt to MaterialTheme.colorScheme.secondary
        }
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
}

@Composable
private fun headline(group: NotificationGroup): String {
    val first =
        if (group.latest.anonymous) stringResource(R.string.notifications_anonymous) else group.latest.displayName()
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

        NotificationKind.Zap -> {
            val sats = group.items.sumOf { it.sats }.toInt()
            if (others == 0) {
                pluralStringResource(R.plurals.notifications_zapped, sats, first, sats)
            } else {
                pluralStringResource(R.plurals.notifications_zapped_many, sats, first, others, sats)
            }
        }
    }
}

/** A custom emoji reaction shows itself; "+" (or empty, or something long) is a like. */
private fun isEmojiReaction(content: String): Boolean =
    content.isNotBlank() && content != "+" && content.length <= EMOJI_MAX

/** When the last background check ran (or when the next is due), and anything that went wrong. */
@Composable
private fun backgroundLine(
    run: BackgroundRun?,
    schedule: BackgroundSchedule?,
): String {
    if (run == null) {
        val next = schedule?.nextAt
        return when {
            schedule == null -> stringResource(R.string.background_not_scheduled)
            next != null -> stringResource(R.string.background_next, clock(next))
            else -> stringResource(R.string.background_never)
        }
    }
    val checked = stringResource(R.string.background_checked, relativeTime(run.at))
    val reason =
        when {
            run.errors != null -> stringResource(R.string.background_errors)
            run.quiet == QuietReason.NotificationsOff -> stringResource(R.string.background_notifications_off)
            run.quiet == QuietReason.FirstRun -> stringResource(R.string.background_first_run)
            else -> null
        }
    return if (reason == null) checked else "$checked · $reason"
}

/** The background check's details, and a way to test it with Sigil off screen. */
@Composable
private fun BackgroundMenu(
    state: NotificationsState,
    onTest: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.Schedule, contentDescription = stringResource(R.string.background_menu))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val details =
                listOfNotNull(
                    state.schedule?.let {
                        stringResource(R.string.background_state, it.state, it.nextAt?.let(::clock) ?: "?", it.attempts)
                    } ?: stringResource(R.string.background_not_scheduled),
                    state.background?.let {
                        stringResource(
                            R.string.background_last,
                            clock(it.at * MILLIS),
                            it.messages,
                            it.activity,
                            it.quiet?.name ?: "-"
                        )
                    },
                    state.background?.errors,
                )
            details.forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).widthIn(max = 280.dp),
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.background_test)) },
                onClick = {
                    open = false
                    onTest()
                },
            )
        }
    }
}

private fun clock(epochMillis: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochMillis))

private fun Notification.displayName(): String = actorName ?: (actor.npub.take(NPUB_PREVIEW) + "…")

private const val AVATARS = 5
private const val MILLIS = 1000L
private const val REPLY_LINES = 4
private const val NOTE_LINES = 2
private const val EMOJI_MAX = 8
private const val NPUB_PREVIEW = 12
