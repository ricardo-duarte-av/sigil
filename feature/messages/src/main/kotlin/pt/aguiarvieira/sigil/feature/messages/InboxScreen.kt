package pt.aguiarvieira.sigil.feature.messages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayState
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/** The account's private-message inbox relays (NIP-17, kind 10050). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InboxRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: InboxViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = LocalSnackbar.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text =
                when (message) {
                    is InboxMessage.Saved -> {
                        if (message.outcome.queued) {
                            resources.getString(R.string.messages_inbox_queued)
                        } else {
                            resources.getString(R.string.inbox_saved, message.outcome.accepted, message.outcome.tried)
                        }
                    }

                    is InboxMessage.NotSaved -> {
                        resources.getString(
                            if (message.message ==
                                WriteMessage.ReadOnly
                            ) {
                                R.string.messages_read_only
                            } else {
                                R.string.messages_inbox_failed
                            },
                        )
                    }
                }
            snackbar.showSnackbar(text)
        }
    }
    LaunchedEffect(viewModel) { snapshotFlow { viewModel.input.text }.collect { viewModel.onInputChanged() } }

    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.inbox_title)) },
                subtitle = { Text(stringResource(R.string.inbox_subtitle)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            AnimatedVisibility(visible = state.edited && state.canWrite) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::save,
                    icon = {
                        if (state.saving) {
                            SigilLoadingIndicator(
                                Modifier.size(24.dp)
                            )
                        } else {
                            Icon(Icons.Filled.Check, null)
                        }
                    },
                    text = { Text(stringResource(R.string.inbox_save)) },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            // Shrink above the keyboard so the focused field can scroll into view.
            modifier = Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 96.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "explain") {
                Text(
                    stringResource(R.string.inbox_explain),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            if (state.loaded && state.rows.isEmpty()) {
                item(key = "none") { Note(stringResource(R.string.inbox_none)) }
            }
            itemsIndexed(state.rows, key = { _, row -> row.url.value }) { index, row ->
                InboxItem(
                    row = row,
                    shape = groupShape(index, state.rows.size),
                    enabled = state.canWrite,
                    onRemove = { viewModel.remove(row.url) },
                    modifier = Modifier.animateItem(),
                )
            }
            if (state.canWrite) {
                item(key = "add") { AddInboxRelay(viewModel.input, state.addError, onAdd = { viewModel.add() }) }
                if (state.suggestions.isNotEmpty()) {
                    item(key = "suggested") { InboxSuggestions(state.suggestions, onAdd = { viewModel.add(it) }) }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun InboxItem(
    row: InboxRow,
    shape: RoundedCornerShape,
    enabled: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val url = row.url.value
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(row.status)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    url.removePrefix("wss://"),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val colors = MaterialTheme.colorScheme
                val label = if (row.refusesMessages) R.string.inbox_refuses else row.status.label()
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (row.refusesMessages) colors.error else colors.onSurfaceVariant,
                )
            }
            if (enabled) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.inbox_remove, url))
                }
            }
        }
    }
}

@Composable
private fun StatusDot(status: RelayState) {
    val color by animateColorAsState(
        when (status) {
            RelayState.Connected -> MaterialTheme.colorScheme.primary
            RelayState.Connecting -> MaterialTheme.colorScheme.tertiary
            is RelayState.Waiting -> MaterialTheme.colorScheme.error
            RelayState.Idle -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "status",
    )
    Box(Modifier.size(12.dp).clip(CircleShape).background(color))
}

private fun RelayState.label() =
    when (this) {
        RelayState.Connected -> R.string.inbox_status_connected
        RelayState.Connecting -> R.string.inbox_status_connecting
        is RelayState.Waiting -> R.string.inbox_status_waiting
        RelayState.Idle -> R.string.inbox_status_idle
    }

@Composable
private fun AddInboxRelay(
    input: TextFieldState,
    error: Boolean,
    onAdd: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 16.dp),
    ) {
        OutlinedTextField(
            state = input,
            label = { Text(stringResource(R.string.inbox_add_label)) },
            isError = error,
            supportingText = if (error) ({ Text(stringResource(R.string.inbox_add_error)) }) else null,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            onKeyboardAction = { onAdd() },
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = onAdd) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(stringResource(R.string.inbox_add), Modifier.padding(start = 4.dp))
        }
    }
}

@Composable
private fun InboxSuggestions(
    suggestions: List<RelayUrl>,
    onAdd: (RelayUrl) -> Unit,
) {
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.inbox_suggested), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.forEach { url ->
                AssistChip(
                    onClick = { onAdd(url) },
                    label = { Text(url.value.removePrefix("wss://")) },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp)) },
                )
            }
        }
    }
}

/** Grouped-list corners: large at the group's ends, small between items. */
private fun groupShape(
    index: Int,
    count: Int,
): RoundedCornerShape {
    val large = 24.dp
    val small = 6.dp
    val top = if (index == 0) large else small
    val bottom = if (index == count - 1) large else small
    return RoundedCornerShape(top, top, bottom, bottom)
}
