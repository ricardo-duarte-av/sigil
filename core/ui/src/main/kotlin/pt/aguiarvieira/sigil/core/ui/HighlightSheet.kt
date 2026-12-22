package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.write.HighlightSource
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator

/**
 * Highlights a passage of [text] (a note's or article's), with an optional comment (NIP-84). Text
 * copied from it beforehand fills the passage in: select, Copy, then Highlight.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HighlightSheet(
    source: HighlightSource,
    text: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HighlightViewModel = hiltViewModel(key = "highlight:${source.eventId}:${source.address}"),
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val passage = remember { TextFieldState() }
    val comment = remember { TextFieldState() }
    val clipboard = LocalClipboard.current
    LaunchedEffect(source) {
        val copied =
            clipboard
                .getClipEntry()
                ?.clipData
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.text
                ?.toString()
                ?.trim()
        val start = copied?.takeIf { it.isNotEmpty() && text.contains(it) } ?: text.trim().takeIf { it.length <= SHORT }
        if (start != null && passage.text.isEmpty()) passage.setTextAndPlaceCursorAtEnd(start)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.highlight_title), style = MaterialTheme.typography.titleLarge)
            val done = status as? ReportStatus.Done
            if (done != null) {
                Text(stringResource(done.problem.highlightText()))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.report_close))
                }
                return@Column
            }
            Text(
                stringResource(R.string.highlight_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                state = passage,
                label = { Text(stringResource(R.string.highlight_passage)) },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
                inputTransformation = InputTransformation.maxLengthTrim(PASSAGE_MAX),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                state = comment,
                label = { Text(stringResource(R.string.highlight_comment)) },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { viewModel.publish(passage.text.toString(), comment.text.toString(), source) },
                enabled = status != ReportStatus.Sending && passage.text.isNotBlank(),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.align(Alignment.End),
            ) {
                if (status == ReportStatus.Sending) SigilLoadingIndicator(Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.highlight_publish))
            }
        }
    }
}

private fun WriteMessage?.highlightText(): Int =
    when (this) {
        null -> R.string.highlight_done
        WriteMessage.ReadOnly -> R.string.message_read_only
        WriteMessage.Queued -> R.string.message_queued
        else -> R.string.message_failed
    }

/** A note this short starts as the whole passage. */
private const val SHORT = 500
private const val PASSAGE_MAX = 4000
