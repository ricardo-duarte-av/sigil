package pt.aguiarvieira.sigil.feature.messages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.data.groups.GroupRef
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/** The account's NIP-29 groups (each hosted by a relay), and joining one by its address. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GroupsRoute(
    onBack: () -> Unit,
    onOpenGroup: (GroupRef) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GroupsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.groups_title)) },
                subtitle = { Text(stringResource(R.string.groups_subtitle)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            if (state.canSign) {
                item(key = "join") { JoinGroup(viewModel.address, state, onJoin = viewModel::join) }
            }
            items(state.groups, key = { it.address }) { ref ->
                val info = state.info[ref]
                ListItem(
                    onClick = { onOpenGroup(ref) },
                    leadingContent = {
                        if (info?.picture != null) {
                            AsyncImage(info.picture, null, Modifier.size(40.dp))
                        }
                    },
                    supportingContent = {
                        Text(info?.about ?: ref.address, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        if (state.canSign) {
                            IconButton(onClick = { viewModel.leave(ref) }) {
                                Icon(Icons.AutoMirrored.Outlined.ExitToApp, stringResource(R.string.groups_leave))
                            }
                        }
                    },
                ) {
                    Text(info?.name ?: ref.id)
                }
            }
            if (state.groups.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        if (state.loading) {
                            SigilLoadingIndicator(Modifier.size(48.dp))
                        } else {
                            Text(
                                stringResource(R.string.groups_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun JoinGroup(
    address: TextFieldState,
    state: GroupsState,
    onJoin: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            state = address,
            label = { Text(stringResource(R.string.groups_address)) },
            placeholder = { Text("groups.example.com'abcd") },
            isError = state.invalidAddress,
            supportingText = {
                val problem =
                    when {
                        state.invalidAddress -> stringResource(R.string.groups_address_invalid)
                        state.problem == WriteMessage.ReadOnly -> stringResource(R.string.messages_read_only)
                        state.problem == WriteMessage.Queued -> stringResource(R.string.groups_join_queued)
                        state.problem != null -> stringResource(R.string.groups_join_failed)
                        else -> stringResource(R.string.groups_address_hint)
                    }
                Text(problem)
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            onKeyboardAction = { onJoin() },
            modifier = Modifier.fillMaxWidth(),
        )
        FilledTonalButton(
            onClick = onJoin,
            enabled = !state.joining && address.text.isNotBlank(),
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(stringResource(R.string.groups_join))
        }
    }
}
