package pt.aguiarvieira.sigil

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.vitorpamplona.quartz.nip55AndroidSigner.client.NostrSignerExternal
import kotlinx.coroutines.flow.Flow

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

/** Opens the approval pages a NIP-46 bunker sends (`auth_url`) in the browser. */
@Composable
fun BunkerAuthPages(urls: Flow<String>) {
    val context = LocalContext.current
    LaunchedEffect(urls) {
        urls.collect { url ->
            val uri = url.toUri()
            if (uri.scheme == "https") {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }
        }
    }
}
