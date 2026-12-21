package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * A note's text with tappable links and `nostr:` mentions, followed by its images. Quoted notes
 * show as a tappable "Quoted note" chip for now; inline quote cards come later.
 */
@Composable
fun NoteContent(
    content: String,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    maxLines: Int = Int.MAX_VALUE,
) {
    val parts = remember(content) { NostrContent.parse(content.trim()) }
    val linkColor = MaterialTheme.colorScheme.primary
    val quoteLabel = stringResource(R.string.quoted_note)
    val text =
        remember(parts, linkColor, quoteLabel) {
            annotated(parts, linkColor, quoteLabel, onOpenProfile, onOpenNote)
        }
    val images = remember(parts) { parts.filterIsInstance<ContentPart.Image>().map { it.url } }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (text.isNotBlank()) {
            Text(text = text, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
        images.forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(MaterialTheme.shapes.large),
            )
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

                is ContentPart.Image -> {}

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
