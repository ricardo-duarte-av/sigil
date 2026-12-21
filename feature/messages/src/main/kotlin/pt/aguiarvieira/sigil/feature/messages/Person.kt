package pt.aguiarvieira.sigil.feature.messages

import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/** Someone in a conversation, with what the cache knows of their profile. */
data class Person(
    val key: PublicKey,
    val name: String?,
    val picture: String?,
)

internal fun person(
    hex: String,
    profiles: Map<String, Profile>,
): Person? {
    val key = PublicKey.parse(hex) ?: return null
    val profile = profiles[hex]
    return Person(key, profile?.name ?: profile?.handle, profile?.picture)
}

/** The other participants of a room key (see `Nip17.room`). */
internal fun roomMembers(room: String): List<String> = room.split(',').filter { it.isNotEmpty() }
