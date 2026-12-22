package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/** The account's NIP-51 mute list: people, words and hashtags, threads. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MutedRoute(
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MutedViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = LocalSnackbar.current
    val readOnly = stringResource(R.string.follow_read_only)
    val queued = stringResource(R.string.follow_queued)
    val failed = stringResource(R.string.follow_failed)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text =
                when (message) {
                    WriteMessage.ReadOnly -> readOnly
                    WriteMessage.Queued -> queued
                    else -> failed
                }
            snackbar.showSnackbar(text)
        }
    }
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.muted_title)) },
                subtitle = { Text(stringResource(R.string.muted_subtitle)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        val enabled = state.canSign && !state.busy
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 32.dp),
        ) {
            item(key = "add") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        state = viewModel.input,
                        label = { Text(stringResource(R.string.muted_add_hint)) },
                        enabled = enabled,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        onKeyboardAction = { viewModel.add() },
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = viewModel::add, enabled = enabled) {
                        Text(stringResource(R.string.muted_add))
                    }
                }
            }
            if (state.words.isNotEmpty()) {
                item(key = "words-title") { Section(stringResource(R.string.muted_words)) }
                item(
                    key = "words"
                ) { MutedWords(state.words, state.private, enabled, onUnmute = viewModel::unmuteWord) }
            }
            if (state.people.isNotEmpty()) {
                item(key = "people-title") { Section(stringResource(R.string.muted_people)) }
                items(state.people, key = { it.key.hex }) { person ->
                    ListItem(
                        onClick = { onOpenProfile(person.key) },
                        supportingContent = person.profile?.nip05?.let { { Text(it) } },
                        overlineContent =
                            if ("p:${person.key.hex}" in state.private) {
                                { Text(stringResource(R.string.muted_private)) }
                            } else {
                                null
                            },
                        leadingContent = {
                            SigilAvatar(person.key, name = person.profile?.name, picture = person.profile?.picture)
                        },
                        trailingContent = {
                            TextButton(onClick = { viewModel.unmutePerson(person.key) }, enabled = enabled) {
                                Text(stringResource(R.string.unmute))
                            }
                        },
                    ) {
                        Text(person.profile?.name ?: person.key.shortNpub)
                    }
                }
            }
            if (state.threads.isNotEmpty()) {
                item(key = "threads-title") { Section(stringResource(R.string.muted_threads)) }
                item(key = "threads") {
                    ListItem(
                        trailingContent = {
                            TextButton(onClick = viewModel::unmuteThreads, enabled = enabled) {
                                Text(stringResource(R.string.muted_unmute_all_threads))
                            }
                        },
                    ) {
                        Text(stringResource(R.string.muted_threads_count, state.threads.size))
                    }
                }
            }
            if (state.people.isEmpty() && state.words.isEmpty() && state.threads.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.muted_none),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
        }
    }
}

/** Muted words and `#hashtags` as chips; a lock marks the private ones. */
@Composable
private fun MutedWords(
    words: List<String>,
    private: Set<String>,
    enabled: Boolean,
    onUnmute: (String) -> Unit,
) {
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        words.forEach { word ->
            val hidden = (if (word.startsWith("#")) "t:" + word.drop(1) else "word:$word") in private
            InputChip(
                selected = false,
                onClick = { onUnmute(word) },
                enabled = enabled,
                label = { Text(word) },
                leadingIcon =
                    if (hidden) {
                        {
                            Icon(
                                Icons.Outlined.Lock,
                                stringResource(R.string.muted_private),
                                Modifier.size(InputChipDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    },
                trailingIcon = { Icon(Icons.Filled.Close, stringResource(R.string.unmute)) },
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    )
}
