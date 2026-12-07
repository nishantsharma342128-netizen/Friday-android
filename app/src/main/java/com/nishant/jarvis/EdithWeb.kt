package com.nishant.jarvis

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/**
 * v1.13: a WebView that shows an EDITH project from memory at https://edith.preview/ (real https origin, so localStorage
 * works per project), captures JS errors (window.onerror, unhandled promise rejections, console.error, missing local files)
 * for "Auto-fix errors", and switches mobile/desktop width. Network stays on (Tailwind CDN, Google Fonts, picsum).
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface", "AddJavascriptInterface")
class EdithWebView(ctx: Context, val allowAi: Boolean = false) : WebView(ctx) {
    companion object {
        const val HOST = "edith.preview"
        const val ORIGIN = "https://$HOST/"
        /** v1.65.1: shown when the project has no files yet — the previous site must never stay on screen. */
        const val EMPTY_HTML = "<!DOCTYPE html><html><head><meta name=viewport content='width=device-width,initial-scale=1'></head>" +
            "<body style='margin:0;display:flex;align-items:center;justify-content:center;height:100vh;font:16px sans-serif;background:#0d0b1e;color:#ddd;text-align:center'>" +
            "<div>📄<br><br>Abhi koi file nahi bani.<br><small>Website banne ke baad yahan dikhegi.</small></div></body></html>"
        /** Replaces a site's own service worker in the preview: unregisters itself and wipes its caches (no stale site). */
        const val KILL_SW = "self.addEventListener('install',function(){self.skipWaiting()});self.addEventListener('activate',function(e){e.waitUntil(" +
            "caches.keys().then(function(k){return Promise.all(k.map(function(x){return caches.delete(x)}))}).then(function(){return self.registration.unregister()}))});"
        val NO_STORE: Map<String, String> = mapOf("Cache-Control" to "no-store, no-cache, must-revalidate", "Pragma" to "no-cache")
        @Volatile var current: EdithWebView? = null
        fun previewUrl(entry: String, projectId: String?, ts: Long): String =
            ORIGIN + entry.trimStart('/') + "?p=" + android.net.Uri.encode(projectId ?: "x") + "&v=" + ts
        fun pickEntry(files: Map<String, String>, entry: String): String =
            if (files.containsKey(entry)) entry else if (files.containsKey("index.html")) "index.html" else files.keys.firstOrNull { it.endsWith(".html") || it.endsWith(".htm") } ?: entry
        const val CATCHER = "<script>/*Friday:catch*/(function(){function s(m){try{EdithBridge.err(String(m).slice(0,400))}catch(e){}}" +
            "window.addEventListener('error',function(e){if(e&&e.target&&e.target!==window&&(e.target.src||e.target.href)){s('Load failed: '+(e.target.src||e.target.href));return;}" +
            "s((e.message||'Error')+' ('+String(e.filename||'').split('/').pop()+':'+(e.lineno||0)+')')},true);" +
            "window.addEventListener('unhandledrejection',function(e){s('Promise: '+(e.reason&&e.reason.message||e.reason))});})();</script>"

        /** Put the error catcher first in <head> (before any page script). Pure. */
        fun withCatcher(html: String): String {
            val h = Regex("(?i)<head[^>]*>").find(html)
            return if (h != null) html.substring(0, h.range.last + 1) + CATCHER + html.substring(h.range.last + 1) else CATCHER + html
        }
    }

    @Volatile var pageHost: String? = null
    var files: Map<String, String> = emptyMap()
    var binary: Map<String, ByteArray> = emptyMap()
    val errors = ArrayList<String>()
    var onErrors: ((List<String>) -> Unit)? = null
    var desktop = false
        set(v) { field = v; applyMode() }

    private val mobileUa: String

    init {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE   // v1.65.1: preview never shows a cached old site
        try {
            android.webkit.ServiceWorkerController.getInstance().apply {
                serviceWorkerWebSettings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                setServiceWorkerClient(object : android.webkit.ServiceWorkerClient() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? = current?.serve(request.url)
                })
            }
        } catch (_: Throwable) {}
        mobileUa = settings.userAgentString ?: ""
        setBackgroundColor(0xFFFFFFFF.toInt())
        addJavascriptInterface(EdithBridge { m -> post { addError(m) } }, "EdithBridge")
        // v1.22: AI web apps in the in-app PREVIEW only — his key stays native (never in the page, never exported)
        if (allowAi) addJavascriptInterface(EdithAiBridge({ pageHost == HOST }, { js -> if (pageHost == HOST) evaluateJavascript(js, null) }), "JarvisAI")
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) addError(m.message().take(300) + " (" + (m.sourceId() ?: "").substringAfterLast('/') + ":" + m.lineNumber() + ")")
                return true
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? = serve(req.url)
            /** Links out of the project (YouTube, wa.me, tel:, mailto:) open in their own app / Chrome; in-project pages stay here. */
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url ?: return false
                if (u.host == HOST) return false
                if (!req.isForMainFrame) return false
                try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                return true
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { pageHost = try { android.net.Uri.parse(url ?: "").host } catch (_: Exception) { null } }
            override fun onPageFinished(view: WebView, url: String?) { if (clearHistoryNext) { clearHistoryNext = false; try { clearHistory() } catch (_: Throwable) {} }; if (desktop) evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.content='width=1200';})()", null) }
        }
    }


    /** Serves the CURRENT project's files at https://edith.preview/ — never a cached copy (no-store), and the site's own
     *  service worker is replaced by a kill-switch so an old site's cache-first worker can't show the previous website. */
    fun serve(u: android.net.Uri?): WebResourceResponse? {
        u ?: return null
        if (u.host != HOST) return null
        var path = (u.path ?: "/").trimStart('/')
        if (path.isEmpty() || path.endsWith("/")) path += "index.html"
        if (path == "sw.js" || path.endsWith("/sw.js") || path == "service-worker.js") return ok("application/javascript", KILL_SW.toByteArray(Charsets.UTF_8))
        val text = files[path]
        if (text != null) {
            val body = if (path.endsWith(".html") || path.endsWith(".htm")) withCatcher(text) else text
            return ok(EdithServer.mime(path).substringBefore(';'), body.toByteArray(Charsets.UTF_8), "utf-8")
        }
        binary[path]?.let { return ok(EdithServer.mime(path), it, null) }
        if (path != "favicon.ico") post { addError("Missing file: $path") }
        return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", NO_STORE, ByteArrayInputStream(ByteArray(0)))
    }
    private fun ok(mime: String, b: ByteArray, enc: String? = null) = WebResourceResponse(mime, enc, 200, "OK", NO_STORE, ByteArrayInputStream(b))

    private fun addError(m: String) {
        if (errors.size >= 30 || errors.contains(m)) return
        errors.add(m); onErrors?.invoke(errors.toList())
    }

    private fun applyMode() {
        settings.userAgentString = if (desktop) "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36" else mobileUa
        reloadSite()
    }

    /** v1.65.1: which project the view shows now, the URL it loaded, and whether it shows the "no files yet" page. */
    var shownProject: String? = null; private set
    var lastUrl: String? = null; private set
    var showingEmpty = false; private set
    private var shownKey: String? = null
    private var clearHistoryNext = false

    /**
     * Shows exactly [files] of project [projectId]. A different project or changed files → WebView cache + back-history
     * cleared and a cache-busting URL (?p=<project>&v=<time>); 0 files → "abhi koi file nahi bani", never the previous site.
     */
    fun show(files: Map<String, String>, binary: Map<String, ByteArray> = emptyMap(), entry: String = "index.html", projectId: String? = null) {
        val key = (projectId ?: "-") + ":" + files.hashCode() + ":" + binary.keys.hashCode()
        if (key != shownKey || projectId != shownProject) { try { clearCache(true) } catch (_: Throwable) {}; clearHistoryNext = true }
        this.files = files; this.binary = binary
        shownProject = projectId; shownKey = key
        errors.clear(); onErrors?.invoke(emptyList())
        current = this
        if (files.isEmpty()) {
            showingEmpty = true; lastUrl = null
            loadDataWithBaseURL(null, EMPTY_HTML, "text/html", "utf-8", null)
            return
        }
        showingEmpty = false
        load(pickEntry(files, entry))
    }

    private fun load(entry: String) {
        val u = previewUrl(entry, shownProject, System.currentTimeMillis())
        lastUrl = u; loadUrl(u)
    }

    fun reloadSite() { errors.clear(); onErrors?.invoke(emptyList()); if (files.isNotEmpty()) load(pickEntry(files, "index.html")) }
}

/** JS → app error channel (named class so R8 keeps the @JavascriptInterface method; see proguard-rules.pro). */
class EdithBridge(private val onErr: (String) -> Unit) {
    @JavascriptInterface fun err(m: String) { onErr(m) }
}
