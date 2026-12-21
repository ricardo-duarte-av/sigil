package pt.aguiarvieira.sigil.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * An account's avatar, clipped to its [Sigil] shape. While [interactionSource] is pressed — or
 * whenever [rounded] is set, e.g. on the way into a profile — the shape morphs into a circle on
 * the theme's spatial spring. Without a picture the shape is filled with the sigil's own tone and
 * shows the first letter of [name]; with a [picture], that's also what shows while it loads (or if
 * it fails).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SigilAvatar(
    key: PublicKey,
    modifier: Modifier = Modifier,
    name: String? = null,
    picture: String? = null,
    size: Dp = 48.dp,
    rounded: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) {
    val sigil = remember(key) { Sigil.of(key) }
    val dark = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE
    val (container, content) = remember(sigil, dark) { sigil.colors(dark) }
    val pressed = interactionSource?.collectIsPressedAsState()?.value ?: false
    val progress by animateFloatAsState(
        targetValue = if (rounded || pressed) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "sigilMorph",
    )
    val shape = remember(sigil, progress) { MorphShape(sigil.toCircle, progress) }

    Box(
        modifier =
            modifier
                .size(size)
                .clip(shape)
                .background(container)
                .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val initial = name?.firstOrNull { it.isLetterOrDigit() }?.uppercase()
        if (initial != null) {
            val fontSize = (size.value * INITIAL_SCALE).sp
            Text(
                text = initial,
                color = content,
                style = MaterialTheme.typography.titleMediumEmphasized.copy(lineHeightStyle = CENTERED),
                fontSize = fontSize,
                lineHeight = fontSize,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (picture != null) {
            AsyncImage(
                model = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

private const val DARK_LUMINANCE = 0.5f
private const val INITIAL_SCALE = 0.42f
private val CENTERED = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)
