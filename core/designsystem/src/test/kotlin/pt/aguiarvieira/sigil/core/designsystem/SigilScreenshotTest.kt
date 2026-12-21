package pt.aguiarvieira.sigil.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.theme.SigilTheme
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SigilScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun light() = capture(dark = false, name = "sigils_light")

    @Test
    fun dark() = capture(dark = true, name = "sigils_dark")

    private fun capture(
        dark: Boolean,
        name: String,
    ) {
        val keys = sampleKeys()
        compose.setContent {
            SigilTheme(darkTheme = dark, dynamicColor = false) {
                Column(
                    Modifier.background(MaterialTheme.colorScheme.surface).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    keys.chunked(4).forEachIndexed { row, chunk ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            chunk.forEachIndexed { col, key ->
                                // Every other avatar has a name, so both fills are covered; the last row shows the morph's end.
                                SigilAvatar(
                                    key = key,
                                    size = 64.dp,
                                    name = if ((row + col) % 2 == 0) "Satoshi" else null,
                                    rounded = row == 3,
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun sampleKeys(): List<PublicKey> {
        val sha = MessageDigest.getInstance("SHA-256")
        return (0 until 16).map { i ->
            val hex = sha.digest("sigil-sample-$i".toByteArray()).joinToString("") { "%02x".format(it) }
            requireNotNull(PublicKey.parse(hex))
        }
    }
}
