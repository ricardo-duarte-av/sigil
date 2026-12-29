package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.emptyFlow
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.MediaMeta
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * A note's text with tappable links, `#hashtags` and `nostr:` mentions, followed by its images and videos.
 * [media] is the note's `imeta`; a [contentWarning] (NIP-36) covers everything until tapped.
 * With [embeds], quoted notes show as cards below the text and the first link as a preview (when
 * media loads by itself: fetching it tells the site who's reading); without, quotes are inline links.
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
    embeds: Boolean = true,
) {
    var revealed by rememberSaveable(content) { mutableStateOf(false) }
    if (contentWarning != null && !revealed) {
        ContentWarning(contentWarning, onShow = { revealed = true }, modifier = modifier)
        return
    }
    val parts = remember(content, media) { NostrContent.parse(content.trim(), media) }
    val linkColor = MaterialTheme.colorScheme.primary
    val quoteLabel = stringResource(R.string.quoted_note)
    val openHashtag = LocalOpenHashtag.current
    val openArticle = LocalOpenArticle.current
    val articleLabel = stringResource(R.string.article_label)
    val openAddress = LocalOpenAddress.current
    val addressLabels =
        mapOf(
            NostrContent.KIND_LIVE to "🔴 " + stringResource(R.string.live_label),
            NostrContent.KIND_CALENDAR_DATE to "📅 " + stringResource(R.string.calendar_label),
            NostrContent.KIND_CALENDAR_TIME to "📅 " + stringResource(R.string.calendar_label),
            NostrContent.KIND_COMMUNITY to "👥 " + stringResource(R.string.community_label),
        )
    val context = LocalContext.current
    val mentioned = remember(parts) { parts.filterIsInstance<ContentPart.Mention>().map { it.key.hex }.distinct() }
    val inspection = LocalInspectionMode.current
    val names by remember(mentioned) {
        if (inspection) emptyFlow() else context.embeds().names(mentioned)
    }.collectAsStateWithLifecycle(emptyMap())
    val text =
        remember(parts, linkColor, quoteLabel, openHashtag, openArticle, openAddress, embeds, names) {
            val shown = if (embeds) parts.filterNot { it is ContentPart.Quote } else parts
            annotated(
                shown,
                linkColor,
                quoteLabel,
                names,
                Opens(onOpenProfile, onOpenNote, openHashtag, openArticle, articleLabel, openAddress, addressLabels)
            ).trimEnd()
        }
    val quotes =
        if (embeds) {
            remember(parts) {
                parts.filterIsInstance<ContentPart.Quote>().distinctBy { it.noteId }
            }
        } else {
            emptyList()
        }
    val previewUrl =
        if (embeds && LocalMediaPolicy.current.autoLoad) {
            remember(parts) { parts.firstNotNullOfOrNull { (it as? ContentPart.Link)?.url } }
        } else {
            null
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
        quotes.take(MAX_QUOTES).forEach { quote ->
            QuoteCard(quote.noteId, quote.author, onOpenProfile, onOpenNote)
        }
        if (quotes.isEmpty() && gallery.isEmpty()) previewUrl?.let { LinkPreviewCard(it) }
    }
}

/** Without the whitespace a removed quote leaves at the end. */
private fun AnnotatedString.trimEnd(): AnnotatedString {
    val end = text.indexOfLast { !it.isWhitespace() } + 1
    return if (end == length) this else subSequence(0, end)
}

private const val MAX_QUOTES = 3

@Composable
private fun ContentWarning(
    reason: String,
    onShow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The whole bar reveals: a plain Surface would swallow taps outside the button.
    Surface(
        onClick = onShow,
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
            // On the bar's colour, not primary: the two needn't contrast in every theme.
            TextButton(
                onClick = onShow,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onTertiaryContainer),
            ) { Text(stringResource(R.string.content_warning_show), fontWeight = FontWeight.Bold) }
        }
    }
}

/** Where a note's links lead. */
private class Opens(
    val profile: (PublicKey) -> Unit,
    val note: (String, PublicKey?) -> Unit,
    val hashtag: (String) -> Unit,
    val article: (PublicKey, String) -> Unit,
    val articleLabel: String,
    val address: (Int, PublicKey, String) -> Unit,
    val addressLabels: Map<Int, String>,
)

private fun annotated(
    parts: List<ContentPart>,
    linkColor: Color,
    quoteLabel: String,
    names: Map<String, String>,
    open: Opens,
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
                    withLink(LinkAnnotation.Clickable(part.raw, mentionStyle) { open.profile(part.key) }) {
                        append("@" + (names[part.key.hex] ?: part.key.shortNpub))
                    }
                }

                is ContentPart.Quote -> {
                    val quote = LinkAnnotation.Clickable(part.raw, mentionStyle) { open.note(part.noteId, part.author) }
                    withLink(quote) { append("❝ $quoteLabel") }
                }

                is ContentPart.Hashtag -> {
                    withLink(LinkAnnotation.Clickable(part.raw, linkStyle) { open.hashtag(part.tag) }) {
                        append(part.raw)
                    }
                }

                is ContentPart.Article -> {
                    withLink(LinkAnnotation.Clickable(part.raw, mentionStyle) { open.article(part.author, part.d) }) {
                        append("📄 ${open.articleLabel}")
                    }
                }

                is ContentPart.Address -> {
                    val link =
                        LinkAnnotation.Clickable(
                            part.raw,
                            mentionStyle
                        ) { open.address(part.kind, part.author, part.d) }
                    withLink(link) { append(open.addressLabels[part.kind] ?: part.raw) }
                }
            }
        }
    }
}
