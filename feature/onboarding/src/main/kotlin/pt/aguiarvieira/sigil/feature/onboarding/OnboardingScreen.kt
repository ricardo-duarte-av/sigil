package pt.aguiarvieira.sigil.feature.onboarding

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pt.aguiarvieira.sigil.core.data.account.ImportError
import pt.aguiarvieira.sigil.core.data.account.Nip55
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.designsystem.component.MorphShape
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.ui.SavedAccounts

/**
 * First run: where the account's key lives. A signer app (NIP-55), a key kept by Sigil, a remote
 * signer (NIP-46), or just a public key to browse. With [changeSigner], the signed-in account moves
 * to another of these instead: same key, everything kept ([onBack] when done or abandoned).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingRoute(
    modifier: Modifier = Modifier,
    changeSigner: Boolean = false,
    onBack: () -> Unit = {},
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnBack by rememberUpdatedState(onBack)
    LaunchedEffect(changeSigner) { if (changeSigner) viewModel.beginChange() }
    LaunchedEffect(state.changed) { if (state.changed) currentOnBack() }
    val changing = state.changing
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        ) {
            if (changeSigner) {
                ChangeHeader(changing?.signer)
            } else {
                WelcomeHeader()
                SavedAccounts()
            }
            // Changing waits for the account, so every way in knows which key it must give. It leaves
            // out the current way, a new account and read-only (which would drop the key), and a
            // second bunker (its client key would replace the working one).
            if (!changeSigner || changing != null) {
                val current = changing?.signer
                val context = LocalContext.current
                val signerInstalled = remember { Nip55.isSignerInstalled(context) }
                SignerAppWay(signerInstalled, state, onResult = viewModel::onSignerResult, alone = !changeSigner)
                if (!changeSigner) {
                    CreateWay(
                        state,
                        viewModel.name,
                        primary = !signerInstalled,
                        onToggle = { viewModel.open(OnboardingMode.Create) },
                        onCreate = viewModel::createAccount,
                    )
                }
                if (current != Signer.Local) {
                    ImportWay(
                        state,
                        viewModel.secret,
                        viewModel.password,
                        encrypted = viewModel.secretIsEncrypted,
                        onToggle = { viewModel.open(OnboardingMode.Import) },
                        onImport = viewModel::importKey,
                    )
                }
                if (current !is Signer.Bunker) {
                    BunkerWay(
                        state,
                        viewModel.bunker,
                        onToggle = { viewModel.open(OnboardingMode.Bunker) },
                        onConnect = viewModel::connectBunker,
                    )
                }
                if (!changeSigner) {
                    ReadOnlyWay(
                        state,
                        viewModel.npub,
                        onToggle = { viewModel.open(OnboardingMode.ReadOnly) },
                        onContinue = viewModel::signInReadOnly,
                    )
                }
            }
        }
        if (changeSigner) {
            IconButton(onClick = onBack, modifier = Modifier.safeDrawingPadding().padding(4.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.onboarding_back))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WelcomeHeader(modifier: Modifier = Modifier) {
    Section(modifier) {
        MorphingSigil(Modifier.padding(top = 24.dp).size(168.dp))
        Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.displayLargeEmphasized)
        Text(
            stringResource(R.string.onboarding_tagline),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Hint(stringResource(R.string.onboarding_choose))
    }
}

/** A centred column with the screen's spacing. */
@Composable
private fun Section(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChangeHeader(
    current: Signer?,
    modifier: Modifier = Modifier,
) {
    Section(modifier) {
        MorphingSigil(Modifier.padding(top = 32.dp).size(96.dp))
        Text(
            stringResource(R.string.onboarding_change_title),
            style = MaterialTheme.typography.headlineMediumEmphasized,
            textAlign = TextAlign.Center,
        )
        Hint(stringResource(R.string.onboarding_change_explain))
        if (current == Signer.Local) Hint(stringResource(R.string.onboarding_change_local_key))
    }
}

@Composable
private fun CreateWay(
    state: OnboardingState,
    name: TextFieldState,
    primary: Boolean,
    onToggle: () -> Unit,
    onCreate: () -> Unit,
) {
    Choice(
        icon = Icons.Outlined.AddCircle,
        label = stringResource(R.string.onboarding_create),
        open = state.mode == OnboardingMode.Create,
        onClick = onToggle,
        primary = primary,
    ) {
        Hint(stringResource(R.string.onboarding_local_warning))
        Field(name, stringResource(R.string.onboarding_name_label), onGo = onCreate)
        Continue(enabled = !state.busy && name.text.isNotBlank(), busy = state.busy, onClick = onCreate)
    }
}

/** The signer-app button when one is [installed]; else, when it's the first way offered, why not. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SignerAppWay(
    installed: Boolean,
    state: OnboardingState,
    onResult: (String?, String?) -> Unit,
    alone: Boolean,
    modifier: Modifier = Modifier,
) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val parsed = if (result.resultCode == Activity.RESULT_OK) Nip55.parseResult(result.data) else null
            onResult(parsed?.first, parsed?.second)
        }
    Section(modifier) {
        if (installed) {
            Button(
                onClick = { launcher.launch(Nip55.getPublicKeyIntent()) },
                modifier = Modifier.fillMaxWidth().heightIn(min = ButtonDefaults.MediumContainerHeight),
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
            ) {
                Icon(Icons.Outlined.Key, contentDescription = null, Modifier.size(ButtonDefaults.MediumIconSize))
                Text(
                    stringResource(R.string.onboarding_signer),
                    style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Hint(stringResource(R.string.onboarding_signer_hint))
        } else if (alone) {
            Hint(stringResource(R.string.onboarding_no_signer))
        }
        if (state.signerFailed) Hint(stringResource(R.string.onboarding_signer_failed), error = true)
        if (installed && state.importError == ImportError.OtherAccount && state.mode == OnboardingMode.None) {
            Hint(stringResource(R.string.onboarding_other_account), error = true)
        }
    }
}

@Composable
private fun ImportWay(
    state: OnboardingState,
    secret: TextFieldState,
    password: TextFieldState,
    encrypted: Boolean,
    onToggle: () -> Unit,
    onImport: () -> Unit,
) {
    Choice(
        icon = Icons.Outlined.Key,
        label = stringResource(R.string.onboarding_import),
        open = state.mode == OnboardingMode.Import,
        onClick = onToggle,
    ) {
        Hint(stringResource(R.string.onboarding_local_warning))
        Field(
            secret,
            stringResource(R.string.onboarding_secret_label),
            secret = true,
            error = state.importError?.let { importErrorText(it) },
            onGo = onImport,
        )
        if (encrypted) {
            Field(password, stringResource(R.string.onboarding_password_label), secret = true, onGo = onImport)
        }
        Continue(enabled = !state.busy && secret.text.isNotBlank(), busy = state.busy, onClick = onImport)
    }
}

@Composable
private fun BunkerWay(
    state: OnboardingState,
    address: TextFieldState,
    onToggle: () -> Unit,
    onConnect: () -> Unit,
) {
    Choice(
        icon = Icons.Outlined.Cloud,
        label = stringResource(R.string.onboarding_bunker),
        open = state.mode == OnboardingMode.Bunker,
        onClick = onToggle,
    ) {
        Hint(stringResource(R.string.onboarding_bunker_hint))
        Field(
            address,
            stringResource(R.string.onboarding_bunker_label),
            error = state.importError?.let { importErrorText(it) },
            onGo = onConnect,
        )
        Continue(enabled = !state.busy && address.text.isNotBlank(), busy = state.busy, onClick = onConnect)
    }
}

@Composable
private fun ReadOnlyWay(
    state: OnboardingState,
    npub: TextFieldState,
    onToggle: () -> Unit,
    onContinue: () -> Unit,
) {
    Choice(
        icon = Icons.Outlined.Visibility,
        label = stringResource(R.string.onboarding_read_only),
        open = state.mode == OnboardingMode.ReadOnly,
        onClick = onToggle,
    ) {
        Field(
            npub,
            stringResource(R.string.onboarding_npub_label),
            error = if (state.npubError) stringResource(R.string.onboarding_npub_error) else null,
            onGo = onContinue,
        )
        Continue(enabled = npub.text.isNotBlank(), busy = false, onClick = onContinue)
    }
}

@Composable
private fun importErrorText(error: ImportError): String =
    stringResource(
        when (error) {
            ImportError.NotAKey -> R.string.onboarding_import_not_a_key
            ImportError.NeedsPassword -> R.string.onboarding_import_needs_password
            ImportError.WrongPassword -> R.string.onboarding_import_wrong_password
            ImportError.NotABunker -> R.string.onboarding_bunker_invalid
            ImportError.BunkerRefused -> R.string.onboarding_bunker_refused
            ImportError.OtherAccount -> R.string.onboarding_other_account
        },
    )

/** A secondary way in: a button that unfolds its form below it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Choice(
    icon: ImageVector,
    label: String,
    open: Boolean,
    onClick: () -> Unit,
    primary: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val inner: @Composable RowScope.() -> Unit = {
            Icon(icon, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Text(label, Modifier.padding(start = 8.dp))
        }
        val shapes = ButtonDefaults.shapes()
        if (primary) {
            FilledTonalButton(onClick = onClick, shapes = shapes, modifier = Modifier.fillMaxWidth(), content = inner)
        } else {
            OutlinedButton(onClick = onClick, shapes = shapes, modifier = Modifier.fillMaxWidth(), content = inner)
        }
        AnimatedVisibility(visible = open) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
private fun Field(
    state: TextFieldState,
    label: String,
    onGo: () -> Unit,
    secret: Boolean = false,
    error: String? = null,
) {
    val modifier = Modifier.fillMaxWidth()
    val supporting: (@Composable () -> Unit)? = error?.let { { Text(it) } }
    val keyboard = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false)
    if (secret) {
        OutlinedSecureTextField(
            state = state,
            label = { Text(label) },
            isError = error != null,
            supportingText = supporting,
            keyboardOptions = keyboard,
            onKeyboardAction = { onGo() },
            modifier = modifier,
        )
    } else {
        OutlinedTextField(
            state = state,
            label = { Text(label) },
            isError = error != null,
            supportingText = supporting,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = keyboard,
            onKeyboardAction = { onGo() },
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Continue(
    enabled: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    Button(onClick = onClick, enabled = enabled, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
        if (busy) SigilLoadingIndicator(Modifier.size(24.dp)) else Text(stringResource(R.string.onboarding_continue))
    }
}

@Composable
private fun Hint(
    text: String,
    error: Boolean = false,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** The hero: one sigil shape morphing into the next on the theme's spatial spring, slowly turning. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MorphingSigil(modifier: Modifier = Modifier) {
    val shapes =
        remember {
            listOf(
                MaterialShapes.Cookie9Sided,
                MaterialShapes.Clover4Leaf,
                MaterialShapes.Sunny,
                MaterialShapes.Gem,
                MaterialShapes.SoftBurst,
                MaterialShapes.Flower,
            )
        }
    var index by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    val rotation = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        while (true) {
            delay(HOLD_MS)
            progress.snapTo(0f)
            progress.animateTo(1f, spec)
            rotation.snapTo(rotation.value % FULL_TURN)
            index = (index + 1) % shapes.size
            progress.snapTo(0f)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            rotation.animateTo(rotation.value + QUARTER_TURN, spec)
            delay(HOLD_MS)
        }
    }
    val morph = remember(index) { Morph(shapes[index], shapes[(index + 1) % shapes.size]) }
    Box(
        modifier
            .rotate(rotation.value)
            .clip(MorphShape(morph, progress.value))
            .background(MaterialTheme.colorScheme.primaryContainer),
    )
}

private const val HOLD_MS = 1_600L
private const val QUARTER_TURN = 90f
private const val FULL_TURN = 360f
