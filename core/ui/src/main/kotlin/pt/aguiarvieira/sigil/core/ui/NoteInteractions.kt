package pt.aguiarvieira.sigil.core.ui

import android.content.ClipData
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.CustomEmoji
import pt.aguiarvieira.sigil.core.data.MuteTarget
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.Reaction
import pt.aguiarvieira.sigil.core.data.write.HighlightSource

/** What the action row under a note shows and does. */
@Immutable
class NoteInteractions(
    /** The account's reaction to each note it reacted to. */
    val reactions: Map<String, Reaction>,
    val reposted: Set<String>,
    val onReply: (Note) -> Unit,
    val onQuote: (Note) -> Unit,
    val onReact: (Note, Reaction) -> Unit,
    val onRepost: (Note) -> Unit,
    val onMute: (MuteTarget) -> Unit = {},
    /** Notes the account has zapped, and sats zapped per note. */
    val zapped: Set<String> = emptySet(),
    val zapSats: Map<String, Long> = emptyMap(),
    /** The signed-in account (hex), whose notes can be deleted. */
    val me: String? = null,
    val bookmarked: Set<String> = emptySet(),
    val onDelete: (Note) -> Unit = {},
    /** Adds (true) or removes (false) the note from the account's bookmarks. */
    val onBookmark: (Note, Boolean) -> Unit = { _, _ -> },
    /** The account's custom emoji, for the reaction picker. */
    val loadCustomEmoji: suspend () -> List<CustomEmoji> = { emptyList() },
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
            WriteMessage.Muted to stringResource(R.string.message_muted),
            WriteMessage.Followed to "",
            WriteMessage.Deleted to stringResource(R.string.message_deleted),
        )
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(messages.getValue(it)) }
    }
    return remember(state, onReply, onQuote, viewModel) {
        NoteInteractions(
            reactions = state.interactions.reactions,
            reposted = state.interactions.reposted,
            onReply = onReply,
            onQuote = onQuote,
            onReact = { note, reaction -> viewModel.react(note.id, reaction) },
            onRepost = { viewModel.repost(it.id) },
            onMute = viewModel::mute,
            zapped = state.interactions.zapped,
            zapSats = state.interactions.zapSats,
            me = state.me,
            bookmarked = state.interactions.bookmarked,
            onDelete = { viewModel.delete(it.id) },
            onBookmark = { note, add -> viewModel.bookmark(note.id, add) },
            loadCustomEmoji = viewModel::customEmoji,
        )
    }
}

/** Reply, repost (or quote), like. The like heart pops on the theme's spatial spring when it fills. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NoteActionRow(
    note: Note,
    interactions: NoteInteractions,
    onTranslate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reaction = interactions.reactions[note.id]
    val liked = reaction != null
    var picking by rememberSaveable { mutableStateOf(false) }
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
        ReactButton(
            reaction = reaction,
            onLike = { interactions.onReact(note, Reaction.Like) },
            onPick = { picking = true },
            modifier =
                Modifier.graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                },
        )
        ZapButton(note, zapped = note.id in interactions.zapped, sats = interactions.zapSats[note.id] ?: 0)
        MoreMenu(note, interactions, onTranslate)
    }
    if (picking) {
        ReactionSheet(
            onDismiss = { picking = false },
            onPick = {
                picking = false
                interactions.onReact(note, it)
            },
            loadCustom = interactions.loadCustomEmoji,
        )
    }
}

/**
 * The heart: a tap likes, a long press picks an emoji. Once reacted it shows the reaction (the
 * filled heart for a like) and does nothing more: reactions can't be taken back, only deleted.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReactButton(
    reaction: Reaction?,
    onLike: () -> Unit,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val like = stringResource(R.string.action_like)
    val react = stringResource(R.string.action_react)
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .clip(CircleShape)
            .combinedClickable(
                enabled = reaction == null,
                onClickLabel = like,
                onLongClickLabel = react,
                role = Role.Button,
                onLongClick = onPick,
                onClick = onLike,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            reaction == null -> {
                Icon(
                    Icons.Outlined.FavoriteBorder,
                    contentDescription = like,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            reaction.isLike -> {
                Icon(Icons.Filled.Favorite, contentDescription = like, tint = MaterialTheme.colorScheme.tertiary)
            }

            else -> {
                ReactionGlyph(reaction)
            }
        }
    }
}

/** ⚡ with the sats the note has drawn; opens the app's zap sheet for the note. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ZapButton(
    note: Note,
    zapped: Boolean,
    sats: Long,
) {
    val openZap = LocalOpenZap.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconToggleButton(
            checked = zapped,
            onCheckedChange = { openZap(ZapTarget(note.author, note.id)) },
            shapes = IconButtonDefaults.toggleableShapes(),
            colors =
                IconButtonDefaults.iconToggleButtonColors(
                    checkedContentColor = MaterialTheme.colorScheme.secondary
                ),
        ) {
            Icon(
                if (zapped) Icons.Filled.Bolt else Icons.Outlined.Bolt,
                contentDescription = stringResource(R.string.action_zap),
            )
        }
        if (sats > 0) {
            Text(
                compactSats(sats),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 950, 1.2k, 21k, 1.5M: short enough for the action row. */
internal fun compactSats(sats: Long): String =
    when {
        sats >= MILLION -> trimmed(sats / MILLION.toDouble()) + "M"
        sats >= THOUSAND -> trimmed(sats / THOUSAND.toDouble()) + "k"
        else -> sats.toString()
    }

private fun trimmed(value: Double): String =
    if (value >= TEN) value.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, value).removeSuffix(".0")

private const val THOUSAND = 1_000L
private const val MILLION = 1_000_000L
private const val TEN = 10

/** One entry of the ⋮ menu. */
private class MenuEntry(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** The report or highlight sheet a note's menu opened, if any. */
@Composable
private fun NoteSheets(
    note: Note,
    reporting: Boolean,
    highlighting: Boolean,
    onDismiss: () -> Unit,
) {
    if (reporting) {
        ReportSheet(
            person = note.author.hex,
            name = note.authorName ?: note.author.shortNpub,
            noteId = note.id,
            onDismiss = onDismiss,
        )
    }
    if (highlighting) {
        HighlightSheet(
            source = HighlightSource(author = note.author.hex, eventId = note.id),
            text = note.content,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Bookmark; mute the author or the thread, or report the note (others' notes); copy the link or
 * text; delete (own notes, after a confirmation).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MoreMenu(
    note: Note,
    interactions: NoteInteractions,
    onTranslate: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    var highlighting by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val own = note.author.hex == interactions.me
    val bookmarked = note.id in interactions.bookmarked

    fun copy(text: String) {
        scope.launch { clipboard.setClipEntry(ClipData.newPlainText("note", text).toClipEntry()) }
    }
    val entries =
        buildList {
            add(
                MenuEntry(
                    stringResource(if (bookmarked) R.string.action_unbookmark else R.string.action_bookmark),
                    if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                ) { interactions.onBookmark(note, !bookmarked) },
            )
            if (!own) {
                val author = note.authorName ?: note.author.shortNpub
                add(
                    MenuEntry(stringResource(R.string.action_mute_author, author), Icons.Outlined.PersonOff) {
                        interactions.onMute(MuteTarget.Person(note.author.hex))
                    },
                )
                add(
                    MenuEntry(stringResource(R.string.action_mute_thread), Icons.AutoMirrored.Outlined.VolumeOff) {
                        interactions.onMute(MuteTarget.Thread(note.rootId ?: note.id))
                    },
                )
                if (interactions.me != null) {
                    add(MenuEntry(stringResource(R.string.action_report), Icons.Outlined.Flag) { reporting = true })
                }
            }
            add(
                MenuEntry(stringResource(R.string.action_copy_link), Icons.Outlined.Link) {
                    copy("nostr:" + NEvent.create(note.id, note.author.hex, NOTE_KIND, relays = emptyList()))
                },
            )
            add(MenuEntry(stringResource(R.string.action_copy_text), Icons.Outlined.ContentCopy) { copy(note.content) })
            add(MenuEntry(stringResource(R.string.action_translate), Icons.Outlined.Translate, onTranslate))
            if (interactions.me != null) {
                add(
                    MenuEntry(stringResource(R.string.action_highlight), Icons.Outlined.BorderColor) {
                        highlighting =
                            true
                    }
                )
            }
            if (own) {
                add(
                    MenuEntry(stringResource(R.string.action_delete), Icons.Outlined.Delete) { confirmDelete = true }
                )
            }
        }
    Box {
        IconButton(onClick = { open = true }, shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.action_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEachIndexed { index, entry ->
                DropdownMenuItem(
                    onClick = {
                        open = false
                        entry.onClick()
                    },
                    text = { Text(entry.label) },
                    shape =
                        when (index) {
                            0 -> MenuDefaults.leadingItemShape
                            entries.lastIndex -> MenuDefaults.trailingItemShape
                            else -> MenuDefaults.middleItemShape
                        },
                    leadingIcon = { Icon(entry.icon, contentDescription = null) },
                )
            }
        }
    }
    NoteSheets(note, reporting, highlighting, onDismiss = {
        reporting = false
        highlighting = false
    })
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        interactions.onDelete(note)
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private const val NOTE_KIND = 1
private const val LIKE_POP = 1.45f
