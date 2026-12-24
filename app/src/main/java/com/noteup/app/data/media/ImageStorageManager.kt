package com.noteup.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class ImportedImage(
    val id: String,
    val fileName: String,
    val width: Int,
    val height: Int,
    val aspectRatio: Float,
) {
    val webAssetUrl: String
        get() = "https://appassets.androidplatform.net/images/$fileName"
}

/**
 * Stores auto-optimized local WebP copies (max 1600px longest side) under
 * `filesDir/images/<uuid>.webp` so notes stay fast and never break if removed from gallery.
 */
class ImageStorageManager(private val context: Context) {

    val imagesDir: File
        get() = File(context.filesDir, "images").apply {
            if (!exists()) mkdirs()
        }

    fun resolveImageFile(fileName: String): File = File(imagesDir, fileName)

    fun resolveImageFileById(imageId: String): File = File(imagesDir, "$imageId.webp")

    fun webAssetUrlForImageId(imageId: String): String =
        "https://appassets.androidplatform.net/images/$imageId.webp"

    suspend fun importFromUri(uri: Uri): ImportedImage = withContext(Dispatchers.IO) {
        val scaled = decodeAndScaleBitmap(uri)

        val id = UUID.randomUUID().toString()
        val fileName = "$id.webp"
        val outFile = File(imagesDir, fileName)

        FileOutputStream(outFile).use { fos ->
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            val compressed = scaled.compress(format, WEBP_QUALITY, fos)
            if (!compressed) {
                error("Failed to encode image as WebP")
            }
        }

        val width = scaled.width.coerceAtLeast(1)
        val height = scaled.height.coerceAtLeast(1)
        scaled.recycle()

        ImportedImage(
            id = id,
            fileName = fileName,
            width = width,
            height = height,
            aspectRatio = width.toFloat() / height.toFloat(),
        )
    }

    private fun decodeAndScaleBitmap(uri: Uri): Bitmap {
        // Use ImageDecoder on Android 9+ for automatic EXIF rotation & HEIC support,
        // falling back to BitmapFactory if ImageDecoder fails (e.g. certain test/content URIs).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val srcW = info.size.width.coerceAtLeast(1)
                    val srcH = info.size.height.coerceAtLeast(1)
                    val longest = max(srcW, srcH)
                    if (longest > MAX_DIMENSION_PX) {
                        val scale = MAX_DIMENSION_PX.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (srcW * scale).roundToInt().coerceAtLeast(1),
                            (srcH * scale).roundToInt().coerceAtLeast(1),
                        )
                    }
                }
            }.getOrNull()
            if (decoded != null) {
                return decoded
            }
        }

        val resolver = context.contentResolver

        // Pass 1: Read dimensions without allocating full bitmap.
        // Note: decodeStream intentionally returns null when inJustDecodeBounds = true.
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        val boundsStream = resolver.openInputStream(uri)
            ?: error("Unable to open image stream for $uri")
        boundsStream.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }

        val srcWidth = boundsOptions.outWidth.coerceAtLeast(1)
        val srcHeight = boundsOptions.outHeight.coerceAtLeast(1)

        // Pass 2: Subsample down near MAX_DIMENSION_PX
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(srcWidth, srcHeight, MAX_DIMENSION_PX)
        }
        val decodeStream = resolver.openInputStream(uri)
            ?: error("Unable to open image stream for decode: $uri")
        val decoded = decodeStream.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: error("Unable to decode image for $uri")

        val scaled = scaleDownIfNeeded(decoded, MAX_DIMENSION_PX)
        if (scaled !== decoded) {
            decoded.recycle()
        }
        return scaled
    }

    suspend fun cleanupOrphanFiles(validFileNames: Set<String>) = withContext(Dispatchers.IO) {
        val files = imagesDir.listFiles() ?: return@withContext
        for (file in files) {
            if (file.isFile && file.name !in validFileNames) {
                file.delete()
            }
        }
    }

    companion object {
        const val MAX_DIMENSION_PX = 1600
        const val WEBP_QUALITY = 82

        internal fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
            var sampleSize = 1
            val longest = max(width, height)
            while (longest / (sampleSize * 2) >= maxDim) {
                sampleSize *= 2
            }
            return sampleSize
        }

        private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
            val longest = max(bitmap.width, bitmap.height)
            if (longest <= maxDim) return bitmap
            val scale = maxDim.toFloat() / longest.toFloat()
            val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        }
    }
}
