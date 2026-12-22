package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * One note in a list. A repost shows who reposted it above the original; a reply is marked as
 * one. Tapping the card opens the thread, tapping the avatar or name opens the profile.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NoteCard(
    note: Note,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    interactions: NoteInteractions? = null,
) {
    val shown = if (note.isRepost) note.reposted else note
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = if (emphasized) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
        color = with(MaterialTheme.colorScheme) { if (emphasized) surfaceContainerHigh else surfaceContainerLow },
        onClick = { shown?.let { onOpenNote(it.id, it.author) } },
    ) {
        val translation = rememberNoteTranslation(shown?.content.orEmpty())
        val scope = rememberCoroutineScope()
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Context(note, emphasized)
            if (shown == null) {
                Text(
                    stringResource(R.string.repost_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Byline(shown, onOpenProfile, avatarSize = if (emphasized) 52.dp else 44.dp, emphasized = emphasized)
                val highlight = shown.highlight
                if (highlight != null) {
                    HighlightView(shown, highlight, onOpenNote, onOpenProfile, expanded = emphasized)
                } else {
                    NoteContent(
                        content = shown.content,
                        onOpenProfile = onOpenProfile,
                        onOpenNote = onOpenNote,
                        style = with(MaterialTheme.typography) { if (emphasized) bodyLargeEmphasized else bodyLarge },
                        maxLines = if (emphasized) Int.MAX_VALUE else COLLAPSED_LINES,
                        media = shown.media,
                        contentWarning = shown.contentWarning,
                    )
                }
                if (shown.poll != null) PollView(shown)
                TranslationView(translation)
                if (emphasized) ReactionTallies(shown.id)
            }
            Footer(shown, interactions, onTranslate = { scope.launch { translation.run() } })
        }
    }
}

/** The action row, or just bottom padding when there is nothing to act on. */
@Composable
private fun Footer(
    note: Note?,
    interactions: NoteInteractions?,
    onTranslate: () -> Unit,
) {
    if (note != null && interactions != null) {
        NoteActionRow(note, interactions, onTranslate, Modifier.padding(bottom = 4.dp))
    } else {
        Spacer(Modifier.height(6.dp))
    }
}

/** "X reposted" above a repost, "Reply" above a reply (not in a thread, where it's obvious). */
@Composable
private fun Context(
    note: Note,
    emphasized: Boolean,
) {
    if (note.isRepost) {
        Label(
            icon = { Icon(Icons.Outlined.Repeat, null, Modifier.size(16.dp)) },
            text = stringResource(R.string.reposted_by, note.authorName ?: note.author.shortNpub),
        )
    } else if (note.replyToId != null && !emphasized) {
        Label(
            icon = { Icon(Icons.AutoMirrored.Outlined.Reply, null, Modifier.size(16.dp)) },
            text = stringResource(R.string.replying),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Byline(
    note: Note,
    onOpenProfile: (PublicKey) -> Unit,
    avatarSize: Dp,
    emphasized: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier.clickable(interactionSource = interaction, indication = null) { onOpenProfile(note.author) },
    ) {
        SigilAvatar(
            key = note.author,
            name = note.authorName,
            picture = note.authorPicture,
            size = avatarSize,
            interactionSource = interaction,
        )
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                text = note.authorName ?: note.author.shortNpub,
                style =
                    with(MaterialTheme.typography) { if (emphasized) titleLargeEmphasized else titleSmallEmphasized },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = relativeTime(note.createdAt),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Label(
    icon: @Composable () -> Unit,
    text: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            icon()
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val COLLAPSED_LINES = 12
