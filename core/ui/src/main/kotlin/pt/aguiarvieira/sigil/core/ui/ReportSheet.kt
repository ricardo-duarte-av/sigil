package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.MuteTarget
import pt.aguiarvieira.sigil.core.data.write.NostrActions
import pt.aguiarvieira.sigil.core.data.write.ReportReason
import pt.aguiarvieira.sigil.core.data.write.Reports
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import javax.inject.Inject

/** Where a report stands: not sent, sending, or what came of it. */
sealed interface ReportStatus {
    data object Idle : ReportStatus

    data object Sending : ReportStatus

    /** [problem] is null when the report (and the mute, if asked for) went out. */
    data class Done(
        val problem: WriteMessage?,
    ) : ReportStatus
}

@HiltViewModel
class ReportViewModel
    @Inject
    constructor(
        private val reports: Reports,
        private val actions: NostrActions,
    ) : ViewModel() {
        private val _status = MutableStateFlow<ReportStatus>(ReportStatus.Idle)
        val status: StateFlow<ReportStatus> = _status.asStateFlow()

        fun send(
            person: String,
            noteId: String?,
            reason: ReportReason,
            comment: String,
            mute: Boolean,
        ) {
            _status.value = ReportStatus.Sending
            viewModelScope.launch {
                var problem =
                    NoteInteractionsViewModel.writeAndReport(null) { reports.report(person, noteId, reason, comment) }
                if (mute && problem == null) {
                    problem = NoteInteractionsViewModel.writeAndReport(null) { actions.mute(MuteTarget.Person(person)) }
                }
                _status.value = ReportStatus.Done(problem)
            }
        }

        fun reset() {
            _status.value = ReportStatus.Idle
        }
    }

/**
 * Reports [person] (or their note [noteId]) under one NIP-56 reason, with an optional comment, and
 * mutes them too unless unticked. Reports are public: the sheet says so.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReportSheet(
    person: String,
    name: String,
    noteId: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReportViewModel = hiltViewModel(key = "report:$person:$noteId"),
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    var reason by rememberSaveable { mutableStateOf(ReportReason.Spam) }
    var mute by rememberSaveable { mutableStateOf(true) }
    val comment = remember { TextFieldState() }
    val close = {
        viewModel.reset()
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = close, modifier = modifier) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (noteId != null) R.string.report_note_title else R.string.report_person_title, name),
                style = MaterialTheme.typography.titleLarge,
            )
            val done = status as? ReportStatus.Done
            if (done != null) {
                Text(stringResource(done.problem.reportText()))
                TextButton(onClick = close, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.report_close))
                }
                return@Column
            }
            Text(
                stringResource(R.string.report_public),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Reasons(reason, onSelect = { reason = it })
            OutlinedTextField(
                state = comment,
                label = { Text(stringResource(R.string.report_comment)) },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                inputTransformation = InputTransformation.maxLengthTrim(COMMENT_MAX),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth().toggleable(mute, role = Role.Checkbox, onValueChange = { mute = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = mute, onCheckedChange = null)
                Text(stringResource(R.string.report_also_mute, name), Modifier.padding(start = 12.dp))
            }
            Button(
                onClick = { viewModel.send(person, noteId, reason, comment.text.toString(), mute) },
                enabled = status != ReportStatus.Sending,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.align(Alignment.End),
            ) {
                if (status == ReportStatus.Sending) {
                    SigilLoadingIndicator(Modifier.padding(end = 8.dp))
                }
                Text(stringResource(R.string.report_send))
            }
        }
    }
}

@Composable
private fun Reasons(
    selected: ReportReason,
    onSelect: (ReportReason) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        ReportReason.entries.forEach { option ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(option == selected, role = Role.RadioButton, onClick = { onSelect(option) })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == selected, onClick = null)
                Text(stringResource(option.label()), Modifier.padding(start = 12.dp))
            }
        }
    }
}

private fun ReportReason.label(): Int =
    when (this) {
        ReportReason.Spam -> R.string.report_spam
        ReportReason.Nudity -> R.string.report_nudity
        ReportReason.Profanity -> R.string.report_profanity
        ReportReason.Illegal -> R.string.report_illegal
        ReportReason.Impersonation -> R.string.report_impersonation
        ReportReason.Malware -> R.string.report_malware
        ReportReason.Other -> R.string.report_other
    }

private fun WriteMessage?.reportText(): Int =
    when (this) {
        null -> R.string.report_sent
        WriteMessage.ReadOnly -> R.string.message_read_only
        WriteMessage.Queued -> R.string.message_queued
        else -> R.string.message_failed
    }

private const val COMMENT_MAX = 500
