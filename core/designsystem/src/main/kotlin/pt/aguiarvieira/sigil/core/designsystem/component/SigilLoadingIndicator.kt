package pt.aguiarvieira.sigil.core.designsystem.component

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/** Shapes from the sigil palette, in an order that morphs smoothly from one to the next. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val SigilMorphs =
    listOf(
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Sunny,
        MaterialShapes.Gem,
        MaterialShapes.SoftBurst,
        MaterialShapes.Pentagon,
        MaterialShapes.Flower,
    )

/** The M3 Expressive loading indicator, morphing through the shapes people's sigils are made of. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SigilLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = LoadingIndicatorDefaults.indicatorColor,
) {
    LoadingIndicator(modifier = modifier, color = color, polygons = SigilMorphs)
}
