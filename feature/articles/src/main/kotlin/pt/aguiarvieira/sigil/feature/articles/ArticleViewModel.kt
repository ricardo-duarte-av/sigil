package pt.aguiarvieira.sigil.feature.articles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.article.Article
import pt.aguiarvieira.sigil.core.data.article.Articles
import pt.aguiarvieira.sigil.core.nostr.PublicKey

data class ArticleState(
    val article: Article? = null,
    val loading: Boolean = true,
)

@HiltViewModel(assistedFactory = ArticleViewModel.Factory::class)
class ArticleViewModel
    @AssistedInject
    constructor(
        @Assisted("author") author: String,
        @Assisted("d") d: String,
        articles: Articles,
    ) : ViewModel() {
        private val key = PublicKey.parse(author)
        private val loading = MutableStateFlow(true)

        val state: StateFlow<ArticleState> =
            if (key == null) {
                MutableStateFlow(ArticleState(loading = false))
            } else {
                combine(articles.article(key, d), loading) { article, loading -> ArticleState(article, loading) }
                    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ArticleState())
            }

        init {
            viewModelScope.launch {
                try {
                    key?.let { runCatching { articles.syncArticle(it, d) } }
                } finally {
                    loading.value = false
                }
            }
        }

        @AssistedFactory
        interface Factory {
            fun create(
                @Assisted("author") author: String,
                @Assisted("d") d: String,
            ): ArticleViewModel
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
