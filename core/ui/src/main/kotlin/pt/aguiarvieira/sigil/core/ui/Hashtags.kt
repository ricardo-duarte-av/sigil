package pt.aguiarvieira.sigil.core.ui

import androidx.compose.runtime.staticCompositionLocalOf
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/**
 * Opens a hashtag's feed. Provided once by the app, so every note anywhere can link its
 * `#hashtags` without each screen passing a callback down to [NoteContent].
 */
val LocalOpenHashtag = staticCompositionLocalOf<(String) -> Unit> { {} }

/** Opens a NIP-23 article (author, `d` tag), from an `naddr` link in any note. Provided by the app. */
val LocalOpenArticle = staticCompositionLocalOf<(PublicKey, String) -> Unit> { { _, _ -> } }

/** Opens an addressable event (kind, author, d): a live stream, calendar event or community. */
val LocalOpenAddress = staticCompositionLocalOf<(Int, PublicKey, String) -> Unit> { { _, _, _ -> } }
