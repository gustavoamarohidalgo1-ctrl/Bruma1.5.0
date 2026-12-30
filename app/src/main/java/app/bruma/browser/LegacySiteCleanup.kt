package app.bruma.browser

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.ServiceWorkerController
import android.webkit.ServiceWorkerWebSettings
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.net.URI
import java.util.UUID

/**
 * On old WebViews WebStorage.deleteAllData() can leave both service workers
 * and Cache Storage behind. Only after the caller closes every affected tab,
 * run a fixed local document for each remaining HTTP(S) storage origin.
 * Never navigate to the site, load resources, accept a script from the site,
 * or expose an Android interface. Only a completion boolean crosses back.
 */
internal class LegacySiteCleanup(
    private val context: Context,
    private val profile: String?,
    private val done: (Boolean) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var origins = emptyList<String>()
    private var index = 0
    private var checking = false
    private var finished = false
    private var valid = true
    private var workerSettings: ServiceWorkerWebSettings? = null
    private var wasBlocked = true
    @Volatile private var marker = ""
    @Volatile private var localUrl = ""

    @SuppressLint("SetJavaScriptEnabled")
    fun start(entries: Set<String>) {
        if (entries.isEmpty()) { finish(true); return }
        origins = entries.mapNotNull { storageOrigin(it) }.distinct()
        if (origins.size!=entries.size) valid = false
        if (origins.isEmpty()) { finish(false); return }
        main.postDelayed({ finish(false) },20_000L)
        runCatching {
            val view = requireNotNull(Silence.create(context,profile))
            web = view
            val controller = if (profile!=null) {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    val isolated = WebViewCompat.getProfile(view)
                    check(isolated.name==profile)
                    isolated.serviceWorkerController
                } else error("Private WebView profile unavailable")
            } else ServiceWorkerController.getInstance()
            val settings = controller.serviceWorkerWebSettings
            wasBlocked = settings.blockNetworkLoads
            workerSettings = settings
            settings.blockNetworkLoads = true
            view.settings.apply {
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                blockNetworkImage = true
                javaScriptCanOpenWindowsAutomatically = false
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                javaScriptEnabled = false
                setGeolocationEnabled(false)
            }
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, r: WebResourceRequest): WebResourceResponse {
                    // Network access is disabled independently. Provide one
                    // local response and refuse every other request.
                    if (!r.isForMainFrame || r.url.toString()!=localUrl || r.method!="GET")
                        return Filters.blockedResponse()
                    return WebResourceResponse("text/html","UTF-8",200,"OK",mapOf(
                        "Cache-Control" to "no-store","Referrer-Policy" to "no-referrer",
                        "Content-Security-Policy" to "default-src 'none'; base-uri 'none'; form-action 'none'"
                    ),"""<!doctype html><title>$marker</title><i id="$marker"></i>""".byteInputStream())
                }
                override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest) = true
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    finish(false)
                    return true
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (view!==web || finished || checking || index>=origins.size) return
                    // Older providers can send duplicate completion events for a
                    // preceding document. They cannot authorize the next origin.
                    if (url!=localUrl) return
                    runCatching {
                        check(view.url==localUrl && view.title==marker)
                        check(Silence.audit(view)!=Silence.Check.FAILED)
                        checking = true
                        // Only our non-executable document may run the fixed cleanup.
                        view.settings.javaScriptEnabled = true
                        clear(view,index)
                    }.onFailure { finish(false) }
                }
            }
            next()
        }.onFailure { finish(false) }
    }

    private fun next() {
        if (finished) return
        if (index>=origins.size) { finish(valid); return }
        val view = web ?: return
        if (Silence.audit(view)==Silence.Check.FAILED) { finish(false); return }
        checking = false
        marker = "bruma-"+UUID.randomUUID().toString()
        localUrl = origins[index]+"/.bruma-local-cleanup"
        runCatching { view.settings.javaScriptEnabled=false; view.loadUrl(localUrl) }
            .onFailure { finish(false) }
    }

    private fun clear(view: WebView, task: Int) {
        val expected = JSONObject.quote(origins[task])
        val script = """
            (async function() {
                if (!document.getElementById('$marker') || window.origin!==$expected) {
                    window.cleanupFinished=false;
                    return;
                }
                try {
                    if ('serviceWorker' in navigator) {
                        const entries=await navigator.serviceWorker.getRegistrations();
                        await Promise.all(entries.map(r=>r.unregister()));
                    }
                    if ('caches' in window) {
                        const keys=await caches.keys();
                        await Promise.all(keys.map(k=>caches.delete(k)));
                    }
                    const workers='serviceWorker' in navigator ? await navigator.serviceWorker.getRegistrations() : [];
                    const keys='caches' in window ? await caches.keys() : [];
                    localStorage.clear();
                    if (window.indexedDB && indexedDB.databases) {
                        for (const db of await indexedDB.databases()) {
                            await new Promise((resolve,reject)=>{
                                const removal=indexedDB.deleteDatabase(db.name);
                                removal.onsuccess=resolve;
                                removal.onerror=removal.onblocked=reject;
                            });
                        }
                    }
                    const databases=window.indexedDB && indexedDB.databases ? await indexedDB.databases() : [];
                    window.cleanupFinished=!workers.length && !keys.length && !databases.length && localStorage.length===0;
                } catch (_) { window.cleanupFinished=false; }
            })();
            true
        """.trimIndent()
        runCatching {
            view.evaluateJavascript(script) {
                if (!finished && index==task && view===web) poll(view,task,0)
            }
        }.onFailure { finish(false) }
    }

    private fun poll(view: WebView, task: Int, pass: Int) {
        if (finished || task!=index || view!==web) return
        runCatching {
            view.evaluateJavascript("window.cleanupFinished") { result ->
                if (finished || task!=index || view!==web) return@evaluateJavascript
                if (result=="null" && pass<30) {
                    main.postDelayed({ poll(view,task,pass+1) },60)
                } else {
                    if (result!="true") valid = false
                    index++
                    main.post { next() }
                }
            }
        }.onFailure { finish(false) }
    }

    private fun finish(success: Boolean) {
        if (finished) return
        finished = true
        main.removeCallbacksAndMessages(null)
        val old = web
        web = null
        origins = emptyList()
        localUrl = ""
        val closed = runCatching { old?.destroy() }.isSuccess
        val restored = runCatching { workerSettings?.blockNetworkLoads = wasBlocked }.isSuccess
        workerSettings = null
        done(success && closed && restored)
    }

    companion object {
        internal fun storageOrigin(raw: String): String? = runCatching {
            val value = URI(Urls.http(raw) ?: return null)
            if (value.host.isNullOrBlank() || value.rawUserInfo!=null || !value.rawPath.isNullOrEmpty() && value.rawPath!="/" ||
                value.rawQuery!=null || value.rawFragment!=null) return null
            val name = value.scheme.lowercase()
            val port = if (value.port==if (name=="https") 443 else 80) -1 else value.port
            URI(name,null,value.host.lowercase(),port,null,null,null).toASCIIString()
        }.getOrNull()
    }
}
