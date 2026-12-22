package pt.aguiarvieira.sigil.core.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import pt.aguiarvieira.sigil.core.nostr.Blurhash
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** A file ready to upload, with what `imeta` says about it. */
class PreparedMedia(
    val bytes: ByteArray,
    val mime: String,
    val width: Int?,
    val height: Int?,
    val blurhash: String?,
)

/** The media file is larger than Sigil uploads. */
class MediaTooLargeException(
    val megabytes: Long,
) : Exception("Larger than $megabytes MB")

/**
 * Gets picked media ready for upload. Still photos are decoded (EXIF orientation applied), scaled
 * to at most [MAX_SIDE] pixels and re-encoded: the copy that leaves the phone carries no EXIF, so
 * no location or camera details. GIFs (animation) and videos go as they are.
 */
internal object MediaPreparer {
    private const val MAX_SIDE = 2048
    private const val JPEG_QUALITY = 85
    private const val BLUR_SIDE = 32
    private const val MAX_MEGABYTES = 100L
    private const val MAX_BYTES = MAX_MEGABYTES shl 20

    fun prepare(
        context: Context,
        uri: Uri,
    ): PreparedMedia {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        return when {
            mime == "image/gif" || !mime.startsWith("image/") -> raw(context, uri, mime)
            else -> photo(context, uri, mime)
        }
    }

    private fun photo(
        context: Context,
        uri: Uri,
        mime: String,
    ): PreparedMedia {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap =
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = max(info.size.width, info.size.height)
                if (longest > MAX_SIDE) {
                    val scale = MAX_SIDE.toFloat() / longest
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt(),
                        (info.size.height * scale).roundToInt(),
                    )
                }
            }
        // PNG keeps transparency and sharp screenshots; everything else becomes JPEG.
        val png = mime == "image/png"
        val out = ByteArrayOutputStream()
        bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        val hash = blurhash(bitmap)
        val prepared =
            PreparedMedia(out.toByteArray(), if (png) "image/png" else "image/jpeg", bitmap.width, bitmap.height, hash)
        bitmap.recycle()
        return prepared
    }

    private fun raw(
        context: Context,
        uri: Uri,
        mime: String,
    ): PreparedMedia {
        val bytes = readAll(context, uri)
        if (!mime.startsWith("video/")) return PreparedMedia(bytes, mime, null, null, null)
        val video = videoDetails(context, uri)
        return PreparedMedia(bytes, mime, video?.width, video?.height, video?.blurhash)
    }

    private fun readAll(
        context: Context,
        uri: Uri,
    ): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_BYTES) throw MediaTooLargeException(MAX_MEGABYTES)
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } ?: error("Can't read $uri")

    private class VideoDetails(
        val width: Int?,
        val height: Int?,
        val blurhash: String?,
    )

    /** Shown size (rotation applied) and a blurhash of the first frame; null if unreadable. */
    private fun videoDetails(
        context: Context,
        uri: Uri,
    ): VideoDetails? {
        // Not use {}: MediaMetadataRetriever is only AutoCloseable from API 29.
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
            val turned = rotation == QUARTER || rotation == THREE_QUARTERS
            val hash = retriever.frameAtTime?.let { frame -> blurhash(frame).also { frame.recycle() } }
            VideoDetails(if (turned) h else w, if (turned) w else h, hash)
        } catch (
            @Suppress("TooGenericExceptionCaught") _: RuntimeException,
        ) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun blurhash(bitmap: Bitmap): String? =
        runCatching {
            val w = if (bitmap.width >= bitmap.height) BLUR_SIDE else max(1, BLUR_SIDE * bitmap.width / bitmap.height)
            val h = if (bitmap.height >= bitmap.width) BLUR_SIDE else max(1, BLUR_SIDE * bitmap.height / bitmap.width)
            val small = Bitmap.createScaledBitmap(bitmap, w, h, true)
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            if (small !== bitmap) small.recycle()
            Blurhash.encode(pixels, w, h)
        }.getOrNull()

    private const val QUARTER = 90
    private const val THREE_QUARTERS = 270
}
