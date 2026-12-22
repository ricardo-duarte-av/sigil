package pt.aguiarvieira.sigil.core.data.article

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** What the editor publishes: a new article (no [d] yet) or a new version of one. */
data class ArticleDraft(
    val d: String?,
    val title: String,
    val summary: String,
    val image: String,
    /** Markdown. */
    val content: String,
    val hashtags: List<String>,
    /** When it was first published; kept across edits. Null for a new article. */
    val publishedAt: Long? = null,
)

/** Publishes NIP-23 articles (kind 30023): a new `d` for a new one, the same `d` to replace it. */
@Singleton
class ArticleWriter
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        /** Signs and publishes [draft]; returns the outcome and the article's `d`. */
        suspend fun publish(draft: ArticleDraft): Pair<PublishOutcome, String> {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val now = System.currentTimeMillis() / MILLIS
            val d = draft.d ?: slug(draft.title)
            val event =
                signer.sign<Event>(
                    now,
                    NostrContent.KIND_ARTICLE,
                    tags(draft, d, now).map { it.toTypedArray() }.toTypedArray(),
                    draft.content.trim(),
                )
            return publisher.publish(event) to d
        }

        companion object {
            private const val MILLIS = 1000L
            private const val SLUG_LENGTH = 48
            private const val SUFFIX_LENGTH = 6
            private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
            private val NOT_SLUG = Regex("[^a-z0-9]+")

            fun tags(
                draft: ArticleDraft,
                d: String,
                now: Long,
            ): List<List<String>> =
                buildList {
                    add(listOf("d", d))
                    add(listOf("title", draft.title.trim()))
                    draft.summary
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { add(listOf("summary", it)) }
                    draft.image
                        .trim()
                        .takeIf { it.startsWith("https://") }
                        ?.let { add(listOf("image", it)) }
                    add(listOf("published_at", (draft.publishedAt ?: now).toString()))
                    draft.hashtags
                        .map { it.trim().removePrefix("#").lowercase() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .forEach { add(listOf("t", it)) }
                }

            /** A readable, unique-enough `d` from the title: `my-first-article-x7k2qa`. */
            fun slug(title: String): String {
                val base =
                    title
                        .lowercase()
                        .replace(NOT_SLUG, "-")
                        .trim('-')
                        .take(SLUG_LENGTH)
                        .trim('-')
                val suffix = (1..SUFFIX_LENGTH).map { ALPHABET[Random.nextInt(ALPHABET.length)] }.joinToString("")
                return if (base.isEmpty()) suffix else "$base-$suffix"
            }
        }
    }
