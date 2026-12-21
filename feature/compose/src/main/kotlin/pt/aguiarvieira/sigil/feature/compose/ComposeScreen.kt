package pt.aguiarvieira.sigil.feature.compose

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/**
 * Writing a note: new, a reply to [replyTo], or a quote of [quote]. Once sent it closes through
 * [onDone] with what to tell the user, for the caller to show after this screen is gone.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ComposeRoute(
    replyTo: String?,
    quote: String?,
    quoteAuthor: String?,
    onDone: (message: String?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ComposeViewModel =
        hiltViewModel<ComposeViewModel, ComposeViewModel.Factory>(key = "$replyTo/$quote") {
            it.create(replyTo, quote, quoteAuthor)
        },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val focus = remember { FocusRequester() }
    val messages =
        mapOf(
            WriteMessage.ReadOnly to stringResource(R.string.compose_read_only),
            WriteMessage.Queued to stringResource(R.string.compose_queued),
            WriteMessage.Failed to stringResource(R.string.compose_failed),
            WriteMessage.Reposted to "",
        )
    val resources = LocalResources.current
    val close by rememberUpdatedState(onDone)

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(result) {
        when (val done = result) {
            null -> {}

            is ComposeResult.Sent -> {
                val outcome = done.outcome
                close(
                    if (outcome.queued) {
                        messages.getValue(WriteMessage.Queued)
                    } else {
                        resources.getString(R.string.compose_posted, outcome.accepted, outcome.tried)
                    },
                )
            }

            is ComposeResult.NotSent -> {
                viewModel.result.value = null
                snackbar.showSnackbar(messages.getValue(done.message))
            }
        }
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            when {
                                replyTo != null -> R.string.compose_reply
                                quote != null -> R.string.compose_quote
                                else -> R.string.compose_new
                            },
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onDone(null) }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.compose_close))
                    }
                },
                actions = {
                    Button(
                        onClick = viewModel::post,
                        enabled = state.canWrite && !state.sending && viewModel.text.text.isNotBlank(),
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        AnimatedContent(state.sending, label = "post") { sending ->
                            if (sending) {
                                LoadingIndicator(Modifier.size(LOADING_SIZE), color = LocalContentColor.current)
                            } else {
                                Text(stringResource(R.string.compose_post))
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.replyingTo?.let { parent ->
                NoteCard(note = parent, onOpenNote = { _, _ -> }, onOpenProfile = {})
            }
            if (!state.canWrite) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.compose_read_only), Modifier.padding(16.dp))
                }
            }
            TextField(
                state = viewModel.text,
                placeholder = { Text(stringResource(R.string.compose_hint)) },
                textStyle = MaterialTheme.typography.bodyLarge,
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
    }
}

private val LOADING_SIZE = 24.dp
