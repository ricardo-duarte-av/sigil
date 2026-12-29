package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.poll.Highlight
import pt.aguiarvieira.sigil.core.data.poll.PollResults
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * A NIP-88 poll under its question: pick and vote while it's open and not yet answered; then
 * (or once closed) each option's share of the voters.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PollView(
    note: Note,
    modifier: Modifier = Modifier,
) {
    val poll = note.poll ?: return
    // Previews and screenshot tests have no poll store to count votes in.
    if (LocalInspectionMode.current) return
    val context = LocalContext.current
    val polls = remember { context.polls() }
    val results by remember(note.id) { polls.results(note) }.collectAsStateWithLifecycle(PollResults())
    LaunchedEffect(note.id) { runCatching { polls.syncVotes(note) } }
    val closed = poll.endsAt?.let { it < System.currentTimeMillis() / MILLIS } ?: false
    var picked by rememberSaveable(note.id) { mutableStateOf(emptyList<String>()) }
    var showResults by rememberSaveable(note.id) { mutableStateOf(false) }
    val voting = !closed && results.mine.isEmpty() && !showResults
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val failed = stringResource(R.string.message_failed)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        poll.options.forEach { option ->
            if (voting) {
                VoteOption(option.label, option.id in picked, poll.multiple) {
                    val selected = option.id in picked
                    picked =
                        when {
                            !poll.multiple -> listOf(option.id)
                            selected -> picked - option.id
                            else -> picked + option.id
                        }
                }
            } else {
                ResultRow(option.label, results.counts[option.id] ?: 0, results.voters, option.id in results.mine)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (voting) {
                FilledTonalButton(
                    onClick = {
                        val choice = picked
                        scope.launch {
                            if (runCatching { polls.vote(note, choice) }.isFailure) snackbar.showSnackbar(failed)
                        }
                    },
                    enabled = picked.isNotEmpty(),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.poll_vote))
                }
                TextButton(onClick = { showResults = true }) { Text(stringResource(R.string.poll_results)) }
            }
            Text(
                pluralStringResource(R.plurals.poll_voters, results.voters, results.voters) +
                    if (closed) " · " + stringResource(R.string.poll_closed) else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VoteOption(
    label: String,
    selected: Boolean,
    multiple: Boolean,
    onChoose: () -> Unit,
) {
    val choice =
        if (multiple) {
            Modifier.toggleable(selected, role = Role.Checkbox) { onChoose() }
        } else {
            Modifier.selectable(selected, role = Role.RadioButton, onClick = onChoose)
        }
    Row(Modifier.fillMaxWidth().then(choice), verticalAlignment = Alignment.CenterVertically) {
        if (multiple) Checkbox(selected, null) else RadioButton(selected, null)
        Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ResultRow(
    label: String,
    count: Int,
    voters: Int,
    mine: Boolean,
) {
    val share = if (voters == 0) 0f else count.toFloat() / voters
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                (if (mine) "✓ " else "") + label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text("${(share * PERCENT).toInt()}%", style = MaterialTheme.typography.labelLarge)
        }
        LinearProgressIndicator(progress = { share }, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * A NIP-84 highlight: the highlighter's comment, the passage set off by a bar, and where it came
 * from (a page, a note or an article).
 */
@Composable
internal fun HighlightView(
    note: Note,
    highlight: Highlight,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    expanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val web = LocalUriHandler.current
    val openArticle = LocalOpenArticle.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        highlight.comment?.let {
            NoteContent(content = it, onOpenProfile = onOpenProfile, onOpenNote = onOpenNote, embeds = false)
        }
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.tertiary, MaterialTheme.shapes.small),
            )
            Text(
                note.content,
                style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_HIGHLIGHT,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        val article = highlight.address?.split(":", limit = 3)?.takeIf { it.size == 3 && it[0] == "30023" }
        val eventId = highlight.eventId
        val url = highlight.url
        val source: Pair<String, () -> Unit>? =
            when {
                article != null -> {
                    PublicKey.parse(article[1])?.let { key ->
                        stringResource(R.string.highlight_from_article) to { openArticle(key, article[2]) }
                    }
                }

                eventId != null -> {
                    stringResource(R.string.highlight_from_note) to { onOpenNote(eventId, null) }
                }

                url != null -> {
                    url
                        .removePrefix("https://")
                        .removePrefix("http://")
                        .substringBefore("/") to
                        { web.openUri(url) }
                }

                else -> {
                    null
                }
            }
        source?.let { (label, open) ->
            TextButton(onClick = open) { Text("↗ $label") }
        }
    }
}

private const val MILLIS = 1000L
private const val PERCENT = 100
private const val COLLAPSED_HIGHLIGHT = 12
