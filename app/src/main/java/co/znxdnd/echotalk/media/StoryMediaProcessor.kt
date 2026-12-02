package co.znxdnd.echotalk.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class PreparedStoryMedia(
    val file: File,
    val isVideo: Boolean,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationMs: Int
)

/**
 * Validates and compresses media before Story upload:
 * - Images: EXIF-oriented, downscaled so max(width, height) <= 1080px, JPEG quality 85
 * - Videos: <= 30 seconds and <= 25 MB (rejected before upload if exceeded)
 */
object StoryMediaProcessor {

    const val MAX_IMAGE_DIMENSION_PX = 1080
    const val IMAGE_JPEG_QUALITY = 85
    const val MAX_VIDEO_DURATION_MS = 30_000
    const val MAX_VIDEO_BYTES = 25L * 1024L * 1024L

    fun uploadDir(context: Context): File =
        File(context.cacheDir, "stories_upload").apply { mkdirs() }

    suspend fun prepareImageFromUri(context: Context, uri: Uri): Result<PreparedStoryMedia> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                } ?: throw IllegalStateException("Unable to read selected image.")

                val srcW = bounds.outWidth
                val srcH = bounds.outHeight
                if (srcW <= 0 || srcH <= 0) {
                    throw IllegalStateException("Selected file is not a valid image.")
                }

                var sampleSize = 1
                while ((srcW / sampleSize) > MAX_IMAGE_DIMENSION_PX * 2 ||
                    (srcH / sampleSize) > MAX_IMAGE_DIMENSION_PX * 2
                ) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: throw IllegalStateException("Failed to decode selected image.")

                val orientation = resolver.openInputStream(uri)?.use { stream ->
                    runCatching {
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL

                val oriented = applyExifOrientation(decoded, orientation)
                if (oriented !== decoded) decoded.recycle()

                val finalBmp = scaleToMaxDimension(oriented, MAX_IMAGE_DIMENSION_PX)
                if (finalBmp !== oriented) oriented.recycle()

                val outFile = File(uploadDir(context), "story_${UUID.randomUUID()}.jpg")
                FileOutputStream(outFile).use { fos ->
                    if (!finalBmp.compress(Bitmap.CompressFormat.JPEG, IMAGE_JPEG_QUALITY, fos)) {
                        throw IllegalStateException("Failed to encode Story JPEG.")
                    }
                }
                val w = finalBmp.width
                val h = finalBmp.height
                finalBmp.recycle()

                PreparedStoryMedia(
                    file = outFile,
                    isVideo = false,
                    mimeType = "image/jpeg",
                    width = w,
                    height = h,
                    durationMs = 5_000
                )
            }
        }

    suspend fun prepareImageFromFile(context: Context, sourceFile: File): Result<PreparedStoryMedia> =
        prepareImageFromUri(context, Uri.fromFile(sourceFile))

    suspend fun prepareVideoFromUri(context: Context, uri: Uri): Result<PreparedStoryMedia> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val declaredSize = queryUriSizeBytes(context, uri)
                if (declaredSize > MAX_VIDEO_BYTES) {
                    throw IllegalArgumentException("Video exceeds 25 MB limit. Please choose a smaller clip.")
                }

                val mimeType = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
                val ext = when {
                    mimeType.contains("webm") -> "webm"
                    mimeType.contains("quicktime") -> "mov"
                    else -> "mp4"
                }
                val outFile = File(uploadDir(context), "story_${UUID.randomUUID()}.$ext")

                var copiedBytes = 0L
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            copiedBytes += read
                            if (copiedBytes > MAX_VIDEO_BYTES) {
                                outFile.delete()
                                throw IllegalArgumentException("Video exceeds 25 MB limit. Please choose a smaller clip.")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                } ?: throw IllegalStateException("Unable to read selected video.")

                if (copiedBytes <= 0L) {
                    outFile.delete()
                    throw IllegalStateException("Selected video file is empty.")
                }

                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(outFile.absolutePath)
                    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                    if (durationMs <= 0L) {
                        outFile.delete()
                        throw IllegalArgumentException("Could not determine video duration.")
                    }
                    if (durationMs > MAX_VIDEO_DURATION_MS) {
                        outFile.delete()
                        throw IllegalArgumentException("Video must be 30 seconds or shorter (${(durationMs / 1000L)}s selected).")
                    }
                    val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 720
                    val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1280
                    val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    val (w, h) = if (rot == 90 || rot == 270) rawH to rawW else rawW to rawH

                    PreparedStoryMedia(
                        file = outFile,
                        isVideo = true,
                        mimeType = mimeType,
                        width = w,
                        height = h,
                        durationMs = durationMs.toInt().coerceIn(1000, MAX_VIDEO_DURATION_MS)
                    )
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }

    fun validateVideoConstraints(durationMs: Long, sizeBytes: Long): String? {
        if (sizeBytes > MAX_VIDEO_BYTES) return "Video exceeds 25 MB limit."
        if (durationMs > MAX_VIDEO_DURATION_MS) return "Video must be 30 seconds or shorter."
        if (durationMs <= 0L || sizeBytes <= 0L) return "Video metadata could not be verified."
        return null
    }

    private fun queryUriSizeBytes(context: Context, uri: Uri): Long {
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            return File(uri.path!!).length()
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) return cursor.getLong(idx)
                }
            }
        }
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleToMaxDimension(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
