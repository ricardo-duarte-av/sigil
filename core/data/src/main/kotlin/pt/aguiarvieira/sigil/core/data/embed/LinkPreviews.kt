package pt.aguiarvieira.sigil.core.data.embed

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Collections
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** What a page says about itself (OpenGraph, else its `<title>` and description). */
data class LinkPreview(
    val url: String,
    val title: String,
    val description: String?,
    val image: String?,
    val site: String,
)

/**
 * Link previews: fetches the start of a linked page and reads its OpenGraph tags. Pages without a
 * title give none. Answers (including "none") are kept for the session, so scrolling doesn't refetch.
 */
@Singleton
class LinkPreviews
    @Inject
    constructor() {
        private val http by lazy {
            OkHttpClient
                .Builder()
                .callTimeout(TIMEOUT_S, TimeUnit.SECONDS)
                .build()
        }

        private val cache: MutableMap<String, Result<LinkPreview?>> =
            Collections.synchronizedMap(
                object : LinkedHashMap<String, Result<LinkPreview?>>(CACHE_SIZE, LOAD_FACTOR, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result<LinkPreview?>>) =
                        size > CACHE_SIZE
                },
            )

        suspend fun preview(url: String): LinkPreview? {
            cache[url]?.let { return it.getOrNull() }
            val result = runCatching { fetch(url) }.recoverCatching { if (it is IOException) null else throw it }
            cache[url] = result
            return result.getOrNull()
        }

        private suspend fun fetch(url: String): LinkPreview? =
            withContext(Dispatchers.IO) {
                val target = url.toHttpUrlOrNull() ?: return@withContext null
                val request =
                    Request
                        .Builder()
                        .url(target)
                        .header("Accept", "text/html")
                        // Some sites only serve OpenGraph to crawlers they recognise.
                        .header("User-Agent", "Mozilla/5.0 (compatible; Sigil link preview)")
                        .build()
                http.newCall(request).execute().use { response ->
                    val html = response.body.contentType()?.subtype == "html"
                    if (!response.isSuccessful || !html) return@withContext null
                    parse(response.peekBody(MAX_BYTES).string(), response.request.url.toString())
                }
            }

        companion object {
            private const val TIMEOUT_S = 8L
            private const val CACHE_SIZE = 200
            private const val LOAD_FACTOR = 0.75f
            private const val MAX_BYTES = 256L * 1024
            private const val MAX_TITLE = 200
            private const val MAX_DESCRIPTION = 300

            private val META = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE)
            private val ATTRIBUTE = Regex("([a-zA-Z:-]+)\\s*=\\s*(\"[^\"]*\"|'[^']*')")
            private val TITLE = Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE)
            private val ENTITY = Regex("&(#x?[0-9a-fA-F]+|amp|lt|gt|quot|apos|nbsp);")

            /** The preview [html] (fetched from [url], after redirects) gives, or null without a title. */
            fun parse(
                html: String,
                url: String,
            ): LinkPreview? {
                val head = html.substringBefore("</head>")
                val meta = metaTags(head)
                val title =
                    (meta["og:title"] ?: meta["twitter:title"] ?: TITLE.find(head)?.groupValues?.get(1))
                        ?.let(::clean)
                        ?.takeIf { it.isNotEmpty() }
                        ?: return null
                val base = url.toHttpUrlOrNull()
                val image =
                    (meta["og:image"] ?: meta["og:image:url"] ?: meta["twitter:image"])
                        ?.let { base?.resolve(clean(it)) }
                        ?.takeIf { it.isHttps }
                        ?.toString()
                return LinkPreview(
                    url = url,
                    title = title.take(MAX_TITLE),
                    description =
                        (meta["og:description"] ?: meta["description"] ?: meta["twitter:description"])
                            ?.let(::clean)
                            ?.takeIf { it.isNotEmpty() }
                            ?.take(MAX_DESCRIPTION),
                    image = image,
                    site = meta["og:site_name"]?.let(::clean)?.takeIf { it.isNotEmpty() } ?: base?.host.orEmpty(),
                )
            }

            /** `property`/`name` → `content` of each `<meta>` tag; the first one of a name wins. */
            private fun metaTags(head: String): Map<String, String> {
                val tags = mutableMapOf<String, String>()
                META.findAll(head).forEach { tag ->
                    val attributes =
                        ATTRIBUTE.findAll(tag.value).associate { match ->
                            match.groupValues[1].lowercase() to match.groupValues[2].drop(1).dropLast(1)
                        }
                    val name = (attributes["property"] ?: attributes["name"])?.lowercase() ?: return@forEach
                    attributes["content"]?.let { tags.putIfAbsent(name, it) }
                }
                return tags
            }

            private fun clean(text: String): String =
                ENTITY
                    .replace(text) { match ->
                        when (val entity = match.groupValues[1]) {
                            "amp" -> "&"
                            "lt" -> "<"
                            "gt" -> ">"
                            "quot" -> "\""
                            "apos" -> "'"
                            "nbsp" -> " "
                            else -> codePoint(entity)?.let { String(Character.toChars(it)) } ?: match.value
                        }
                    }.replace(Regex("\\s+"), " ")
                    .trim()

            private fun codePoint(entity: String): Int? {
                val number =
                    if (entity.startsWith("#x", ignoreCase = true)) {
                        entity.drop(2).toIntOrNull(radix = 16)
                    } else {
                        entity.drop(1).toIntOrNull()
                    }
                return number?.takeIf { Character.isValidCodePoint(it) }
            }
        }
    }
