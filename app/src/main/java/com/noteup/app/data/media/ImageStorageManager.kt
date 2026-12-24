package com.noteup.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
        val resolver = context.contentResolver

        // Pass 1: Read dimensions without allocating full bitmap
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        } ?: error("Unable to open image stream for $uri")

        val srcWidth = boundsOptions.outWidth.coerceAtLeast(1)
        val srcHeight = boundsOptions.outHeight.coerceAtLeast(1)

        // Pass 2: Subsample down near MAX_DIMENSION_PX
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(srcWidth, srcHeight, MAX_DIMENSION_PX)
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: error("Unable to decode image for $uri")

        val scaled = scaleDownIfNeeded(decoded, MAX_DIMENSION_PX)
        if (scaled !== decoded) {
            decoded.recycle()
        }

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
            scaled.compress(format, WEBP_QUALITY, fos)
        }

        val width = scaled.width
        val height = scaled.height
        scaled.recycle()

        ImportedImage(
            id = id,
            fileName = fileName,
            width = width,
            height = height,
            aspectRatio = width.toFloat() / height.coerceAtLeast(1).toFloat(),
        )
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
