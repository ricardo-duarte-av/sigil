package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.emptyFlow
import pt.aguiarvieira.sigil.core.data.embed.LinkPreview
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * A quoted note (NIP-18 `nostr:nevent…`/`note…`), inline: its author and the start of its text.
 * Fetched when it isn't cached; until then (or if it can't be found) a plain "Quoted note" card.
 */
@Composable
internal fun QuoteCard(
    noteId: String,
    author: PublicKey?,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val flow = remember(noteId) { if (inspection) emptyFlow() else context.embeds().quote(noteId, author) }
    val note by flow.collectAsStateWithLifecycle(initialValue = null)
    OutlinedCard(onClick = { onOpenNote(noteId, note?.author ?: author) }, modifier = modifier.fillMaxWidth()) {
        val quoted = note
        if (quoted == null) {
            Row(
                Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.FormatQuote, null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.quoted_note), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SigilAvatar(
                        quoted.author,
                        name = quoted.authorName,
                        picture = quoted.authorPicture,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        quoted.authorName ?: quoted.author.shortNpub,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                NoteContent(
                    content = quoted.content,
                    onOpenProfile = onOpenProfile,
                    onOpenNote = onOpenNote,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = QUOTE_LINES,
                    media = quoted.media,
                    contentWarning = quoted.contentWarning,
                    embeds = false,
                )
            }
        }
    }
}

/** The page a note links to, as its OpenGraph tags describe it; nothing when it gives no title. */
@Composable
internal fun LinkPreviewCard(
    url: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val preview by produceState<LinkPreview?>(null, url) { if (!inspection) value = context.embeds().preview(url) }
    val page = preview ?: return
    val uriHandler = LocalUriHandler.current
    OutlinedCard(onClick = { uriHandler.openUri(url) }, modifier = modifier.fillMaxWidth()) {
        page.image?.let { image ->
            AsyncImage(
                model = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().heightIn(max = PREVIEW_IMAGE_HEIGHT),
            )
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    page.site,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    Icons.AutoMirrored.Outlined.OpenInNew,
                    stringResource(R.string.link_open),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                page.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            page.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val QUOTE_LINES = 6
private val PREVIEW_IMAGE_HEIGHT = 180.dp
