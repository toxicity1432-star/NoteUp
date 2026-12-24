package com.noteup.app.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.noteup.app.data.media.ImageStorageManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

private val BridgeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private data class PendingImageInsert(
    val imageId: String,
    val assetUrl: String,
    val aspectRatio: Float?,
)

class NoteEditorController {
    private var webView: WebView? = null
    private var isReady: Boolean = false
    private var pendingContentJson: String? = null
    private var pendingTheme: EditorThemeTokens? = null
    private val pendingImages = mutableListOf<PendingImageInsert>()

    internal fun attach(view: WebView) {
        webView = view
    }

    internal fun detach() {
        webView = null
        isReady = false
    }

    internal fun markReady() {
        isReady = true
        pendingTheme?.let { applyTheme(it) }
        pendingContentJson?.let { setContent(it) }
        if (pendingImages.isNotEmpty()) {
            val queued = pendingImages.toList()
            pendingImages.clear()
            queued.forEach { insertImage(it.imageId, it.assetUrl, it.aspectRatio) }
        }
    }

    fun setContent(contentJson: String) {
        pendingContentJson = contentJson
        if (!isReady) return
        val quoted = JSONObject.quote(contentJson)
        eval("window.NoteUpEditor && window.NoteUpEditor.setContent($quoted);")
    }

    fun applyTheme(theme: EditorThemeTokens) {
        pendingTheme = theme
        if (!isReady) return
        val encoded = JSONObject.quote(BridgeJson.encodeToString(theme))
        eval("window.NoteUpEditor && window.NoteUpEditor.applyTheme($encoded);")
    }

    fun insertImage(imageId: String, assetUrl: String, aspectRatio: Float?) {
        if (!isReady) {
            pendingImages.add(PendingImageInsert(imageId, assetUrl, aspectRatio))
            return
        }
        val qId = JSONObject.quote(imageId)
        val qUrl = JSONObject.quote(assetUrl)
        val ratioExpr = aspectRatio?.takeIf { it.isFinite() && it > 0f }?.toString() ?: "null"
        eval("window.NoteUpEditor && window.NoteUpEditor.insertImage($qId, $qUrl, $ratioExpr);")
    }

    fun execCommand(command: String, arg: Any? = null) {
        if (!isReady) return
        val qCmd = JSONObject.quote(command)
        val argExpr = when (arg) {
            null -> "undefined"
            is String -> JSONObject.quote(JSONObject.quote(arg))
            is Number, is Boolean -> JSONObject.quote(arg.toString())
            else -> JSONObject.quote(JSONObject.quote(arg.toString()))
        }
        eval("window.NoteUpEditor && window.NoteUpEditor.execCommand($qCmd, $argExpr);")
    }

    fun flushContent(onResult: (DocumentUpdatePayload?) -> Unit) {
        val view = webView
        if (!isReady || view == null) {
            onResult(null)
            return
        }
        view.evaluateJavascript("window.NoteUpEditor ? window.NoteUpEditor.flushContent() : ''") { raw ->
            val decoded = runCatching {
                if (raw.isNullOrBlank() || raw == "null") return@runCatching null
                val unwrapped = BridgeJson.decodeFromString<String>(raw)
                if (unwrapped.isBlank()) null else BridgeJson.decodeFromString<DocumentUpdatePayload>(unwrapped)
            }.getOrNull()
            onResult(decoded)
        }
    }

    private fun eval(script: String) {
        webView?.post {
            webView?.evaluateJavascript(script, null)
        }
    }
}

/**
 * Public bridge class exposed to Android WebView via `addJavascriptInterface`.
 */
class AndroidBridgeReceiver(
    private val mainHandler: Handler,
    private val onReady: () -> Unit,
    private val onDocumentChanged: (DocumentUpdatePayload) -> Unit,
    private val onSelectionChanged: (SelectionState) -> Unit,
    private val onImagePreviewRequested: (imageId: String, src: String) -> Unit,
    private val onImageDeleted: (imageId: String) -> Unit,
    private val onDismissKeyboard: () -> Unit = {},
) {
    @JavascriptInterface
    fun onEditorReady() {
        mainHandler.post { onReady() }
    }

    @JavascriptInterface
    fun onDocumentChanged(payloadJson: String) {
        val payload = runCatching {
            BridgeJson.decodeFromString<DocumentUpdatePayload>(payloadJson)
        }.getOrNull() ?: return
        mainHandler.post { onDocumentChanged(payload) }
    }

    @JavascriptInterface
    fun onSelectionChanged(stateJson: String) {
        val state = runCatching {
            BridgeJson.decodeFromString<SelectionState>(stateJson)
        }.getOrNull() ?: return
        mainHandler.post { onSelectionChanged(state) }
    }

    @JavascriptInterface
    fun onImagePreviewRequested(imageId: String, src: String) {
        mainHandler.post { onImagePreviewRequested(imageId, src) }
    }

    @JavascriptInterface
    fun onImageDeleted(imageId: String) {
        mainHandler.post { onImageDeleted(imageId) }
    }

    @JavascriptInterface
    fun onDismissKeyboard() {
        mainHandler.post { onDismissKeyboard() }
    }
}

/**
 * Serves local WebP images from `filesDir/images/` with an explicit `image/webp` MIME type
 * so all Android versions and OEM WebViews render inserted images reliably.
 */
private class LocalImagesPathHandler(private val imagesDir: File) : WebViewAssetLoader.PathHandler {
    override fun handle(path: String): WebResourceResponse? {
        val baseCanonical = runCatching { imagesDir.canonicalFile }.getOrNull() ?: return null
        val target = runCatching { File(baseCanonical, path).canonicalFile }.getOrNull() ?: return null
        if (!target.path.startsWith(baseCanonical.path + File.separator) || !target.isFile) {
            return null
        }
        val mime = when (target.extension.lowercase()) {
            "webp" -> "image/webp"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            else -> "application/octet-stream"
        }
        return runCatching {
            WebResourceResponse(mime, null, FileInputStream(target))
        }.getOrNull()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NoteWebEditor(
    controller: NoteEditorController,
    imageStorage: ImageStorageManager,
    themeTokens: EditorThemeTokens,
    onDocumentChanged: (DocumentUpdatePayload) -> Unit,
    onSelectionChanged: (SelectionState) -> Unit,
    onImagePreviewRequested: (imageId: String, src: String) -> Unit,
    onImageDeleted: (imageId: String) -> Unit,
    onDismissKeyboard: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestTheme by rememberUpdatedState(themeTokens)
    val latestOnDocumentChanged by rememberUpdatedState(onDocumentChanged)
    val latestOnSelectionChanged by rememberUpdatedState(onSelectionChanged)
    val latestOnImagePreviewRequested by rememberUpdatedState(onImagePreviewRequested)
    val latestOnImageDeleted by rememberUpdatedState(onImageDeleted)
    val latestOnDismissKeyboard by rememberUpdatedState(onDismissKeyboard)
    val surfaceColorInt = remember(themeTokens.surface) {
        runCatching { AndroidColor.parseColor(themeTokens.surface) }.getOrDefault(AndroidColor.TRANSPARENT)
    }

    LaunchedEffect(themeTokens) {
        controller.applyTheme(themeTokens)
    }

    DisposableEffect(controller) {
        onDispose {
            controller.detach()
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        update = { webView ->
            webView.setBackgroundColor(surfaceColorInt)
        },
        factory = { context ->
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                .addPathHandler("/images/", LocalImagesPathHandler(imageStorage.imagesDir))
                .build()

            WebView(context).apply {
                setBackgroundColor(surfaceColorInt)
                alpha = 0f
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(false)
                settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                isVerticalScrollBarEnabled = true

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
                }

                val dismissSoftKeyboard = {
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(windowToken, 0)
                    latestOnDismissKeyboard()
                }

                val bridge = AndroidBridgeReceiver(
                    mainHandler = mainHandler,
                    onReady = {
                        controller.markReady()
                        controller.applyTheme(latestTheme)
                        animate().alpha(1f).setDuration(100L).start()
                    },
                    onDocumentChanged = { latestOnDocumentChanged(it) },
                    onSelectionChanged = { state ->
                        if (state.selectedImageId != null) {
                            dismissSoftKeyboard()
                        }
                        latestOnSelectionChanged(state)
                    },
                    onImagePreviewRequested = { imageId, src ->
                        latestOnImagePreviewRequested(imageId, src)
                    },
                    onImageDeleted = { latestOnImageDeleted(it) },
                    onDismissKeyboard = dismissSoftKeyboard,
                )
                addJavascriptInterface(bridge, "NoteUpAndroid")
                controller.attach(this)

                val mode = if (latestTheme.isDark) "dark" else "light"
                val initialUrl = android.net.Uri.parse("https://appassets.androidplatform.net/assets/editor/index.html")
                    .buildUpon()
                    .appendQueryParameter("theme", mode)
                    .appendQueryParameter("bg", latestTheme.surface)
                    .appendQueryParameter("fg", latestTheme.onSurface)
                    .build()
                    .toString()
                loadUrl(initialUrl)
            }
        },
    )
}
