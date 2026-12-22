package pt.aguiarvieira.sigil.core.nostr

import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub

/** A note's text, split into what renders differently. */
sealed interface ContentPart {
    data class Text(
        val text: String,
    ) : ContentPart

    data class Link(
        val url: String,
    ) : ContentPart

    /** An image URL: shown as the image, not as text. */
    data class Image(
        val url: String,
    ) : ContentPart

    /** A video URL: shown as a player, not as text. */
    data class Video(
        val url: String,
    ) : ContentPart

    /** NIP-21/27 `nostr:npub…` / `nostr:nprofile…`. */
    data class Mention(
        val key: PublicKey,
        val raw: String,
    ) : ContentPart

    /** NIP-21/27 `nostr:note…` / `nostr:nevent…`: a quoted note. */
    data class Quote(
        val noteId: String,
        val author: PublicKey?,
        val raw: String,
    ) : ContentPart
}

/** Splits note content into text, links, images, mentions and quotes (NIP-21, NIP-27). */
object NostrContent {
    private val TOKEN =
        Regex(
            """(nostr:(?:npub1|nprofile1|note1|nevent1)[02-9ac-hj-np-z]+)|(https?://[^\s<>"]+[^\s<>".,;:!?)\]'])""",
            RegexOption.IGNORE_CASE,
        )
    private val IMAGE = Regex("""\.(?:jpe?g|png|gif|webp|avif|heic)(?:\?.*)?$""", RegexOption.IGNORE_CASE)
    private val VIDEO = Regex("""\.(?:mp4|webm|mov|m4v|m3u8)(?:\?.*)?$""", RegexOption.IGNORE_CASE)

    /**
     * [media] (the note's `imeta`) tells what a URL is when its name doesn't: Blossom URLs, for
     * one, are often a bare hash.
     */
    fun parse(
        content: String,
        media: Map<String, MediaMeta> = emptyMap(),
    ): List<ContentPart> {
        val parts = mutableListOf<ContentPart>()
        var cursor = 0
        TOKEN.findAll(content).forEach { match ->
            if (match.range.first > cursor) parts += ContentPart.Text(content.substring(cursor, match.range.first))
            parts += token(match.value, media)
            cursor = match.range.last + 1
        }
        if (cursor < content.length) parts += ContentPart.Text(content.substring(cursor))
        return merge(parts)
    }

    private fun token(
        raw: String,
        media: Map<String, MediaMeta>,
    ): ContentPart {
        if (!raw.startsWith("nostr:", ignoreCase = true)) return web(raw, media[raw])
        val entity = runCatching { Nip19Parser.uriToRoute(raw)?.entity }.getOrNull()
        return when (entity) {
            is NPub -> PublicKey.parse(entity.hex)?.let { ContentPart.Mention(it, raw) }
            is NProfile -> PublicKey.parse(entity.hex)?.let { ContentPart.Mention(it, raw) }
            is NNote -> ContentPart.Quote(entity.hex, null, raw)
            is NEvent -> ContentPart.Quote(entity.hex, entity.author?.let(PublicKey::parse), raw)
            else -> null
        } ?: ContentPart.Text(raw)
    }

    private fun web(
        url: String,
        meta: MediaMeta?,
    ): ContentPart =
        when {
            meta?.isVideo == true -> ContentPart.Video(url)
            meta?.isImage == true -> ContentPart.Image(url)
            VIDEO.containsMatchIn(url) -> ContentPart.Video(url)
            IMAGE.containsMatchIn(url) -> ContentPart.Image(url)
            else -> ContentPart.Link(url)
        }

    /** Joins neighbouring text parts (a token that failed to decode falls back to text). */
    private fun merge(parts: List<ContentPart>): List<ContentPart> =
        parts.fold(mutableListOf()) { acc, part ->
            val last = acc.lastOrNull()
            if (part is ContentPart.Text && last is ContentPart.Text) {
                acc[acc.lastIndex] = ContentPart.Text(last.text + part.text)
            } else {
                acc += part
            }
            acc
        }
}
