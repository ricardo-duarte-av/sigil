package pt.aguiarvieira.sigil.core.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.material3.Player

/** Plays a live stream (HLS or any URL ExoPlayer takes) as soon as it's shown; tap for controls. */
@OptIn(markerClass = [UnstableApi::class, ExperimentalApi::class])
@Composable
fun StreamPlayer(
    url: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player =
        remember(url) {
            val item =
                MediaItem
                    .Builder()
                    .setUri(url)
                    .apply { if (url.contains(".m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8) }
                    .build()
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(item)
                playWhenReady = true
                prepare()
            }
        }
    DisposableEffect(player) { onDispose { player.release() } }
    var controls by remember { mutableStateOf(false) }
    Player(player = player, showControls = controls, modifier = modifier.clickable { controls = !controls })
}
