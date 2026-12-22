package pt.aguiarvieira.sigil

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import pt.aguiarvieira.sigil.background.AskForNotifications
import pt.aguiarvieira.sigil.core.data.settings.SettingsValues
import pt.aguiarvieira.sigil.core.data.settings.ThemeMode
import pt.aguiarvieira.sigil.core.designsystem.theme.SigilTheme
import pt.aguiarvieira.sigil.core.ui.LocalMediaPolicy
import pt.aguiarvieira.sigil.core.ui.rememberMediaPolicy
import pt.aguiarvieira.sigil.feature.onboarding.OnboardingRoute
import pt.aguiarvieira.sigil.navigation.LaunchTarget
import pt.aguiarvieira.sigil.navigation.SigilApp

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val root: RootViewModel by viewModels()

    /** A destination asked for by the launching intent (notification tap, nostr: link), until shown. */
    private val launch = MutableStateFlow<LaunchTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition {
            root.state.value == RootState.Loading || root.settings.value == null
        }
        WindowCompat.enableEdgeToEdge(window)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) open(LaunchTarget.from(intent))
        setContent {
            val settings = root.settings.collectAsStateWithLifecycle().value ?: SettingsValues()
            SigilTheme(
                darkTheme =
                    when (settings.theme) {
                        ThemeMode.System -> isSystemInDarkTheme()
                        ThemeMode.Light -> false
                        ThemeMode.Dark -> true
                    },
                dynamicColor = settings.dynamicColor,
                amoled = settings.amoled,
                reducedMotion = settings.reducedMotion,
            ) {
                val state by root.state.collectAsStateWithLifecycle()
                when (val current = state) {
                    RootState.Loading -> {}

                    RootState.SignedOut -> {
                        OnboardingRoute()
                    }

                    is RootState.SignedIn -> {
                        SignerBridge(root.signerLauncher(current.account))
                        // After the bridge's own effect, so a signer app can be asked.
                        LaunchedEffect(current.account) { root.openPrivateMutes(current.account) }
                        BunkerAuthPages(root.bunkerAuthUrls)
                        AskForNotifications()
                        val target by launch.collectAsStateWithLifecycle()
                        val media = rememberMediaPolicy(settings.mediaLoading, settings.animateImages)
                        CompositionLocalProvider(LocalMediaPolicy provides media) {
                            SigilApp(
                                account = current.account.key,
                                launch = target,
                                onLaunchHandle = { launch.value = null },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(LaunchTarget.from(intent))
    }

    /** Shows [target], except a web link Sigil can't read, which goes on to the default browser. */
    private fun open(target: LaunchTarget?) {
        if (target !is LaunchTarget.Browser) {
            launch.value = target
            return
        }
        val browser =
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER).apply {
                data = target.url.toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        runCatching { startActivity(browser) }
    }
}
