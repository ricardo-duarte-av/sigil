package pt.aguiarvieira.sigil.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** A note in its thread; [author] (hex) helps find it on the author's relays. */
@Serializable data class NoteKey(
    val id: String,
    val author: String?,
) : NavKey

/** Anyone's profile, by hex public key. */
@Serializable data class UserKey(
    val pubkey: String,
) : NavKey

/** Relay settings (M2). */
@Serializable data object RelaysKey : NavKey
