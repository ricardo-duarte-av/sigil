package pt.aguiarvieira.sigil

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.vitorpamplona.quartz.nip55AndroidSigner.client.NostrSignerExternal

/**
 * Lets the NIP-55 signer app ask the user: while this is composed, signing requests that need
 * approval open the signer's screen from this activity, and its answer goes back to the signer.
 */
@Composable
fun SignerBridge(signer: NostrSignerExternal?) {
    if (signer == null) return
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            result.data?.let(signer::newResponse)
        }
    DisposableEffect(signer, launcher) {
        val launch: (Intent) -> Unit = { launcher.launch(it) }
        signer.registerForegroundLauncher(launch)
        onDispose { signer.unregisterForegroundLauncher(launch) }
    }
}
