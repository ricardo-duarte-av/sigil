package pt.aguiarvieira.sigil.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.Note

/** What the action row under a note shows and does. */
@Immutable
class NoteInteractions(
    val liked: Set<String>,
    val reposted: Set<String>,
    val onReply: (Note) -> Unit,
    val onQuote: (Note) -> Unit,
    val onLike: (Note) -> Unit,
    val onRepost: (Note) -> Unit,
)

/**
 * Likes and reposts for the current screen, from the shared [NoteInteractionsViewModel]; what the
 * writes report shows in the app's snackbar.
 */
@Composable
fun rememberNoteInteractions(
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    viewModel: NoteInteractionsViewModel = hiltViewModel(),
): NoteInteractions {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val messages =
        mapOf(
            WriteMessage.ReadOnly to stringResource(R.string.message_read_only),
            WriteMessage.Queued to stringResource(R.string.message_queued),
            WriteMessage.Failed to stringResource(R.string.message_failed),
            WriteMessage.Reposted to stringResource(R.string.message_reposted),
        )
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(messages.getValue(it)) }
    }
    return remember(state, onReply, onQuote, viewModel) {
        NoteInteractions(
            liked = state.interactions.liked,
            reposted = state.interactions.reposted,
            onReply = onReply,
            onQuote = onQuote,
            onLike = { viewModel.react(it.id) },
            onRepost = { viewModel.repost(it.id) },
        )
    }
}

/** Reply, repost (or quote), like. The like heart pops on the theme's spatial spring when it fills. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NoteActionRow(
    note: Note,
    interactions: NoteInteractions,
    modifier: Modifier = Modifier,
) {
    val liked = note.id in interactions.liked
    val reposted = note.id in interactions.reposted
    var repostMenu by rememberSaveable { mutableStateOf(false) }
    val pop = remember { Animatable(1f) }
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(liked) {
        if (liked) {
            pop.snapTo(LIKE_POP)
            pop.animateTo(1f, spring)
        }
    }

    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { interactions.onReply(note) }, shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.AutoMirrored.Outlined.Reply, contentDescription = stringResource(R.string.action_reply))
        }
        Box {
            IconToggleButton(
                checked = reposted,
                onCheckedChange = { repostMenu = true },
                shapes = IconButtonDefaults.toggleableShapes(),
                colors = IconButtonDefaults.iconToggleButtonColors(),
            ) {
                Icon(Icons.Outlined.Repeat, contentDescription = stringResource(R.string.action_repost))
            }
            DropdownMenu(expanded = repostMenu, onDismissRequest = { repostMenu = false }) {
                DropdownMenuItem(
                    onClick = {
                        repostMenu = false
                        interactions.onRepost(note)
                    },
                    text = { Text(stringResource(R.string.action_repost)) },
                    shape = MenuDefaults.leadingItemShape,
                    enabled = !reposted,
                    leadingIcon = { Icon(Icons.Outlined.Repeat, contentDescription = null) },
                )
                DropdownMenuItem(
                    onClick = {
                        repostMenu = false
                        interactions.onQuote(note)
                    },
                    text = { Text(stringResource(R.string.action_quote)) },
                    shape = MenuDefaults.trailingItemShape,
                    leadingIcon = { Icon(Icons.Outlined.FormatQuote, contentDescription = null) },
                )
            }
        }
        IconToggleButton(
            checked = liked,
            onCheckedChange = { if (!liked) interactions.onLike(note) },
            shapes = IconButtonDefaults.toggleableShapes(),
            colors =
                IconButtonDefaults.iconToggleButtonColors(checkedContentColor = MaterialTheme.colorScheme.tertiary),
        ) {
            Icon(
                if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(R.string.action_like),
                modifier =
                    Modifier.graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                    },
            )
        }
    }
}

private const val LIKE_POP = 1.45f
