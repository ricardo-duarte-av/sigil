package pt.aguiarvieira.sigil.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Opens a hashtag's feed. Provided once by the app, so every note anywhere can link its
 * `#hashtags` without each screen passing a callback down to [NoteContent].
 */
val LocalOpenHashtag = staticCompositionLocalOf<(String) -> Unit> { {} }
