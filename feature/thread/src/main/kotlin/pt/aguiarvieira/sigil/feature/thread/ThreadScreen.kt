package pt.aguiarvieira.sigil.feature.thread

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.NoteInteractions
import pt.aguiarvieira.sigil.core.ui.rememberNoteInteractions

/** A note in its thread: the root first, replies in time order, the opened note emphasized. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThreadRoute(
    noteId: String,
    author: String?,
    onBack: () -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ThreadViewModel =
        hiltViewModel<ThreadViewModel, ThreadViewModel.Factory>(key = noteId) { it.create(noteId, author) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ThreadScreen(
        state = state,
        interactions = rememberNoteInteractions(onReply = onReply, onQuote = onQuote),
        onBack = onBack,
        onOpenNote = onOpenNote,
        onOpenProfile = onOpenProfile,
        modifier = modifier,
    )
}

/** The thread as [state] has it: no view model, so previews and screenshot tests can draw it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThreadScreen(
    state: ThreadState,
    interactions: NoteInteractions?,
    onBack: () -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.thread_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.notes, key = { it.id }) { note ->
                NoteCard(
                    note = note,
                    onOpenNote = { id, by -> if (id != state.focusId) onOpenNote(id, by) },
                    onOpenProfile = onOpenProfile,
                    emphasized = note.id == state.focusId,
                    interactions = interactions,
                    modifier = Modifier.animateItem(),
                )
            }
            if (state.loading) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        SigilLoadingIndicator(Modifier.size(56.dp))
                    }
                }
            } else if (state.notes.isEmpty()) {
                item(key = "missing") {
                    Text(
                        stringResource(R.string.thread_not_found),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
            }
        }
    }
}
