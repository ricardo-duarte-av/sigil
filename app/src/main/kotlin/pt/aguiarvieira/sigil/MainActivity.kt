package pt.aguiarvieira.sigil

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import pt.aguiarvieira.sigil.background.AskForNotifications
import pt.aguiarvieira.sigil.core.designsystem.theme.SigilTheme
import pt.aguiarvieira.sigil.feature.onboarding.OnboardingRoute
import pt.aguiarvieira.sigil.navigation.LaunchTarget
import pt.aguiarvieira.sigil.navigation.SigilApp

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val root: RootViewModel by viewModels()

    /** A destination asked for by the launching intent (notification tap, nostr: link), until shown. */
    private val launch = MutableStateFlow<LaunchTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { root.state.value == RootState.Loading }
        WindowCompat.enableEdgeToEdge(window)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) launch.value = LaunchTarget.from(intent)
        setContent {
            SigilTheme {
                val state by root.state.collectAsStateWithLifecycle()
                when (val current = state) {
                    RootState.Loading -> {}

                    RootState.SignedOut -> {
                        OnboardingRoute()
                    }

                    is RootState.SignedIn -> {
                        SignerBridge(root.signerLauncher(current.account))
                        BunkerAuthPages(root.bunkerAuthUrls)
                        AskForNotifications()
                        val target by launch.collectAsStateWithLifecycle()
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launch.value = LaunchTarget.from(intent)
    }
}
