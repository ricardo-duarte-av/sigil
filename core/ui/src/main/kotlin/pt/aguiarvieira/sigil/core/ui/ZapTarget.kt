package pt.aguiarvieira.sigil.core.ui

import androidx.compose.runtime.staticCompositionLocalOf
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/** Who (and, for a note, what) a zap goes to. */
data class ZapTarget(
    val recipient: PublicKey,
    val noteId: String? = null,
)

/** Opens the zap sheet. Provided once by the app, like [LocalOpenHashtag]. */
val LocalOpenZap = staticCompositionLocalOf<(ZapTarget) -> Unit> { {} }
