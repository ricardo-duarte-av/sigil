package pt.aguiarvieira.sigil.core.nostr

import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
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

    /** A `#hashtag`; [tag] is lowercased, as `t` tags are. */
    data class Hashtag(
        val tag: String,
        val raw: String,
    ) : ContentPart

    /** NIP-21/27 `nostr:note…` / `nostr:nevent…`: a quoted note. */
    data class Quote(
        val noteId: String,
        val author: PublicKey?,
        val raw: String,
    ) : ContentPart

    /** NIP-21/27 `nostr:naddr…` naming a NIP-23 long-form article. */
    data class Article(
        val author: PublicKey,
        val d: String,
        val raw: String,
    ) : ContentPart

    /**
     * NIP-21/27 `nostr:naddr…` naming another addressable event Sigil opens: a live stream, a
     * calendar event or a community ([NostrContent.OPENED_KINDS]).
     */
    data class Address(
        val kind: Int,
        val author: PublicKey,
        val d: String,
        val raw: String,
    ) : ContentPart
}

/** Splits note content into text, links, images, hashtags, mentions and quotes (NIP-21, NIP-27). */
object NostrContent {
    /** NIP-23 long-form content. */
    const val KIND_ARTICLE = 30023

    /** NIP-53 live events, NIP-52 calendar events (date and time based), NIP-72 communities. */
    const val KIND_LIVE = 30311
    const val KIND_CALENDAR_DATE = 31922
    const val KIND_CALENDAR_TIME = 31923
    const val KIND_COMMUNITY = 34550
    val OPENED_KINDS = setOf(KIND_LIVE, KIND_CALENDAR_DATE, KIND_CALENDAR_TIME, KIND_COMMUNITY)
    private val TOKEN =
        Regex(
            """(nostr:(?:npub1|nprofile1|note1|nevent1|naddr1)[02-9ac-hj-np-z]+)""" +
                """|(https?://[^\s<>"]+[^\s<>".,;:!?)\]'])""" +
                // The same hashtags NoteTags tags: not inside a word, a URL fragment or an HTML entity.
                """|((?<![\p{L}\p{N}_&/#])#[\p{L}\p{N}_]{1,64})""",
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
        if (raw.startsWith("#")) return hashtag(raw)
        if (!raw.startsWith("nostr:", ignoreCase = true)) return web(raw, media[raw])
        val entity = runCatching { Nip19Parser.uriToRoute(raw)?.entity }.getOrNull()
        return when (entity) {
            is NPub -> {
                PublicKey.parse(entity.hex)?.let { ContentPart.Mention(it, raw) }
            }

            is NProfile -> {
                PublicKey.parse(entity.hex)?.let { ContentPart.Mention(it, raw) }
            }

            is NNote -> {
                ContentPart.Quote(entity.hex, null, raw)
            }

            is NEvent -> {
                ContentPart.Quote(entity.hex, entity.author?.let(PublicKey::parse), raw)
            }

            is NAddress -> {
                PublicKey.parse(entity.author)?.let { author ->
                    when (entity.kind) {
                        KIND_ARTICLE -> ContentPart.Article(author, entity.dTag, raw)
                        in OPENED_KINDS -> ContentPart.Address(entity.kind, author, entity.dTag, raw)
                        else -> null
                    }
                }
            }

            else -> {
                null
            }
        } ?: ContentPart.Text(raw)
    }

    /** A tag of digits only (`#1`) is a number, not a hashtag. */
    private fun hashtag(raw: String): ContentPart =
        if (raw
                .drop(
                    1
                ).any(Char::isLetter)
        ) {
            ContentPart.Hashtag(raw.drop(1).lowercase(), raw)
        } else {
            ContentPart.Text(raw)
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
