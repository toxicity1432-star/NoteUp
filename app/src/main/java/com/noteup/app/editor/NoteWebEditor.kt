package com.noteup.app.editor

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.noteup.app.data.media.ImageStorageManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject

private val BridgeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

class NoteEditorController {
    private var webView: WebView? = null
    private var isReady: Boolean = false
    private var pendingContentJson: String? = null
    private var pendingTheme: EditorThemeTokens? = null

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
        if (!isReady) return
        val qId = JSONObject.quote(imageId)
        val qUrl = JSONObject.quote(assetUrl)
        val ratioExpr = aspectRatio?.toString() ?: "null"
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
                // evaluateJavascript returns a JSON-encoded string literal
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

private class AndroidBridgeReceiver(
    private val mainHandler: Handler,
    private val onReady: () -> Unit,
    private val onDocumentChanged: (DocumentUpdatePayload) -> Unit,
    private val onSelectionChanged: (SelectionState) -> Unit,
    private val onImagePreviewRequested: (imageId: String, src: String) -> Unit,
    private val onImageDeleted: (imageId: String) -> Unit,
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
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NoteWebEditor(
    controller: NoteEditorController,
    imageStorage: ImageStorageManager,
    themeTokens: EditorThemeTokens,
    onDocumentChanged: (DocumentUpdatePayload) -> Unit,
    onSelectionChanged: (SelectionState) -> Unit,
    onImagePreviewRequested: (imageId: String) -> Unit,
    onImageDeleted: (imageId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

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
        factory = { context ->
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                .addPathHandler(
                    "/images/",
                    WebViewAssetLoader.InternalStoragePathHandler(context, imageStorage.imagesDir),
                )
                .build()

            WebView(context).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(false)
                isVerticalScrollBarEnabled = true

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
                }

                val bridge = AndroidBridgeReceiver(
                    mainHandler = mainHandler,
                    onReady = {
                        controller.markReady()
                        controller.applyTheme(themeTokens)
                    },
                    onDocumentChanged = onDocumentChanged,
                    onSelectionChanged = onSelectionChanged,
                    onImagePreviewRequested = { imageId, _ -> onImagePreviewRequested(imageId) },
                    onImageDeleted = onImageDeleted,
                )
                addJavascriptInterface(bridge, "NoteUpAndroid")
                controller.attach(this)
                loadUrl("https://appassets.androidplatform.net/assets/editor/index.html")
            }
        },
    )
}
