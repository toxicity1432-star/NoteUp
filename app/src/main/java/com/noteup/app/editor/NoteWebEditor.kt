package com.noteup.app.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.noteup.app.data.media.ImageStorageManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import kotlin.math.roundToInt

internal val BridgeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private data class PendingImageInsert(
    val imageId: String,
    val assetUrl: String,
    val aspectRatio: Float?,
)

private class WebViewSlot {
    var pooledHandle: PooledWebViewHandle? = null
    var standaloneWebView: WebView? = null
    val activeWebView: WebView?
        get() = pooledHandle?.webView ?: standaloneWebView
}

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

    fun focusEnd() {
        if (!isReady) return
        eval("window.NoteUpEditor && window.NoteUpEditor.focusEnd();")
    }

    fun resetForPool() {
        pendingContentJson = null
        pendingImages.clear()
        if (!isReady) return
        eval("window.NoteUpEditor && window.NoteUpEditor.resetForPool();")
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

    fun exportMarkdown(onResult: (String) -> Unit) {
        val view = webView
        if (!isReady || view == null) {
            onResult("")
            return
        }
        view.post {
            view.evaluateJavascript("window.NoteUpEditor ? window.NoteUpEditor.getMarkdown() : ''") { raw ->
                val decoded = runCatching {
                    if (raw.isNullOrBlank() || raw == "null") "" else BridgeJson.decodeFromString<String>(raw)
                }.getOrDefault("")
                onResult(decoded)
            }
        }
    }

    fun printToPdf(context: Context, jobName: String): Boolean {
        val view = webView ?: return false
        if (!isReady) return false
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
        val safeJobName = jobName.ifBlank { "NoteUp Document" }
        val startPrint = {
            runCatching {
                val adapter = view.createPrintDocumentAdapter(safeJobName)
                printManager.print(safeJobName, adapter, PrintAttributes.Builder().build())
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return startPrint().isSuccess
        }
        view.post { startPrint() }
        return true
    }

    private fun eval(script: String) {
        webView?.post {
            webView?.evaluateJavascript(script, null)
        }
    }
}

/**
 * Public bridge class exposed to standalone Android WebView via `addJavascriptInterface`.
 */
class AndroidBridgeReceiver(
    private val mainHandler: Handler,
    private val onReady: () -> Unit,
    private val onDocumentChanged: (DocumentUpdatePayload) -> Unit,
    private val onSelectionChanged: (SelectionState) -> Unit,
    private val onImagePreviewRequested: (imageId: String, src: String) -> Unit,
    private val onImageDeleted: (imageId: String) -> Unit,
    private val onDismissKeyboard: () -> Unit = {},
    private val onOpenExternalUrl: (String) -> Unit = {},
    private val onImagePasted: (ByteArray, String) -> Unit = { _, _ -> },
    private val onFindResults: (FindMatchState) -> Unit = {},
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

    @JavascriptInterface
    fun onOpenExternalUrl(url: String) {
        mainHandler.post { onOpenExternalUrl(url) }
    }

    @JavascriptInterface
    fun onImagePasted(base64Data: String, mimeType: String) {
        if (base64Data.isBlank()) return
        val bytes = runCatching { Base64.decode(base64Data, Base64.DEFAULT) }.getOrNull()
        if (bytes == null || bytes.isEmpty()) return
        mainHandler.post { onImagePasted(bytes, mimeType) }
    }

    @JavascriptInterface
    fun onFindResults(activeIndex: Int, total: Int) {
        val state = FindMatchState(activeIndex = activeIndex, total = total)
        mainHandler.post { onFindResults(state) }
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
    modifier: Modifier = Modifier,
    webViewPool: WebViewPool? = null,
    onDismissKeyboard: () -> Unit = {},
    onOpenExternalUrl: (String) -> Unit = {},
    onImagePasted: (ByteArray, String) -> Unit = { _, _ -> },
    onFindResults: (FindMatchState) -> Unit = {},
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val slot = remember { WebViewSlot() }
    val fontScale = LocalDensity.current.fontScale
    val latestTheme by rememberUpdatedState(themeTokens)
    val latestOnDocumentChanged by rememberUpdatedState(onDocumentChanged)
    val latestOnSelectionChanged by rememberUpdatedState(onSelectionChanged)
    val latestOnImagePreviewRequested by rememberUpdatedState(onImagePreviewRequested)
    val latestOnImageDeleted by rememberUpdatedState(onImageDeleted)
    val latestOnDismissKeyboard by rememberUpdatedState(onDismissKeyboard)
    val latestOnOpenExternalUrl by rememberUpdatedState(onOpenExternalUrl)
    val latestOnImagePasted by rememberUpdatedState(onImagePasted)
    val latestOnFindResults by rememberUpdatedState(onFindResults)
    val surfaceColorInt = remember(themeTokens.surface) {
        runCatching { AndroidColor.parseColor(themeTokens.surface) }.getOrDefault(AndroidColor.TRANSPARENT)
    }

    LaunchedEffect(themeTokens) {
        controller.applyTheme(themeTokens)
    }

    DisposableEffect(controller, webViewPool) {
        onDispose {
            controller.detach()
            slot.pooledHandle?.let { handle ->
                webViewPool?.release(handle)
                slot.pooledHandle = null
            }
            slot.standaloneWebView?.let { view ->
                (view.parent as? ViewGroup)?.removeView(view)
                runCatching {
                    view.stopLoading()
                    view.removeJavascriptInterface(JS_BRIDGE_NAME)
                    view.destroy()
                }
                slot.standaloneWebView = null
            }
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        update = { webView ->
            webView.setBackgroundColor(surfaceColorInt)
            val targetZoom = (fontScale * 100f).roundToInt().coerceIn(85, 200)
            if (webView.settings.textZoom != targetZoom) {
                webView.settings.textZoom = targetZoom
            }
        },
        factory = { context ->
            val dismissSoftKeyboard = {
                val view = slot.activeWebView
                if (view != null) {
                    val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(view.windowToken, 0)
                }
                latestOnDismissKeyboard()
            }

            val onSelectionWithImageCheck: (SelectionState) -> Unit = { state ->
                if (state.selectedImageId != null) {
                    dismissSoftKeyboard()
                }
                latestOnSelectionChanged(state)
            }

            if (webViewPool != null) {
                val callbacks = WebViewBridgeCallbacks(
                    onReady = {
                        controller.applyTheme(latestTheme)
                        controller.markReady()
                        slot.activeWebView?.animate()?.alpha(1f)?.setDuration(100L)?.start()
                    },
                    onDocumentChanged = { latestOnDocumentChanged(it) },
                    onSelectionChanged = onSelectionWithImageCheck,
                    onImagePreviewRequested = { imageId, src ->
                        latestOnImagePreviewRequested(imageId, src)
                    },
                    onImageDeleted = { latestOnImageDeleted(it) },
                    onDismissKeyboard = dismissSoftKeyboard,
                    onOpenExternalUrl = { latestOnOpenExternalUrl(it) },
                    onImagePasted = { bytes, mimeType -> latestOnImagePasted(bytes, mimeType) },
                    onFindResults = { latestOnFindResults(it) },
                )
                val handle = webViewPool.acquire(
                    context = context,
                    initialTheme = latestTheme,
                    callbacks = callbacks,
                )
                slot.pooledHandle = handle
                val webView = handle.webView
                webView.setBackgroundColor(surfaceColorInt)
                webView.settings.textZoom = (fontScale * 100f).roundToInt().coerceIn(85, 200)
                controller.attach(webView)
                controller.applyTheme(latestTheme)

                if (handle.isReady) {
                    webView.animate().cancel()
                    controller.markReady()
                    webView.alpha = 1f
                } else {
                    webView.alpha = 0f
                }
                webView
            } else {
                val assetLoader = WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                    .addPathHandler("/images/", LocalImagesPathHandler(imageStorage.imagesDir))
                    .build()

                WebView(context).apply {
                    slot.standaloneWebView = this
                    setBackgroundColor(surfaceColorInt)
                    alpha = 0f
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.setSupportZoom(false)
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.textZoom = (fontScale * 100f).roundToInt().coerceIn(85, 200)
                    isVerticalScrollBarEnabled = true

                    webViewClient = EditorWebViewClient(assetLoader, context)

                    val bridge = AndroidBridgeReceiver(
                        mainHandler = mainHandler,
                        onReady = {
                            controller.applyTheme(latestTheme)
                            controller.markReady()
                            animate().alpha(1f).setDuration(100L).start()
                        },
                        onDocumentChanged = { latestOnDocumentChanged(it) },
                        onSelectionChanged = onSelectionWithImageCheck,
                        onImagePreviewRequested = { imageId, src ->
                            latestOnImagePreviewRequested(imageId, src)
                        },
                        onImageDeleted = { latestOnImageDeleted(it) },
                        onDismissKeyboard = dismissSoftKeyboard,
                        onOpenExternalUrl = { latestOnOpenExternalUrl(it) },
                        onImagePasted = { bytes, mimeType -> latestOnImagePasted(bytes, mimeType) },
                        onFindResults = { latestOnFindResults(it) },
                    )
                    addJavascriptInterface(bridge, JS_BRIDGE_NAME)
                    controller.attach(this)
                    loadUrl(buildEditorInitialUrl(latestTheme))
                }
            }
        },
    )
}
