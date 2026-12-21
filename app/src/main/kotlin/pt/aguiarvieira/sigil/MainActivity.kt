package pt.aguiarvieira.sigil

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import pt.aguiarvieira.sigil.background.AskForNotifications
import pt.aguiarvieira.sigil.core.designsystem.theme.SigilTheme
import pt.aguiarvieira.sigil.feature.onboarding.OnboardingRoute
import pt.aguiarvieira.sigil.navigation.SigilApp

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val root: RootViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { root.state.value == RootState.Loading }
        WindowCompat.enableEdgeToEdge(window)
        super.onCreate(savedInstanceState)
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
                        SigilApp(account = current.account.key)
                    }
                }
            }
        }
    }
}
