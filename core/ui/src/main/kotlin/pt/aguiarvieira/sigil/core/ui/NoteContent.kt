package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.MediaMeta
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * A note's text with tappable links and `nostr:` mentions, followed by its images and videos.
 * [media] is the note's `imeta`; a [contentWarning] (NIP-36) covers everything until tapped.
 * Quoted notes show as a tappable "Quoted note" chip for now; inline quote cards come later.
 */
@Composable
fun NoteContent(
    content: String,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    maxLines: Int = Int.MAX_VALUE,
    media: Map<String, MediaMeta> = emptyMap(),
    contentWarning: String? = null,
) {
    var revealed by rememberSaveable(content) { mutableStateOf(false) }
    if (contentWarning != null && !revealed) {
        ContentWarning(contentWarning, onShow = { revealed = true }, modifier = modifier)
        return
    }
    val parts = remember(content, media) { NostrContent.parse(content.trim(), media) }
    val linkColor = MaterialTheme.colorScheme.primary
    val quoteLabel = stringResource(R.string.quoted_note)
    val text =
        remember(parts, linkColor, quoteLabel) {
            annotated(parts, linkColor, quoteLabel, onOpenProfile, onOpenNote)
        }
    val gallery =
        remember(parts, media) {
            parts
                .mapNotNull { part ->
                    when (part) {
                        is ContentPart.Image -> NoteMediaItem(part.url, video = false, meta = media[part.url])
                        is ContentPart.Video -> NoteMediaItem(part.url, video = true, meta = media[part.url])
                        else -> null
                    }
                }.distinctBy { it.url }
        }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (text.isNotBlank()) {
            Text(text = text, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
        MediaGallery(gallery)
    }
}

@Composable
private fun ContentWarning(
    reason: String,
    onShow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.VisibilityOff, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(
                if (reason.isBlank()) {
                    stringResource(R.string.content_warning)
                } else {
                    stringResource(R.string.content_warning_reason, reason)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onShow) { Text(stringResource(R.string.content_warning_show)) }
        }
    }
}

private fun annotated(
    parts: List<ContentPart>,
    linkColor: Color,
    quoteLabel: String,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
): AnnotatedString {
    val linkStyle = TextLinkStyles(SpanStyle(color = linkColor))
    val mentionStyle = TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold))
    return buildAnnotatedString {
        parts.forEach { part ->
            when (part) {
                is ContentPart.Text -> {
                    append(part.text)
                }

                is ContentPart.Image, is ContentPart.Video -> {}

                is ContentPart.Link -> {
                    withLink(LinkAnnotation.Url(part.url, linkStyle)) {
                        append(part.url.removePrefix("https://").removePrefix("http://"))
                    }
                }

                is ContentPart.Mention -> {
                    withLink(LinkAnnotation.Clickable(part.raw, mentionStyle) { onOpenProfile(part.key) }) {
                        append("@" + part.key.shortNpub)
                    }
                }

                is ContentPart.Quote -> {
                    val open = LinkAnnotation.Clickable(part.raw, mentionStyle) { onOpenNote(part.noteId, part.author) }
                    withLink(open) { append("❝ $quoteLabel") }
                }
            }
        }
    }
}
