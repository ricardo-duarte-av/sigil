package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.data.article.Article
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar

/** A NIP-23 article in a list: its cover, title, summary, author and reading time. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArticleCard(
    article: Article,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val autoLoad = LocalMediaPolicy.current.autoLoad
    Surface(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            if (article.image != null && autoLoad) {
                AsyncImage(
                    model = article.image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(COVER_RATIO).clip(MaterialTheme.shapes.large),
                )
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    article.title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                article.summary?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ArticleByline(article)
            }
        }
    }
}

/** Avatar, name, when, and how long it takes to read. */
@Composable
fun ArticleByline(
    article: Article,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SigilAvatar(article.author, name = article.authorName, picture = article.authorPicture, size = 24.dp)
        Text(
            article.authorName ?: article.author.shortNpub,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            "· " + relativeTime(article.publishedAt) + " · " +
                pluralStringResource(R.plurals.article_minutes, article.minutes, article.minutes),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private const val COVER_RATIO = 2f
