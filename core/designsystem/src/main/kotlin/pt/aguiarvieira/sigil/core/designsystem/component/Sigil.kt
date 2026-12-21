package pt.aguiarvieira.sigil.core.designsystem.component

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.materialkolor.hct.Hct
import com.materialkolor.ktx.toColor
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * An account's *sigil*: a shape and a hue derived from its public key, so the same account looks
 * the same on every screen and every device, with or without a profile picture
 * (docs/DESIGN.md §4.2).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class Sigil private constructor(
    val shape: RoundedPolygon,
    private val hue: Double,
) {
    /** The shape morphing into a circle: progress 0 is the sigil, 1 the circle. */
    val toCircle: Morph by lazy { Morph(shape, MaterialShapes.Circle) }

    /** Container and content colours at this sigil's hue, following M3's container tone roles. */
    fun colors(dark: Boolean): Pair<Color, Color> {
        val containerTone = if (dark) DARK_CONTAINER_TONE else LIGHT_CONTAINER_TONE
        val contentTone = if (dark) DARK_CONTENT_TONE else LIGHT_CONTENT_TONE
        return Hct.from(hue, CHROMA, containerTone).toColor() to Hct.from(hue, CHROMA, contentTone).toColor()
    }

    companion object {
        /**
         * Shapes that stay recognisable at 24dp and read as a "badge". Deliberately excludes the
         * directional ones (arrows, fans, slanted) and the plain circle, which means "loading".
         * Appending is safe; reordering or removing changes everyone's sigil.
         */
        val Palette: List<RoundedPolygon> =
            listOf(
                MaterialShapes.Cookie4Sided,
                MaterialShapes.Cookie6Sided,
                MaterialShapes.Cookie7Sided,
                MaterialShapes.Cookie9Sided,
                MaterialShapes.Cookie12Sided,
                MaterialShapes.Clover4Leaf,
                MaterialShapes.Clover8Leaf,
                MaterialShapes.Sunny,
                MaterialShapes.VerySunny,
                MaterialShapes.Pentagon,
                MaterialShapes.Gem,
                MaterialShapes.Diamond,
                MaterialShapes.Flower,
                MaterialShapes.SoftBurst,
                MaterialShapes.SoftBoom,
                MaterialShapes.Puffy,
                MaterialShapes.PuffyDiamond,
                MaterialShapes.Ghostish,
                MaterialShapes.Square,
            )

        private const val CHROMA = 40.0
        private const val LIGHT_CONTAINER_TONE = 88.0
        private const val LIGHT_CONTENT_TONE = 12.0
        private const val DARK_CONTAINER_TONE = 32.0
        private const val DARK_CONTENT_TONE = 90.0
        private const val HEX_RADIX = 16
        private const val HUE_DEGREES = 360

        /** The sigil for [key]: shape from the key's first 4 bytes, hue from the next 4. */
        fun of(key: PublicKey): Sigil {
            val shapeBits = key.hex.substring(0, 8).toLong(HEX_RADIX)
            val hueBits = key.hex.substring(8, 16).toLong(HEX_RADIX)
            return Sigil(
                shape = Palette[(shapeBits % Palette.size).toInt()],
                hue = (hueBits % HUE_DEGREES).toDouble(),
            )
        }
    }
}

/** A [Shape] that draws [morph] at [progress], scaled to whatever it clips. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MorphShape(
    private val morph: Morph,
    private val progress: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path: Path = morph.toPath(progress)
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }

    override fun equals(other: Any?): Boolean =
        other is MorphShape && other.morph === morph && other.progress == progress

    override fun hashCode(): Int = 31 * System.identityHashCode(morph) + progress.hashCode()
}
