package com.noteup.app.editor

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.noteup.app.data.media.ImageStorageManager
import java.io.File
import java.io.FileInputStream

internal const val JS_BRIDGE_NAME = "NoteUpAndroid"
internal const val EDITOR_ASSET_HOST = "appassets.androidplatform.net"
internal const val EDITOR_ASSET_VERSION = "10"

/**
 * Callbacks forwarded from the TipTap WebView JS bridge to the active Compose editor.
 */
data class WebViewBridgeCallbacks(
    val onReady: () -> Unit = {},
    val onDocumentChanged: (DocumentUpdatePayload) -> Unit = {},
    val onSelectionChanged: (SelectionState) -> Unit = {},
    val onImagePreviewRequested: (imageId: String, src: String) -> Unit = { _, _ -> },
    val onImageDeleted: (imageId: String) -> Unit = {},
    val onDismissKeyboard: () -> Unit = {},
    val onOpenExternalUrl: (url: String) -> Unit = {},
    val onImagePasted: (bytes: ByteArray, mimeType: String) -> Unit = { _, _ -> },
    val onFindResults: (FindMatchState) -> Unit = {},
)

/**
 * Mutable JS bridge wrapper attached once to a pooled WebView via `addJavascriptInterface`.
 * Callbacks are swapped when a note acquires the WebView and cleared to no-op on release.
 */
class BridgeDelegate(
    private val mainHandler: Handler,
    private val onInternalReady: () -> Unit = {},
) {
    @Volatile
    var callbacks: WebViewBridgeCallbacks = WebViewBridgeCallbacks()

    @JavascriptInterface
    fun onEditorReady() {
        mainHandler.post {
            onInternalReady()
            callbacks.onReady()
        }
    }

    @JavascriptInterface
    fun onDocumentChanged(payloadJson: String) {
        val payload = runCatching {
            BridgeJson.decodeFromString<DocumentUpdatePayload>(payloadJson)
        }.getOrNull() ?: return
        mainHandler.post { callbacks.onDocumentChanged(payload) }
    }

    @JavascriptInterface
    fun onSelectionChanged(stateJson: String) {
        val state = runCatching {
            BridgeJson.decodeFromString<SelectionState>(stateJson)
        }.getOrNull() ?: return
        mainHandler.post { callbacks.onSelectionChanged(state) }
    }

    @JavascriptInterface
    fun onImagePreviewRequested(imageId: String, src: String) {
        mainHandler.post { callbacks.onImagePreviewRequested(imageId, src) }
    }

    @JavascriptInterface
    fun onImageDeleted(imageId: String) {
        mainHandler.post { callbacks.onImageDeleted(imageId) }
    }

    @JavascriptInterface
    fun onDismissKeyboard() {
        mainHandler.post { callbacks.onDismissKeyboard() }
    }

    @JavascriptInterface
    fun onOpenExternalUrl(url: String) {
        mainHandler.post { callbacks.onOpenExternalUrl(url) }
    }

    @JavascriptInterface
    fun onImagePasted(base64Data: String, mimeType: String) {
        if (base64Data.isBlank()) return
        val bytes = runCatching { Base64.decode(base64Data, Base64.DEFAULT) }.getOrNull()
        if (bytes == null || bytes.isEmpty()) return
        mainHandler.post { callbacks.onImagePasted(bytes, mimeType) }
    }

    @JavascriptInterface
    fun onFindResults(activeIndex: Int, total: Int) {
        val state = FindMatchState(activeIndex = activeIndex, total = total)
        mainHandler.post { callbacks.onFindResults(state) }
    }
}

/**
 * Serves local WebP/PNG/JPEG images from `filesDir/images/` with explicit MIME types and
 * immutable cache headers so Android WebViews render and cache inserted images reliably.
 */
internal class LocalImagesPathHandler(private val imagesDir: File) : WebViewAssetLoader.PathHandler {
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
            WebResourceResponse(
                mime,
                null,
                200,
                "OK",
                mapOf("Cache-Control" to "public, max-age=31536000, immutable"),
                FileInputStream(target),
            )
        }.getOrNull()
    }
}

internal class EditorWebViewClient(
    private val assetLoader: WebViewAssetLoader,
    context: Context,
) : WebViewClient() {
    private val appContext = context.applicationContext

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ): Boolean {
        val uri = request.url ?: return true
        val scheme = uri.scheme?.lowercase()
        val isExternalSafeScheme = scheme == "http" || scheme == "https" || scheme == "mailto"
        if (isExternalSafeScheme && uri.host != EDITOR_ASSET_HOST) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(intent)
            }
        }
        return true
    }
}

internal fun buildEditorInitialUrl(themeTokens: EditorThemeTokens?): String {
    val builder = Uri.parse("https://$EDITOR_ASSET_HOST/assets/editor/index.html")
        .buildUpon()
        .appendQueryParameter("v", EDITOR_ASSET_VERSION)
    if (themeTokens != null) {
        val mode = if (themeTokens.isDark) "dark" else "light"
        builder
            .appendQueryParameter("theme", mode)
            .appendQueryParameter("bg", themeTokens.surface)
            .appendQueryParameter("fg", themeTokens.onSurface)
    }
    return builder.build().toString()
}

class PooledWebViewHandle internal constructor(
    val webView: WebView,
    internal val contextWrapper: MutableContextWrapper,
    internal val bridge: BridgeDelegate,
    internal val isPooled: Boolean,
    private val readyProvider: () -> Boolean,
) {
    val isReady: Boolean
        get() = readyProvider()
}

/**
 * Manages a single pre-warmed reusable [WebView] backed by [MutableContextWrapper] so opening
 * subsequent notes is instantaneous without leaking an Activity context.
 */
class WebViewPool(
    context: Context,
    private val imageStorage: ImageStorageManager,
) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private class WarmWebViewEntry(
        val webView: WebView,
        val contextWrapper: MutableContextWrapper,
        val bridge: BridgeDelegate,
    ) {
        @Volatile
        var isReady: Boolean = false
    }

    private var warmEntry: WarmWebViewEntry? = null
    private var inUse: Boolean = false

    /**
     * Safe, idempotent main-thread call to allocate and load `index.html` ahead of time.
     * Failures (for example under Robolectric where WebView is unavailable) are caught safely.
     */
    fun prewarm(themeTokens: EditorThemeTokens? = null) {
        val action = {
            if (warmEntry == null) {
                runCatching {
                    warmEntry = createEntry(
                        baseContext = appContext,
                        initialTheme = themeTokens,
                        initialCallbacks = WebViewBridgeCallbacks(),
                    )
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    /**
     * Acquires the pooled WebView, swapping its [MutableContextWrapper.baseContext] to [context],
     * attaching [callbacks], and detaching it from any previous parent [ViewGroup].
     * If the pooled WebView is currently in use by another active screen, returns a temporary
     * standalone handle that will be destroyed on [release].
     */
    fun acquire(
        context: Context,
        initialTheme: EditorThemeTokens,
        callbacks: WebViewBridgeCallbacks,
    ): PooledWebViewHandle {
        val existing = warmEntry
        if (existing == null) {
            val created = createEntry(
                baseContext = context,
                initialTheme = initialTheme,
                initialCallbacks = callbacks,
            )
            warmEntry = created
            inUse = true
            return PooledWebViewHandle(
                webView = created.webView,
                contextWrapper = created.contextWrapper,
                bridge = created.bridge,
                isPooled = true,
                readyProvider = { created.isReady },
            )
        }

        if (!inUse) {
            inUse = true
            (existing.webView.parent as? ViewGroup)?.removeView(existing.webView)
            existing.contextWrapper.baseContext = context
            existing.bridge.callbacks = callbacks
            return PooledWebViewHandle(
                webView = existing.webView,
                contextWrapper = existing.contextWrapper,
                bridge = existing.bridge,
                isPooled = true,
                readyProvider = { existing.isReady },
            )
        }

        val overflow = createEntry(
            baseContext = context,
            initialTheme = initialTheme,
            initialCallbacks = callbacks,
        )
        return PooledWebViewHandle(
            webView = overflow.webView,
            contextWrapper = overflow.contextWrapper,
            bridge = overflow.bridge,
            isPooled = false,
            readyProvider = { overflow.isReady },
        )
    }

    /**
     * Releases a previously acquired handle back to the pool (detaching it from its parent,
     * clearing callbacks to no-op, resetting editor state in JS, and restoring `appContext`).
     */
    fun release(handle: PooledWebViewHandle) {
        (handle.webView.parent as? ViewGroup)?.removeView(handle.webView)
        handle.bridge.callbacks = WebViewBridgeCallbacks()

        if (handle.isPooled) {
            runCatching {
                handle.webView.evaluateJavascript(
                    "window.NoteUpEditor && window.NoteUpEditor.resetForPool();",
                    null,
                )
            }
            handle.contextWrapper.baseContext = appContext
            inUse = false
        } else {
            runCatching {
                handle.webView.stopLoading()
                handle.webView.removeJavascriptInterface(JS_BRIDGE_NAME)
                handle.webView.destroy()
            }
            handle.contextWrapper.baseContext = appContext
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createEntry(
        baseContext: Context,
        initialTheme: EditorThemeTokens?,
        initialCallbacks: WebViewBridgeCallbacks,
    ): WarmWebViewEntry {
        val contextWrapper = MutableContextWrapper(baseContext)
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(appContext))
            .addPathHandler("/images/", LocalImagesPathHandler(imageStorage.imagesDir))
            .build()

        var entryRef: WarmWebViewEntry? = null
        val bridge = BridgeDelegate(
            mainHandler = mainHandler,
            onInternalReady = { entryRef?.isReady = true },
        ).apply {
            callbacks = initialCallbacks
        }

        val webView = WebView(contextWrapper).apply {
            val bgColor = initialTheme?.surface?.let {
                runCatching { AndroidColor.parseColor(it) }.getOrNull()
            } ?: AndroidColor.TRANSPARENT
            setBackgroundColor(bgColor)
            alpha = 0f
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportZoom(false)
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            isVerticalScrollBarEnabled = true

            webViewClient = EditorWebViewClient(assetLoader, appContext)
            addJavascriptInterface(bridge, JS_BRIDGE_NAME)
            loadUrl(buildEditorInitialUrl(initialTheme))
        }

        val entry = WarmWebViewEntry(
            webView = webView,
            contextWrapper = contextWrapper,
            bridge = bridge,
        )
        entryRef = entry
        return entry
    }
}
