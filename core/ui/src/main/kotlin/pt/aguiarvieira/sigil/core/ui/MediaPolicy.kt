package pt.aguiarvieira.sigil.core.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import pt.aguiarvieira.sigil.core.data.settings.MediaLoading

/** How note media behaves: whether it loads by itself, and whether animated images move. */
data class MediaPolicy(
    val autoLoad: Boolean = true,
    val animate: Boolean = true,
)

val LocalMediaPolicy = staticCompositionLocalOf { MediaPolicy() }

/** The policy for [loading], following the connection: "on Wi‑Fi" means on any unmetered network. */
@Composable
fun rememberMediaPolicy(
    loading: MediaLoading,
    animate: Boolean,
): MediaPolicy {
    val context = LocalContext.current
    var unmetered by remember { mutableStateOf(isUnmetered(context)) }
    DisposableEffect(loading) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) {
                    unmetered = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                }
            }
        if (loading == MediaLoading.WifiOnly) manager.registerDefaultNetworkCallback(callback)
        onDispose { if (loading == MediaLoading.WifiOnly) manager.unregisterNetworkCallback(callback) }
    }
    val autoLoad =
        when (loading) {
            MediaLoading.Always -> true
            MediaLoading.WifiOnly -> unmetered
            MediaLoading.Never -> false
        }
    return remember(autoLoad, animate) { MediaPolicy(autoLoad, animate) }
}

private fun isUnmetered(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}
