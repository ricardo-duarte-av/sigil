package pt.aguiarvieira.sigil.feature.profile

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_APP_LOCALE_SETTINGS
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.Nip55
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.data.settings.MediaLoading
import pt.aguiarvieira.sigil.core.data.settings.SettingsValues
import pt.aguiarvieira.sigil.core.data.settings.ThemeMode

/**
 * App settings: how the account signs, appearance, media, zaps (default amount and the Wallet Connect wallet), and
 * notifications, privacy. [walletUri] is a `nostr+walletconnect://` URI a wallet app handed over.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onChangeSigner: () -> Unit,
    onOpenWallet: () -> Unit,
    modifier: Modifier = Modifier,
    walletUri: String? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    LaunchedEffect(walletUri) { walletUri?.let(viewModel::connectWallet) }
    val values = state.values
    val update = viewModel::update
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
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
                PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom =
                        padding.calculateBottomPadding() + 32.dp
                ),
        ) {
            item(key = "signing") {
                Signing(
                    state.account,
                    state.permissions,
                    onPermissionsAnswer = viewModel::onPermissionsAnswer,
                    onChangeSigner = onChangeSigner,
                )
            }
            item(key = "appearance") { Appearance(values, update) }
            item(key = "media") { Media(values, update) }
            item(key = "zaps") {
                Zaps(
                    state = state,
                    zapAmount = viewModel.zapAmount,
                    walletUri = viewModel.walletUri,
                    onConnect = { viewModel.connectWallet() },
                    onDisconnect = viewModel::disconnectWallet,
                    onOpenWallet = onOpenWallet,
                )
            }
            item(key = "notifications") { NotificationSettings(values, update) }
            item(key = "privacy") { Privacy(values, update) }
            item(key = "language") { Language() }
            item(key = "links") { WebLinks() }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    supporting: String? = null,
) {
    ListItem(
        onClick = { onChange(!checked) },
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.semantics { role = Role.Switch },
    ) {
        Text(title)
    }
}

/** A single-choice segmented button: one of [options], the selected one checked. */
@Composable
private fun <T> Choice(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
            ) {
                Text(label(option), maxLines = 1)
            }
        }
    }
}

/**
 * How the account signs, and changing it. A signer-app account can ask its app again for every
 * permission Sigil needs ([SignerPermissions]), so the app stops prompting for each new kind.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Signing(
    account: Account?,
    permissions: PermissionsAnswer?,
    onPermissionsAnswer: (String?) -> Unit,
    onChangeSigner: () -> Unit,
) {
    val signer = account?.signer ?: return
    val context = LocalContext.current
    val app = (signer as? Signer.External)?.let { remember(it.packageName) { appLabel(context, it.packageName) } }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            onPermissionsAnswer(
                if (result.resultCode ==
                    Activity.RESULT_OK
                ) {
                    Nip55.parseResult(result.data)?.first
                } else {
                    null
                }
            )
        }
    Column {
        Section(stringResource(R.string.settings_signing))
        Text(
            when (signer) {
                is Signer.External -> stringResource(R.string.settings_signing_external, app.orEmpty())
                Signer.Local -> stringResource(R.string.settings_signing_local)
                is Signer.Bunker -> stringResource(R.string.settings_signing_bunker)
                Signer.ReadOnly -> stringResource(R.string.settings_signing_read_only)
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (signer is Signer.External) {
                Text(
                    stringResource(R.string.settings_signer_permissions_hint, app.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = { runCatching { launcher.launch(Nip55.getPublicKeyIntent(signer.packageName)) } },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.settings_signer_permissions))
                }
                permissions?.let { answer ->
                    Text(
                        when (answer) {
                            PermissionsAnswer.Sent -> {
                                stringResource(R.string.settings_signer_permissions_sent, app.orEmpty())
                            }

                            PermissionsAnswer.OtherAccount -> {
                                stringResource(R.string.settings_signer_permissions_other, app.orEmpty())
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color =
                            if (answer == PermissionsAnswer.Sent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                    )
                }
            }
            OutlinedButton(onClick = onChangeSigner, shapes = ButtonDefaults.shapes()) {
                Text(
                    stringResource(
                        if (signer == Signer.ReadOnly) R.string.settings_add_key else R.string.settings_change_signer,
                    ),
                )
            }
        }
    }
}

/** A signer app's name, or its package when it has none to show. */
private fun appLabel(
    context: Context,
    packageName: String,
): String =
    runCatching {
        val manager = context.packageManager
        manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

@Composable
private fun Appearance(
    values: SettingsValues,
    update: ((SettingsValues) -> SettingsValues) -> Unit,
) {
    Column {
        Section(stringResource(R.string.settings_appearance))
        Choice(
            ThemeMode.entries,
            values.theme,
            label = {
                when (it) {
                    ThemeMode.System -> stringResource(R.string.settings_theme_system)
                    ThemeMode.Light -> stringResource(R.string.settings_theme_light)
                    ThemeMode.Dark -> stringResource(R.string.settings_theme_dark)
                }
            },
        ) { mode -> update { it.copy(theme = mode) } }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow(
                stringResource(R.string.settings_dynamic_color),
                values.dynamicColor,
                { on -> update { it.copy(dynamicColor = on) } },
                stringResource(R.string.settings_dynamic_color_hint),
            )
        }
        SwitchRow(
            stringResource(R.string.settings_amoled),
            values.amoled,
            { on -> update { it.copy(amoled = on) } },
            stringResource(R.string.settings_amoled_hint),
        )
        SwitchRow(
            stringResource(R.string.settings_reduced_motion),
            values.reducedMotion,
            { on -> update { it.copy(reducedMotion = on) } },
        )
    }
}

@Composable
private fun Media(
    values: SettingsValues,
    update: ((SettingsValues) -> SettingsValues) -> Unit,
) {
    Column {
        Section(stringResource(R.string.settings_media))
        Text(
            stringResource(R.string.settings_media_loading),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Choice(
            MediaLoading.entries,
            values.mediaLoading,
            label = {
                when (it) {
                    MediaLoading.Always -> stringResource(R.string.settings_media_always)
                    MediaLoading.WifiOnly -> stringResource(R.string.settings_media_wifi)
                    MediaLoading.Never -> stringResource(R.string.settings_media_tap)
                }
            },
        ) { choice -> update { it.copy(mediaLoading = choice) } }
        SwitchRow(
            stringResource(R.string.settings_animate),
            values.animateImages,
            { on -> update { it.copy(animateImages = on) } },
            stringResource(R.string.settings_animate_hint),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Zaps(
    state: SettingsState,
    zapAmount: TextFieldState,
    walletUri: TextFieldState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenWallet: () -> Unit,
) {
    Column {
        Section(stringResource(R.string.settings_zaps))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                state = zapAmount,
                label = { Text(stringResource(R.string.settings_zap_default)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            val wallet = state.wallet
            if (wallet != null) {
                Text(
                    stringResource(R.string.settings_wallet_connected, wallet.lud16 ?: wallet.relay),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onOpenWallet, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.settings_wallet_open))
                    }
                    OutlinedButton(onClick = onDisconnect, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.settings_wallet_disconnect))
                    }
                }
            } else {
                Text(
                    stringResource(R.string.settings_wallet_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    state = walletUri,
                    label = { Text(stringResource(R.string.settings_wallet_uri)) },
                    isError = state.walletError,
                    supportingText =
                        if (state.walletError) {
                            { Text(stringResource(R.string.settings_wallet_invalid)) }
                        } else {
                            null
                        },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(onClick = onConnect, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.settings_wallet_connect))
                }
            }
        }
    }
}

@Composable
private fun NotificationSettings(
    values: SettingsValues,
    update: ((SettingsValues) -> SettingsValues) -> Unit,
) {
    Column {
        Section(stringResource(R.string.settings_notifications))
        SwitchRow(
            stringResource(R.string.settings_live),
            values.liveNotifications,
            { on -> update { it.copy(liveNotifications = on) } },
            stringResource(R.string.settings_live_hint),
        )
        SwitchRow(
            stringResource(R.string.settings_background),
            values.backgroundChecks,
            { on -> update { it.copy(backgroundChecks = on) } },
            stringResource(R.string.settings_background_hint),
        )
        SwitchRow(
            stringResource(R.string.settings_notify_messages),
            values.notifyMessages,
            { on -> update { it.copy(notifyMessages = on) } },
        )
        SwitchRow(
            stringResource(R.string.settings_notify_replies),
            values.notifyReplies,
            { on -> update { it.copy(notifyReplies = on) } },
        )
        SwitchRow(
            stringResource(R.string.settings_notify_activity),
            values.notifyActivity,
            { on -> update { it.copy(notifyActivity = on) } },
        )
    }
}

@Composable
private fun Privacy(
    values: SettingsValues,
    update: ((SettingsValues) -> SettingsValues) -> Unit,
) {
    Column {
        Section(stringResource(R.string.settings_privacy))
        SwitchRow(
            stringResource(R.string.settings_private_mutes),
            values.privateMutes,
            { on -> update { it.copy(privateMutes = on) } },
            stringResource(R.string.settings_private_mutes_hint),
        )
        SwitchRow(
            stringResource(R.string.settings_private_bookmarks),
            values.privateBookmarks,
            { on -> update { it.copy(privateBookmarks = on) } },
            stringResource(R.string.settings_private_bookmarks_hint),
        )
    }
}

/** Android 13+ keeps a language per app; older versions follow the system's. */
@Composable
private fun Language() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    Column {
        Section(stringResource(R.string.settings_language))
        ListItem(
            onClick = {
                context.startActivity(
                    Intent(ACTION_APP_LOCALE_SETTINGS).setData(Uri.fromParts("package", context.packageName, null)),
                )
            },
            supportingContent = { Text(stringResource(R.string.settings_language_hint)) },
        ) {
            Text(stringResource(R.string.settings_language_open))
        }
    }
}

/**
 * Nostr web apps' links (njump.me, primal.net…) can't be verified as Sigil's, so Android opens them
 * here only once the user adds them on its *Open by default* page (Android 12+).
 */
@Composable
private fun WebLinks() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val context = LocalContext.current
    Column {
        Section(stringResource(R.string.settings_links))
        ListItem(
            onClick = {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS)
                        .setData(Uri.fromParts("package", context.packageName, null)),
                )
            },
            supportingContent = { Text(stringResource(R.string.settings_links_hint)) },
        ) {
            Text(stringResource(R.string.settings_links_open))
        }
    }
}
