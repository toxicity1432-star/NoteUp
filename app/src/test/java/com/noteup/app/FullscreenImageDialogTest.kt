package com.noteup.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.noteup.app.ui.theme.NoteUpTheme
import com.noteup.app.ui.viewer.FullscreenImageContent
import com.noteup.app.ui.viewer.FullscreenImageDialog
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi", application = android.app.Application::class)
class FullscreenImageDialogTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun rendersFullscreenImageDialogAndDismissesOnClose() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleFile = createSamplePhotoFile(context)
        var dismissed = false

        composeRule.setContent {
            NoteUpTheme {
                FullscreenImageDialog(
                    imageFile = sampleFile,
                    onDismiss = { dismissed = true },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithContentDescription("Fullscreen image preview").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        composeRule.onNodeWithContentDescription("Close fullscreen preview").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun capturesFullscreenPreviewScreenshot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleFile = createSamplePhotoFile(context)

        composeRule.setContent {
            NoteUpTheme {
                FullscreenImageContent(
                    imageFile = sampleFile,
                    onDismiss = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithContentDescription("Fullscreen image preview").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.waitForIdle()

        val outPath = System.getProperty("noteup.screenshot.out")
        if (!outPath.isNullOrBlank()) {
            composeRule.runOnUiThread {
                val rootView = composeRule.activity.window.decorView
                val bmp = Bitmap.createBitmap(
                    rootView.width.coerceAtLeast(1),
                    rootView.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                val canvas = Canvas(bmp)
                rootView.draw(canvas)
                val outFile = File(outPath)
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                bmp.recycle()
            }
        }
    }

    @Test
    fun missingOrCorruptImageShowsErrorAndRendersOptionalActionButtons() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val corruptFile = File(context.cacheDir, "corrupt_preview_photo.webp").apply {
            writeText("not-a-valid-image-payload")
        }
        var shared = false
        var saved = false
        var dismissed = false

        composeRule.setContent {
            NoteUpTheme {
                FullscreenImageContent(
                    imageFile = corruptFile,
                    onDismiss = { dismissed = true },
                    onShare = { shared = true },
                    onSaveToGallery = { saved = true },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithText("Couldn't load image").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        composeRule.onNodeWithContentDescription("Share image").assertIsDisplayed().performClick()
        assertTrue(shared)

        composeRule.onNodeWithContentDescription("Save image to gallery").assertIsDisplayed().performClick()
        assertTrue(saved)

        composeRule.onNodeWithText("Close").assertIsDisplayed().performClick()
        assertTrue(dismissed)
    }

    private fun createSamplePhotoFile(context: Context): File {
        val bmp = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val skyPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, 600f,
                Color.parseColor("#1D4ED8"),
                Color.parseColor("#93C5FD"),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, 800f, 600f, skyPaint)

        val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDE047") }
        canvas.drawCircle(620f, 150f, 56f, sunPaint)

        val m1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E3A8A") }
        val path1 = android.graphics.Path().apply {
            moveTo(0f, 600f); lineTo(240f, 260f); lineTo(500f, 600f); close()
        }
        canvas.drawPath(path1, m1)

        val m2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
        val path2 = android.graphics.Path().apply {
            moveTo(300f, 600f); lineTo(560f, 230f); lineTo(800f, 600f); close()
        }
        canvas.drawPath(path2, m2)

        val file = File(context.cacheDir, "sample_preview_photo.webp")
        FileOutputStream(file).use { fos ->
            bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, fos)
        }
        bmp.recycle()
        return file
    }
}
