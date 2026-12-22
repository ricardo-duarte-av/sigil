package pt.aguiarvieira.sigil.feature.profile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_APP_LOCALE_SETTINGS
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
import androidx.compose.material3.ButtonGroupDefaults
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import pt.aguiarvieira.sigil.core.data.settings.MediaLoading
import pt.aguiarvieira.sigil.core.data.settings.SettingsValues
import pt.aguiarvieira.sigil.core.data.settings.ThemeMode

/**
 * App settings: appearance, media, zaps (default amount and the Wallet Connect wallet), and
 * notifications. [walletUri] is a `nostr+walletconnect://` URI a wallet app handed over.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsRoute(
    onBack: () -> Unit,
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
            item(key = "appearance") { Appearance(values, update) }
            item(key = "media") { Media(values, update) }
            item(key = "zaps") {
                Zaps(
                    state = state,
                    zapAmount = viewModel.zapAmount,
                    walletUri = viewModel.walletUri,
                    onConnect = { viewModel.connectWallet() },
                    onDisconnect = viewModel::disconnectWallet,
                )
            }
            item(key = "notifications") { NotificationSettings(values, update) }
            item(key = "language") { Language() }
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

/** A connected button group choosing one of [options]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> Choice(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes =
                    when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
            ) {
                Text(label(option), maxLines = 1)
            }
        }
    }
}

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
                OutlinedButton(onClick = onDisconnect, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.settings_wallet_disconnect))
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
