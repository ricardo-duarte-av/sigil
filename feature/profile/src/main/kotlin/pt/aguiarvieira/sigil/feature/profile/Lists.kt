package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import pt.aguiarvieira.sigil.core.data.lists.PeopleList
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/** Which lists [member] (hex) is in: tick to add, untick to take out, or start a new list with them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToListSheet(
    member: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ListsViewModel = hiltViewModel(),
) {
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    ReportWrites(viewModel.messages)
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.lists_add_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            lists.forEach { list ->
                val inList = member in list.members
                ListItem(
                    onClick = { viewModel.toggle(list.d, member, !inList) },
                    leadingContent = { Checkbox(checked = inList, onCheckedChange = null) },
                    supportingContent = { Text(memberCount(list)) },
                ) {
                    Text(list.title)
                }
            }
            NewList(viewModel.newTitle, onCreate = { viewModel.create(member) }, Modifier.padding(horizontal = 24.dp))
        }
    }
}

/** The account's people lists: each one a feed on Home. Make new ones, delete old ones. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ListsRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ListsViewModel = hiltViewModel(),
) {
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    ReportWrites(viewModel.messages)
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.lists_title)) },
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
            item(key = "hint") {
                Text(
                    stringResource(R.string.lists_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            item(key = "new") {
                NewList(viewModel.newTitle, onCreate = { viewModel.create() }, Modifier.padding(horizontal = 24.dp))
            }
            items(lists, key = { it.d }) { list ->
                ListItem(
                    supportingContent = { Text(memberCount(list)) },
                    trailingContent = {
                        IconButton(onClick = { deleting = list.d }) {
                            Icon(Icons.Outlined.Delete, stringResource(R.string.lists_delete))
                        }
                    },
                ) {
                    Text(list.title)
                }
            }
        }
    }
    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = {
                Text(
                    stringResource(R.string.lists_delete_confirm, lists.firstOrNull { it.d == d }?.title.orEmpty())
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        viewModel.delete(d)
                    },
                ) {
                    Text(stringResource(R.string.lists_delete))
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NewList(
    title: TextFieldState,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            state = title,
            label = { Text(stringResource(R.string.lists_new)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            onKeyboardAction = { onCreate() },
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = onCreate, enabled = title.text.isNotBlank(), shapes = ButtonDefaults.shapes()) {
            Text(stringResource(R.string.lists_create))
        }
    }
}

@Composable
private fun memberCount(list: PeopleList): String =
    pluralStringResource(R.plurals.lists_members, list.members.size, list.members.size)

/** What the writes report, in the app's snackbar. */
@Composable
private fun ReportWrites(messages: Flow<WriteMessage>) {
    val snackbar = LocalSnackbar.current
    val texts =
        mapOf(
            WriteMessage.ReadOnly to stringResource(R.string.follow_read_only),
            WriteMessage.Queued to stringResource(R.string.follow_queued),
            WriteMessage.Failed to stringResource(R.string.follow_failed),
        )
    LaunchedEffect(messages) { messages.collect { message -> texts[message]?.let { snackbar.showSnackbar(it) } } }
}
