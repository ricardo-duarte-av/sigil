package pt.aguiarvieira.sigil.core.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator

/**
 * Choose an amount and an optional comment, then zap: the connected wallet pays it, or, with no
 * wallet connected, the invoice opens in a lightning wallet app.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ZapSheet(
    target: ZapTarget,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ZapViewModel =
        hiltViewModel(key = "zap:${target.recipient.hex}:${target.noteId}:${target.eventAddress}"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val comment = rememberTextFieldState()
    val custom = rememberTextFieldState()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val paidText = stringResource(R.string.zap_paid)
    val copiedText = stringResource(R.string.zap_invoice_copied)
    LaunchedEffect(target) { viewModel.load(target) }
    LaunchedEffect(viewModel) {
        viewModel.outcomes.collect { outcome ->
            when (outcome) {
                is ZapResult.Paid -> {
                    snackbar.showSnackbar(paidText.format(outcome.sats))
                    dismiss()
                }

                is ZapResult.PayElsewhere -> {
                    val intent = Intent(Intent.ACTION_VIEW, "lightning:${outcome.invoice}".toUri())
                    try {
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        // No wallet app: the invoice goes to the clipboard to paste wherever the user pays.
                        clipboard.setClipEntry(ClipData.newPlainText("invoice", outcome.invoice).toClipEntry())
                        snackbar.showSnackbar(copiedText)
                    }
                    dismiss()
                }
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.zap_title), style = MaterialTheme.typography.headlineSmallEmphasized)
            val address = state.address
            when {
                state.loading -> {
                    SigilLoadingIndicator(Modifier.size(48.dp))
                }

                address == null -> {
                    Text(stringResource(R.string.zap_no_address), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                else -> {
                    Text(
                        stringResource(
                            if (state.walletConnected) R.string.zap_via_wallet else R.string.zap_via_app,
                            address
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ZAP_PRESETS.forEach { sats ->
                            ToggleButton(checked = state.sats == sats, onCheckedChange = { viewModel.choose(sats) }) {
                                Text(stringResource(R.string.zap_sats, sats))
                            }
                        }
                    }
                    OutlinedTextField(
                        state = custom,
                        label = { Text(stringResource(R.string.zap_custom)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        state = comment,
                        label = { Text(stringResource(R.string.zap_comment)) },
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.error?.let { error ->
                        Text(
                            error.ifEmpty { stringResource(R.string.zap_failed) },
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    val customSats =
                        custom.text
                            .toString()
                            .toLongOrNull()
                            ?.takeIf { it > 0 }
                    val sats = customSats ?: state.sats
                    Button(
                        onClick = { scope.launch { viewModel.zap(target, sats, comment.text.toString()) } },
                        enabled = !state.busy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.busy) {
                            SigilLoadingIndicator(Modifier.size(ButtonDefaults.IconSize))
                        } else {
                            Icon(
                                Icons.Filled.Bolt,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize)
                            )
                        }
                        Text(
                            stringResource(R.string.zap_send, sats),
                            modifier = Modifier.padding(start = ButtonDefaults.IconSpacing)
                        )
                    }
                }
            }
        }
    }
}

/** The amounts offered at a tap, in sats. */
private val ZAP_PRESETS = listOf(21L, 100L, 500L, 1_000L, 5_000L, 21_000L)
