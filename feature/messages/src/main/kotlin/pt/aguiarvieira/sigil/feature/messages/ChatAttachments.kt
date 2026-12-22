package pt.aguiarvieira.sigil.feature.messages

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.ui.StreamPlayer
import java.io.File

/** Where a file message stands: fetching and decrypting, ready, or not to be had. */
private sealed interface Opening {
    data object Loading : Opening

    data class Ready(
        val file: File,
    ) : Opening

    data object Failed : Opening
}

/**
 * A file message's photo or video, fetched and decrypted on the phone ([open]). Videos wait for
 * a tap before they play.
 */
@Composable
internal fun AttachmentView(
    message: ChatMessage,
    open: suspend (ChatMessage) -> File?,
    modifier: Modifier = Modifier,
) {
    val attachment = message.attachment
    val opener by rememberUpdatedState(open)
    val opening by produceState<Opening>(Opening.Loading, message.id) {
        value = opener(message)?.let(Opening::Ready) ?: Opening.Failed
    }
    val width = attachment?.width
    val height = attachment?.height
    val ratio =
        if (width != null && height != null && height > 0) {
            (width.toFloat() / height).coerceIn(MIN_RATIO, MAX_RATIO)
        } else {
            DEFAULT_RATIO
        }
    Box(
        modifier
            .width(ATTACHMENT_WIDTH)
            .aspectRatio(ratio)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        when (val state = opening) {
            Opening.Loading -> {
                SigilLoadingIndicator(Modifier.size(40.dp))
            }

            Opening.Failed -> {
                Text(
                    stringResource(
                        if (attachment ==
                            null
                        ) {
                            R.string.chat_file_unsupported
                        } else {
                            R.string.chat_file_failed
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }

            is Opening.Ready -> {
                if (attachment?.isVideo == true) {
                    Video(state.file)
                } else {
                    AsyncImage(
                        model = state.file,
                        contentDescription = stringResource(R.string.chat_photo),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Video(file: File) {
    var playing by rememberSaveable(file.path) { mutableStateOf(false) }
    if (playing) {
        StreamPlayer(Uri.fromFile(file).toString(), Modifier.fillMaxSize().background(Color.Black))
    } else {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable { playing = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.chat_play),
                tint = Color.White,
                modifier = Modifier.size(48.dp),
            )
        }
    }
}

/** Reactions to a message, by emoji with counts; the account's own is highlighted. */
@Composable
internal fun MessageReactions(
    message: ChatMessage,
    modifier: Modifier = Modifier,
) {
    if (message.reactions.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        message.reactions.entries.sortedByDescending { it.value }.forEach { (emoji, count) ->
            val mine = emoji == message.myReaction
            Surface(
                color =
                    if (mine) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    if (count > 1) "$emoji $count" else emoji,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private val ATTACHMENT_WIDTH = 240.dp
private const val DEFAULT_RATIO = 4f / 3f
private const val MIN_RATIO = 0.5f
private const val MAX_RATIO = 2f
