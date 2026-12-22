package pt.aguiarvieira.sigil.core.ui

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.material3.Player
import coil3.compose.AsyncImage
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest
import pt.aguiarvieira.sigil.core.nostr.Blurhash
import pt.aguiarvieira.sigil.core.nostr.MediaMeta

/** An image or video in a note, with what its `imeta` says about it. */
data class NoteMediaItem(
    val url: String,
    val video: Boolean,
    val meta: MediaMeta?,
)

/**
 * A note's media: one item at its own shape, several in a multi-browse carousel. Tapping one opens
 * the full-screen viewer.
 */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaGallery(
    items: List<NoteMediaItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    var open by remember { mutableStateOf<Int?>(null) }
    if (items.size == 1) {
        val item = items.single()
        val ratio = item.meta?.aspectRatio?.coerceIn(MIN_RATIO, MAX_RATIO) ?: DEFAULT_RATIO
        MediaTile(
            item = item,
            onClick = { open = 0 },
            modifier =
                modifier
                    .fillMaxWidth()
                    .aspectRatio(ratio)
                    .clip(MaterialTheme.shapes.large),
        )
    } else {
        HorizontalMultiBrowseCarousel(
            state = rememberCarouselState { items.size },
            preferredItemWidth = CAROUSEL_ITEM_WIDTH,
            itemSpacing = 8.dp,
            modifier = modifier.fillMaxWidth().height(CAROUSEL_HEIGHT),
        ) { index ->
            MediaTile(
                item = items[index],
                onClick = { open = index },
                modifier = Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.large),
            )
        }
    }
    open?.let { start -> MediaViewer(items, start, onDismiss = { open = null }) }
}

/**
 * One item. With media loading off (or on a metered network in "on Wi‑Fi" mode) an image shows its
 * blurhash and loads on the first tap; the next tap opens it.
 */
@Composable
private fun MediaTile(
    item: NoteMediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val policy = LocalMediaPolicy.current
    var tapped by rememberSaveable(item.url) { mutableStateOf(false) }
    val show = item.video || policy.autoLoad || tapped
    val description = item.meta?.alt ?: stringResource(if (item.video) R.string.media_play else R.string.media_open)
    Box(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = { if (show) onClick() else tapped = true }),
        contentAlignment = Alignment.Center,
    ) {
        BlurhashBackground(item.meta?.blurhash)
        when {
            item.video -> PlayBadge(description)
            show -> NoteImage(item.url, description, ContentScale.Crop, Modifier.matchParentSize())
            else -> LoadBadge(stringResource(R.string.media_load))
        }
    }
}

/** An image, held to its first frame when animations are off. */
@Composable
private fun NoteImage(
    url: String,
    description: String?,
    scale: ContentScale,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val animate = LocalMediaPolicy.current.animate
    val request =
        remember(url, animate) {
            ImageRequest
                .Builder(context)
                .data(url)
                .apply { if (!animate) decoderFactory(BitmapFactoryDecoder.Factory()) }
                .build()
        }
    AsyncImage(model = request, contentDescription = description, contentScale = scale, modifier = modifier)
}

@Composable
private fun LoadBadge(description: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Icon(
            Icons.Filled.Download,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(12.dp).size(32.dp),
        )
    }
}

@Composable
private fun PlayBadge(description: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(12.dp).size(32.dp),
        )
    }
}

/** The blurhash preview behind media that hasn't loaded (nothing when the note gave none). */
@Composable
private fun BoxScope.BlurhashBackground(hash: String?) {
    val bitmap =
        remember(hash) {
            hash?.let { Blurhash.decode(it, BLUR_SIZE, BLUR_SIZE) }?.let { pixels ->
                Bitmap.createBitmap(pixels, BLUR_SIZE, BLUR_SIZE, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
    if (bitmap != null) {
        Image(
            bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
    }
}

/** Full screen, swipe between items: images zoom (pinch, double tap), videos play. */
@Composable
fun MediaViewer(
    items: List<NoteMediaItem>,
    start: Int,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val pager = rememberPagerState(initialPage = start) { items.size }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                val item = items[page]
                if (item.video) {
                    VideoPage(item.url, active = pager.currentPage == page)
                } else {
                    ZoomableImage(item)
                }
            }
            FilledTonalIconButton(
                onClick = onDismiss,
                modifier = Modifier.systemBarsPadding().padding(8.dp).align(Alignment.TopStart),
            ) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.media_close))
            }
            val caption = items[pager.currentPage].meta?.alt
            val position =
                if (items.size > 1) stringResource(R.string.media_position, pager.currentPage + 1, items.size) else null
            listOfNotNull(position, caption).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { text ->
                Text(
                    text,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ZoomableImage(item: NoteMediaItem) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transform =
        rememberTransformableState { _, zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
            offset = if (scale == 1f) Offset.Zero else offset + pan * scale
        }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BlurhashBackground(item.meta?.blurhash)
        NoteImage(
            url = item.url,
            description = item.meta?.alt,
            scale = ContentScale.Fit,
            modifier =
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            scale = if (scale > 1f) 1f else DOUBLE_TAP_ZOOM
                            offset = Offset.Zero
                        })
                    }
                    // Unzoomed, a drag belongs to the pager (swipe to the next item).
                    .transformable(transform, canPan = { scale > 1f })
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
        )
    }
}

/** A video that plays while its page is showing; tap for the controls. */
@OptIn(markerClass = [UnstableApi::class, ExperimentalApi::class])
@Composable
private fun VideoPage(
    url: String,
    active: Boolean,
) {
    val context = LocalContext.current
    val player =
        remember(url) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(url))
                prepare()
            }
        }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, active) { player.playWhenReady = active }
    var controls by remember { mutableStateOf(false) }
    Player(
        player = player,
        showControls = controls,
        modifier =
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .clickable { controls = !controls },
    )
}

private const val BLUR_SIZE = 32
private const val MIN_RATIO = 0.6f
private const val MAX_RATIO = 2f
private const val DEFAULT_RATIO = 4f / 3f
private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f
private val CAROUSEL_ITEM_WIDTH = 220.dp
private val CAROUSEL_HEIGHT = 220.dp
