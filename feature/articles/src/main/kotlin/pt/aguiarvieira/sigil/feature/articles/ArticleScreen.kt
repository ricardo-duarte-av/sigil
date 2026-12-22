package pt.aguiarvieira.sigil.feature.articles

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.model.NoOpImageTransformerImpl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.article.Article
import pt.aguiarvieira.sigil.core.data.write.HighlightSource
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.ArticleByline
import pt.aguiarvieira.sigil.core.ui.HighlightSheet
import pt.aguiarvieira.sigil.core.ui.LocalMediaPolicy
import pt.aguiarvieira.sigil.core.ui.LocalOpenAddress
import pt.aguiarvieira.sigil.core.ui.LocalOpenArticle
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar

/**
 * A NIP-23 article: cover, title, byline and the Markdown body. `nostr:` links in it open in
 * Sigil (profiles, notes, other articles); web links open in the browser.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleRoute(
    author: String,
    d: String,
    onBack: () -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (d: String) -> Unit = {},
    viewModel: ArticleViewModel =
        hiltViewModel<ArticleViewModel, ArticleViewModel.Factory>(key = "$author:$d") { it.create(author, d) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    val clipboard = LocalClipboard.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.article_copied)
    var highlighting by rememberSaveable { mutableStateOf(false) }
    val shown = state.article
    if (highlighting && shown != null) {
        HighlightSheet(
            source = HighlightSource(author = author, address = "${NostrContent.KIND_ARTICLE}:$author:$d"),
            text = shown.content,
            onDismiss = { highlighting = false },
        )
    }
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.article_back))
                    }
                },
                actions = {
                    if (shown != null) {
                        IconButton(onClick = { highlighting = true }) {
                            Icon(Icons.Outlined.BorderColor, stringResource(R.string.article_highlight))
                        }
                    }
                    if (state.mine) {
                        IconButton(onClick = { onEdit(d) }) {
                            Icon(Icons.Outlined.Edit, stringResource(R.string.article_edit))
                        }
                    }
                    IconButton(
                        onClick = {
                            val link = "nostr:" + NAddress.create(NostrContent.KIND_ARTICLE, author, d, emptyList())
                            scope.launch {
                                clipboard.setClipEntry(ClipData.newPlainText(link, link).toClipEntry())
                                snackbar.showSnackbar(copied)
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.Link, stringResource(R.string.article_share))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val article = state.article
            when {
                article != null -> {
                    ArticleBody(article, onOpenNote, onOpenProfile)
                }

                state.loading -> {
                    SigilLoadingIndicator(Modifier.size(64.dp).align(Alignment.Center))
                }

                else -> {
                    Text(
                        stringResource(R.string.article_not_found),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp).align(Alignment.Center),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArticleBody(
    article: Article,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val web = LocalUriHandler.current
    val openArticle = LocalOpenArticle.current
    val openAddress = LocalOpenAddress.current
    val links =
        remember(web, openArticle, openAddress, onOpenNote, onOpenProfile) {
            NostrLinks(web) { part ->
                when (part) {
                    is ContentPart.Mention -> {
                        onOpenProfile(part.key)
                    }

                    is ContentPart.Quote -> {
                        onOpenNote(part.noteId, part.author)
                    }

                    is ContentPart.Article -> {
                        openArticle(part.author, part.d)
                    }

                    is ContentPart.Address -> {
                        openAddress(part.kind, part.author, part.d)
                    }

                    else -> {}
                }
            }
        }
    val autoLoad = LocalMediaPolicy.current.autoLoad
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (article.image != null && autoLoad) {
            AsyncImage(
                model = article.image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(COVER_RATIO).clip(MaterialTheme.shapes.extraLarge),
            )
        }
        Text(article.title, style = MaterialTheme.typography.headlineMediumEmphasized)
        article.summary?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ArticleByline(article)
        CompositionLocalProvider(LocalUriHandler provides links) {
            SelectionContainer {
                Markdown(
                    content = article.content,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 32.dp),
                    imageTransformer = if (autoLoad) Coil3ImageTransformerImpl else NoImages,
                )
            }
        }
    }
}

/** `nostr:` links go to [open]; the rest to the browser. */
private class NostrLinks(
    private val web: UriHandler,
    private val open: (ContentPart) -> Unit,
) : UriHandler {
    override fun openUri(uri: String) {
        val bare = uri.removePrefix("nostr:")
        val part = if (bare.startsWith("n")) NostrContent.parse("nostr:$bare").singleOrNull() else null
        if (part != null && part !is ContentPart.Text) {
            open(part)
        } else if (!uri.startsWith("nostr:")) {
            web.openUri(uri)
        }
    }
}

private val NoImages = NoOpImageTransformerImpl()

private const val COVER_RATIO = 2f
