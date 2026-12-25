package com.noteup.app.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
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

    fun readImageDimensions(file: File): Pair<Int, Int> {
        if (!file.exists() || !file.isFile) return 0 to 0
        return runCatching {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, options)
            val width = options.outWidth
            val height = options.outHeight
            if (width > 0 && height > 0) width to height else 0 to 0
        }.getOrDefault(0 to 0)
    }

    suspend fun importFromUri(uri: Uri): ImportedImage = withContext(Dispatchers.IO) {
        val scaled = decodeAndScaleBitmap(uri)
        encodeBitmapAtomically(scaled)
    }

    suspend fun importFromBytes(bytes: ByteArray): ImportedImage = withContext(Dispatchers.IO) {
        require(bytes.isNotEmpty()) { "Image bytes cannot be empty" }
        val scaled = decodeAndScaleBitmap(bytes)
        encodeBitmapAtomically(scaled)
    }

    private fun encodeBitmapAtomically(scaled: Bitmap): ImportedImage {
        val id = UUID.randomUUID().toString()
        val fileName = "$id.webp"
        val outFile = File(imagesDir, fileName)
        val tmpFile = File(imagesDir, "$id.webp.tmp")

        return try {
            val width = scaled.width.coerceAtLeast(1)
            val height = scaled.height.coerceAtLeast(1)

            FileOutputStream(tmpFile).use { fos ->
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
                fos.flush()
                runCatching { fos.fd.sync() }
            }

            if (!tmpFile.renameTo(outFile)) {
                error("Failed to finalize image file $fileName")
            }

            ImportedImage(
                id = id,
                fileName = fileName,
                width = width,
                height = height,
                aspectRatio = width.toFloat() / height.toFloat(),
            )
        } catch (t: Throwable) {
            tmpFile.delete()
            throw t
        } finally {
            if (!scaled.isRecycled) {
                scaled.recycle()
            }
        }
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

        // Read EXIF orientation from a fresh stream for API 26-27 (and ImageDecoder fallback).
        val orientation = readExifOrientation { resolver.openInputStream(uri) }

        // Pass 2: Subsample down near MAX_DIMENSION_PX
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(srcWidth, srcHeight, MAX_DIMENSION_PX)
        }
        val decodeStream = resolver.openInputStream(uri)
            ?: error("Unable to open image stream for decode: $uri")
        val decoded = decodeStream.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: error("Unable to decode image for $uri")

        val oriented = applyExifOrientation(decoded, orientation)
        if (oriented !== decoded) {
            decoded.recycle()
        }

        val scaled = scaleDownIfNeeded(oriented, MAX_DIMENSION_PX)
        if (scaled !== oriented) {
            oriented.recycle()
        }
        return scaled
    }

    private fun decodeAndScaleBitmap(bytes: ByteArray): Bitmap {
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)

        val srcWidth = boundsOptions.outWidth.coerceAtLeast(1)
        val srcHeight = boundsOptions.outHeight.coerceAtLeast(1)
        val orientation = readExifOrientation { ByteArrayInputStream(bytes) }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(srcWidth, srcHeight, MAX_DIMENSION_PX)
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
            ?: error("Unable to decode image from bytes")

        val oriented = applyExifOrientation(decoded, orientation)
        if (oriented !== decoded) {
            decoded.recycle()
        }

        val scaled = scaleDownIfNeeded(oriented, MAX_DIMENSION_PX)
        if (scaled !== oriented) {
            oriented.recycle()
        }
        return scaled
    }

    suspend fun cleanupOrphanFiles(
        validFileNames: Set<String>,
        gracePeriodMillis: Long = 0L,
    ) = withContext(Dispatchers.IO) {
        val files = imagesDir.listFiles() ?: return@withContext
        val now = System.currentTimeMillis()
        for (file in files) {
            if (!file.isFile) continue
            val ageMillis = now - file.lastModified()
            if (file.name.endsWith(".tmp")) {
                if (ageMillis >= STALE_TMP_MILLIS) {
                    file.delete()
                }
                continue
            }
            if (file.name !in validFileNames) {
                if (gracePeriodMillis > 0L && ageMillis < gracePeriodMillis) {
                    continue
                }
                file.delete()
            }
        }
    }

    fun createCameraCaptureTarget(): Pair<Uri, File> {
        val cameraDir = File(context.cacheDir, "camera").apply {
            if (!exists()) mkdirs()
        }
        val file = File(cameraDir, "capture_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return uri to file
    }

    fun shareUriForImage(imageFile: File): Uri =
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            imageFile,
        )

    suspend fun saveImageToGallery(
        imageFile: File,
        displayName: String = imageFile.nameWithoutExtension,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageFile.exists() && imageFile.isFile) {
                "Image file does not exist: ${imageFile.name}"
            }
            val safeBaseName = displayName.trim()
                .removeSuffix(".webp")
                .ifBlank { "noteup_${System.currentTimeMillis()}" }
            val fileName = "$safeBaseName.webp"
            val resolver = context.contentResolver

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/webp")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NoteUp")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val destUri = resolver.insert(collection, values)
                    ?: error("Failed to create MediaStore entry")
                try {
                    resolver.openOutputStream(destUri)?.use { out ->
                        imageFile.inputStream().use { input ->
                            input.copyTo(out)
                        }
                    } ?: error("Failed to open output stream for $destUri")

                    val completeValues = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(destUri, completeValues, null, null)
                    destUri
                } catch (t: Throwable) {
                    runCatching { resolver.delete(destUri, null, null) }
                    throw t
                }
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/webp")
                }
                val destUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Failed to create MediaStore entry")
                try {
                    resolver.openOutputStream(destUri)?.use { out ->
                        imageFile.inputStream().use { input ->
                            input.copyTo(out)
                        }
                    } ?: error("Failed to open output stream for $destUri")
                    destUri
                } catch (t: Throwable) {
                    runCatching { resolver.delete(destUri, null, null) }
                    throw t
                }
            }
        }
    }

    companion object {
        const val MAX_DIMENSION_PX = 1600
        const val WEBP_QUALITY = 82
        private const val STALE_TMP_MILLIS = 60L * 60L * 1000L

        internal fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
            var sampleSize = 1
            val longest = max(width, height)
            while (longest / (sampleSize * 2) >= maxDim) {
                sampleSize *= 2
            }
            return sampleSize
        }

        private fun readExifOrientation(openStream: () -> InputStream?): Int =
            runCatching {
                openStream()?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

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
