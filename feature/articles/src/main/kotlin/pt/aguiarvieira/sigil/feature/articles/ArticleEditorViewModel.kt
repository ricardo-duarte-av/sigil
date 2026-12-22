package pt.aguiarvieira.sigil.feature.articles

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.article.ArticleDraft
import pt.aguiarvieira.sigil.core.data.article.ArticleWriter
import pt.aguiarvieira.sigil.core.data.article.Articles
import pt.aguiarvieira.sigil.core.data.media.Blossom
import pt.aguiarvieira.sigil.core.data.write.Drafts
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage

data class ArticleEditorState(
    val loading: Boolean = true,
    val publishing: Boolean = false,
    val uploading: Boolean = false,
    /** Set once published: the article's `d`, to open it. */
    val published: String? = null,
    val problem: WriteMessage? = null,
    /** An image upload failed. */
    val uploadFailed: Boolean = false,
)

/**
 * Writes a NIP-23 article, or a new version of one of the account's own ([d]). The fields are kept
 * as a local draft while typed, so leaving the screen loses nothing.
 */
@HiltViewModel(assistedFactory = ArticleEditorViewModel.Factory::class)
class ArticleEditorViewModel
    @AssistedInject
    constructor(
        @Assisted private val d: String?,
        private val accounts: AccountStore,
        private val articles: Articles,
        private val writer: ArticleWriter,
        private val blossom: Blossom,
        private val drafts: Drafts,
    ) : ViewModel() {
        val title = TextFieldState()
        val summary = TextFieldState()
        val image = TextFieldState()
        val hashtags = TextFieldState()
        val body = TextFieldState()
        var preview by mutableStateOf(false)

        private val _state = MutableStateFlow(ArticleEditorState())
        val state: StateFlow<ArticleEditorState> = _state.asStateFlow()

        private var publishedAt: Long? = null
        private val draftKey = "article:${d ?: "new"}"

        val canPublish: Boolean get() = title.text.isNotBlank() && body.text.isNotBlank()

        init {
            viewModelScope.launch { load() }
        }

        @OptIn(FlowPreview::class)
        private suspend fun load() {
            val me = accounts.account.first()?.key
            if (me == null) {
                _state.update { it.copy(loading = false) }
                return
            }
            val saved = drafts.get(me.hex, draftKey)?.split(SEPARATOR)
            val existing = d?.let { articles.article(me, it).first() }
            publishedAt = existing?.publishedAt
            val fields =
                saved?.takeIf { it.size == FIELDS }
                    ?: existing?.let {
                        listOf(
                            it.title,
                            it.summary.orEmpty(),
                            it.image.orEmpty(),
                            it.hashtags.joinToString(" "),
                            it.content
                        )
                    }
            fields?.let { values ->
                all().zip(values).forEach { (field, value) -> field.setTextAndPlaceCursorAtEnd(value) }
            }
            _state.update { it.copy(loading = false) }
            combine(all().map { field -> snapshotFlow { field.text.toString() } }) { it.joinToString(SEPARATOR) }
                .drop(1)
                .debounce(SAVE_MS)
                .collect { if (_state.value.published == null) drafts.save(me.hex, draftKey, it) }
        }

        /** Uploads a picture and puts it into the article where the cursor is. */
        fun insertImage(uri: Uri) {
            _state.update { it.copy(uploading = true, uploadFailed = false) }
            viewModelScope.launch {
                val url =
                    try {
                        blossom.upload(uri).url
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") _: Exception,
                    ) {
                        null
                    }
                if (url != null) {
                    body.edit {
                        replace(selection.min, selection.max, "\n![]($url)\n")
                    }
                }
                _state.update { it.copy(uploading = false, uploadFailed = url == null) }
            }
        }

        fun publish() {
            if (!canPublish || _state.value.publishing) return
            _state.update { it.copy(publishing = true, problem = null) }
            val draft =
                ArticleDraft(
                    d = d,
                    title = title.text.toString(),
                    summary = summary.text.toString(),
                    image = image.text.toString(),
                    content = body.text.toString(),
                    hashtags = hashtags.text.split(' ', ',', '\n'),
                    publishedAt = publishedAt,
                )
            viewModelScope.launch {
                var published: String? = null
                val problem =
                    NoteInteractionsViewModel.writeAndReport(null) {
                        writer.publish(draft).also { published = it.second }.first
                    }
                if (published != null) {
                    accounts.account
                        .first()
                        ?.key
                        ?.hex
                        ?.let { drafts.save(it, draftKey, "") }
                }
                _state.update { it.copy(publishing = false, published = published, problem = problem) }
            }
        }

        private fun all() = listOf(title, summary, image, hashtags, body)

        @AssistedFactory
        interface Factory {
            fun create(d: String?): ArticleEditorViewModel
        }

        private companion object {
            const val SEPARATOR = "\u0000"
            const val FIELDS = 5
            const val SAVE_MS = 800L
        }
    }
