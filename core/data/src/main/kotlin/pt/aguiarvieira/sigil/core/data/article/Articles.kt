package pt.aguiarvieira.sigil.core.data.article

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.database.ArticleEntity
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/** A NIP-23 long-form article, with its author's name and picture when known. */
data class Article(
    val author: PublicKey,
    val d: String,
    val id: String,
    val publishedAt: Long,
    val title: String,
    val summary: String?,
    val image: String?,
    /** Markdown. */
    val content: String,
    val hashtags: List<String>,
    val authorName: String? = null,
    val authorPicture: String? = null,
) {
    /** Minutes to read, at about 230 words a minute. */
    val minutes: Int get() = (content.split(WHITESPACE).size / WORDS_PER_MINUTE).coerceAtLeast(1)

    private companion object {
        val WHITESPACE = Regex("\\s+")
        const val WORDS_PER_MINUTE = 230
    }
}

/** NIP-23 articles: those of the people the account follows, and any one an `naddr` names. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class Articles
    @Inject
    constructor(
        private val dao: NostrDao,
        private val sync: NostrSync,
        private val router: OutboxRouter,
        private val repository: NostrRepository,
        private val refresh: NostrRefresh,
    ) {
        /** Articles by those [account] follows (and its own), newest first. */
        fun feed(
            account: PublicKey,
            limit: Int,
        ): Flow<List<Article>> =
            repository
                .follows(account)
                .flatMapLatest { follows -> withAuthors(dao.articles(follows + account.hex, limit)) }

        /** Articles by [author], newest first. */
        fun by(
            author: PublicKey,
            limit: Int,
        ): Flow<List<Article>> = withAuthors(dao.articles(listOf(author.hex), limit))

        fun article(
            author: PublicKey,
            d: String,
        ): Flow<Article?> =
            withAuthors(dao.article(address(author.hex, d)).map(::listOfNotNull)).map { it.firstOrNull() }

        /** The newest articles of [authors], each read from their own write relays. */
        suspend fun sync(authors: List<String>) {
            if (authors.isEmpty()) return
            refresh.syncMissingProfiles(authors)
            sync.fetchRouted(
                router.route(authors).mapValues { (_, served) ->
                    served.chunked(AUTHORS_PER_FILTER).map { chunk ->
                        Filter(authors = chunk, kinds = listOf(NostrContent.KIND_ARTICLE), limit = FEED_LIMIT)
                    }
                },
            )
        }

        /** Articles by everyone [account] follows. */
        suspend fun syncFeed(account: PublicKey) {
            sync(
                (
                    dao
                        .followListNow(account.hex)
                        ?.follows
                        ?.lines()
                        .orEmpty() + account.hex
                ).filter(String::isNotEmpty)
            )
        }

        /** One article, from its author's relays and the starters. */
        suspend fun syncArticle(
            author: PublicKey,
            d: String,
        ) {
            refresh.syncMissingProfiles(listOf(author.hex))
            val relays = (router.route(listOf(author.hex)).keys + DefaultRelays.starters).distinct()
            sync.fetch(
                relays,
                listOf(
                    Filter(
                        authors = listOf(author.hex),
                        kinds = listOf(NostrContent.KIND_ARTICLE),
                        tags = mapOf("d" to listOf(d)),
                    ),
                ),
            )
        }

        private fun withAuthors(rows: Flow<List<ArticleEntity>>): Flow<List<Article>> =
            rows.flatMapLatest { list ->
                val authors = list.map { it.pubkey }.distinct()
                if (authors.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(flowOf(list), repository.profiles(authors)) { articles, profiles ->
                        articles.mapNotNull { row ->
                            val profile = profiles[row.pubkey]
                            row.toArticle()?.copy(authorName = profile?.name, authorPicture = profile?.picture)
                        }
                    }
                }
            }

        companion object {
            private const val AUTHORS_PER_FILTER = 200
            private const val FEED_LIMIT = 100

            fun address(
                pubkey: String,
                d: String,
            ) = "$pubkey:$d"
        }
    }

private fun ArticleEntity.toArticle(): Article? =
    PublicKey.parse(pubkey)?.let { key ->
        Article(
            author = key,
            d = d,
            id = id,
            publishedAt = publishedAt,
            title = title?.takeIf { it.isNotBlank() } ?: d,
            summary = summary?.takeIf { it.isNotBlank() },
            image = image?.takeIf { it.startsWith("https://") },
            content = content,
            hashtags = hashtags.lines().filter(String::isNotEmpty),
        )
    }
