package pt.aguiarvieira.sigil.core.designsystem.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme

/** Brand seed: a deep indigo-violet, used whenever the wallpaper-derived scheme is off or unavailable. */
val SigilSeed = Color(0xFF4F3CC9)

/**
 * Root theme. [MaterialExpressiveTheme] gives every screen the expressive motion scheme (spatial
 * springs with overshoot), the expanded shape scale and the emphasized type styles.
 *
 * Dynamic color follows the wallpaper on Android 12+. Without it (older devices, the setting off,
 * screenshot tests) the scheme is generated from [SigilSeed] with TonalSpot, the style Android
 * itself uses for wallpaper colour. [amoled] darkens the dark scheme's surfaces to true black.
 * [reducedMotion] swaps the expressive springs for the standard, overshoot-free ones.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SigilTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    amoled: Boolean = false,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme: ColorScheme =
        if (useDynamic) {
            val context = LocalContext.current
            val scheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (darkTheme && amoled) scheme.toAmoled() else scheme
        } else {
            rememberDynamicColorScheme(
                seedColor = SigilSeed,
                isDark = darkTheme,
                isAmoled = amoled,
                style = PaletteStyle.TonalSpot,
                specVersion = ColorSpec.SpecVersion.SPEC_2025,
            )
        }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = if (reducedMotion) MotionScheme.standard() else MotionScheme.expressive(),
        typography = SigilTypography,
        content = content,
    )
}

private fun ColorScheme.toAmoled(): ColorScheme =
    copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceDim = Color.Black,
    )
