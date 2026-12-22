package pt.aguiarvieira.sigil.feature.profile

import android.content.ClipData
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar

/**
 * The built-in key: back it up as an ncryptsec, reveal the nsec to move it to a signer app, or
 * delete it. Screenshots and the recents thumbnail are blocked while this screen is open.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KeyRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: KeyViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmReveal by rememberSaveable { mutableStateOf(false) }
    var confirmForget by rememberSaveable { mutableStateOf(false) }
    SecureWindow()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.key_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(stringResource(R.string.key_intro), style = MaterialTheme.typography.bodyLarge)
            Section(stringResource(R.string.key_backup_title), stringResource(R.string.key_backup_explain)) {
                BackupForm(state, viewModel.password, viewModel.confirm, viewModel::createBackup)
            }
            Section(stringResource(R.string.key_move_title), stringResource(R.string.key_move_explain)) {
                val nsec = state.nsec
                if (nsec == null) {
                    OutlinedButton(onClick = { confirmReveal = true }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.key_reveal))
                    }
                } else {
                    SecretText(nsec)
                    TextButton(onClick = viewModel::hideNsec) { Text(stringResource(R.string.key_hide)) }
                }
            }
            Section(stringResource(R.string.key_forget_title), stringResource(R.string.key_forget_explain)) {
                Button(
                    onClick = { confirmForget = true },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.key_forget))
                }
            }
        }
    }

    if (confirmReveal) {
        Confirm(R.string.key_reveal_confirm_title, R.string.key_reveal_confirm, onDismiss = { confirmReveal = false }) {
            confirmReveal = false
            viewModel.revealNsec()
        }
    }
    if (confirmForget) {
        Confirm(R.string.key_forget_confirm_title, R.string.key_forget_confirm, onDismiss = { confirmForget = false }) {
            confirmForget = false
            viewModel.forget()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackupForm(
    state: KeyState,
    password: TextFieldState,
    confirm: TextFieldState,
    onCreate: () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val backup = state.backup
    if (backup != null) {
        SecretText(backup)
        return@Column
    }
    val min = KeyViewModel.MIN_PASSWORD
    val problem =
        when (state.passwordProblem) {
            PasswordProblem.TooShort -> stringResource(R.string.key_password_short, min)
            PasswordProblem.Mismatch -> stringResource(R.string.key_password_mismatch)
            null -> null
        }
    OutlinedSecureTextField(
        state = password,
        label = { Text(stringResource(R.string.key_password, min)) },
        isError = state.passwordProblem == PasswordProblem.TooShort,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedSecureTextField(
        state = confirm,
        label = { Text(stringResource(R.string.key_password_confirm)) },
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
    )
    FilledTonalButton(onClick = onCreate, enabled = !state.working, shapes = ButtonDefaults.shapes()) {
        if (state.working) {
            SigilLoadingIndicator(
                Modifier.size(24.dp)
            )
        } else {
            Text(stringResource(R.string.key_backup_create))
        }
    }
}

@Composable
private fun Section(
    title: String,
    explanation: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
        Text(
            explanation,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

/** A secret shown in a monospace block, with a copy button that marks the clip as sensitive. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SecretText(secret: String) =
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val clipboard = LocalClipboard.current
        val snackbar = LocalSnackbar.current
        val scope = rememberCoroutineScope()
        val copied = stringResource(R.string.key_copied)
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.large) {
            SelectionContainer(Modifier.padding(16.dp)) {
                Text(secret, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
            }
        }
        FilledTonalButton(
            onClick = {
                scope.launch {
                    val clip = ClipData.newPlainText("key", secret)
                    // ClipDescription.EXTRA_IS_SENSITIVE (API 33): keeps the preview out of the clipboard UI.
                    clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
                    clipboard.setClipEntry(clip.toClipEntry())
                    snackbar.showSnackbar(copied)
                }
            },
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(stringResource(R.string.key_copy))
        }
    }

@Composable
private fun Confirm(
    title: Int,
    text: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(text)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** FLAG_SECURE while composed: no screenshots, no screen recording, blank recents thumbnail. */
@Composable
private fun SecureWindow() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
