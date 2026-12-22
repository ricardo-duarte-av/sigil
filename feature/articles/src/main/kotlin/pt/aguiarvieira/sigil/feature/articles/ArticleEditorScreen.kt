package pt.aguiarvieira.sigil.feature.articles

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.m3.Markdown
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/** Writes or edits a long-form article: title, summary, cover, hashtags and a Markdown body, with a preview. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArticleEditorRoute(
    d: String?,
    onBack: () -> Unit,
    onPublish: (d: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ArticleEditorViewModel =
        hiltViewModel<ArticleEditorViewModel, ArticleEditorViewModel.Factory>(key = "edit:$d") { it.create(d) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val failed = stringResource(R.string.editor_failed)
    val readOnly = stringResource(R.string.editor_read_only)
    val uploadFailed = stringResource(R.string.editor_upload_failed)
    val published by rememberUpdatedState(onPublish)
    LaunchedEffect(state.published) { state.published?.let(published) }
    LaunchedEffect(state.problem) {
        when (state.problem) {
            null, WriteMessage.Queued -> {}

            WriteMessage.ReadOnly -> {
                snackbar.showSnackbar(readOnly)
            }

            else -> {
                snackbar.showSnackbar(failed)
            }
        }
    }
    LaunchedEffect(state.uploadFailed) { if (state.uploadFailed) snackbar.showSnackbar(uploadFailed) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let(viewModel::insertImage)
        }
    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (d == null) R.string.editor_new else R.string.editor_edit)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.article_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, enabled = !state.uploading) {
                        if (state.uploading) {
                            SigilLoadingIndicator(Modifier.size(24.dp))
                        } else {
                            Icon(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.editor_insert_image))
                        }
                    }
                    IconButton(onClick = { viewModel.preview = !viewModel.preview }) {
                        Icon(
                            if (viewModel.preview) Icons.Outlined.Edit else Icons.Outlined.Visibility,
                            stringResource(if (viewModel.preview) R.string.editor_write else R.string.editor_preview),
                        )
                    }
                    Button(
                        onClick = viewModel::publish,
                        enabled = viewModel.canPublish && !state.publishing && !state.uploading,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text(stringResource(R.string.editor_publish))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> {
                    SigilLoadingIndicator(Modifier.size(56.dp).align(Alignment.Center))
                }

                viewModel.preview -> {
                    Preview(
                        title = viewModel.title.text.toString(),
                        summary = viewModel.summary.text.toString(),
                        body = viewModel.body.text.toString(),
                    )
                }

                else -> {
                    Fields(viewModel.title, viewModel.summary, viewModel.image, viewModel.hashtags, viewModel.body)
                }
            }
        }
    }
}

@Composable
private fun Fields(
    title: TextFieldState,
    summary: TextFieldState,
    image: TextFieldState,
    hashtags: TextFieldState,
    body: TextFieldState,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            state = title,
            label = { Text(stringResource(R.string.editor_title)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = MaterialTheme.typography.titleLarge,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = summary,
            label = { Text(stringResource(R.string.editor_summary)) },
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = image,
            label = { Text(stringResource(R.string.editor_cover)) },
            placeholder = { Text("https://…") },
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = hashtags,
            label = { Text(stringResource(R.string.editor_hashtags)) },
            placeholder = { Text(stringResource(R.string.editor_hashtags_hint)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = body,
            label = { Text(stringResource(R.string.editor_body)) },
            supportingText = { Text(stringResource(R.string.editor_body_hint)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp),
        )
    }
}

@Composable
private fun Preview(
    title: String,
    summary: String,
    body: String,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        summary
            .takeIf { it.isNotBlank() }
            ?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        Markdown(
            content = body,
            modifier = Modifier.fillMaxWidth().padding(bottom = 32.dp),
            imageTransformer = Coil3ImageTransformerImpl,
        )
    }
}
