package app.bruma.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.graphics.createBitmap
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.concurrent.atomic.AtomicLong

class Tab(val privateMode: Boolean, initial: Entry = Entry("",""), restored: Boolean = true) {
    var view: WebView? = null
    var title = initial.title
    @Volatile var url = initial.url
    var home = initial.home || initial.url.isEmpty()
    var desktop = initial.desktop
    var paused = false
    @Volatile internal var navigation = NavigationState()
    internal var signals: NavigationSignals? = null
    val pending get() = navigation.attempt!=null
    val stopping get() = pending || progress<100
    var committed: Entry? = initial.takeIf { restored && it.url.isNotEmpty() }
    var restoredMute = 0
    internal var checkedDocument = -1L
    internal var documentTimeout: Runnable? = null
    val guardConfirmed get() = view!=null && error==null && checkedDocument==document && !pending && source.isNotEmpty()
    val popupGate = PopupGate()
    var progress = 100
    var error: PageError? = null
    internal var readingSpot: ReadingSpot? = null
    var thumbnail: Bitmap? = null
    var favicon: Bitmap? = null
    var snapshot: Bundle? = null
    val source get() = navigation.page.url
    val rejectedHosts get() = navigation.page.stats.hosts
    val pageCounts get() = navigation.page.stats.counts
    val count get() = pageCounts.requests
    val popups get() = pageCounts.popups
    var lastUse = 0L
    var mobileAgent = ""
    var visited = ""
    @Volatile var document = 0L
    val displayName get() = if (home) "Nueva pestaña" else title.ifBlank { Urls.label(url) }
    fun record(): Entry {
        val page = if (pending || error!=null) committed ?: return Entry("","") else null
        return Entry(page?.url ?: url,page?.title ?: title,home = home,desktop = desktop)
    }

    fun capture() {
        val web = view ?: return
        if (privateMode || web.width < 2 || web.height < 2 || !web.isAttachedToWindow || home || error != null) return
        val w = 360
        val scale = w.toFloat() / web.width
        val h = (web.height * scale).toInt().coerceIn(1, 490)
        runCatching {
            val target = createBitmap(w,h, Bitmap.Config.RGB_565)
            val canvas = Canvas(target)
            canvas.drawColor(Color.WHITE)
            canvas.scale(scale,scale)
            canvas.translate(-web.scrollX.toFloat(),-web.scrollY.toFloat())
            web.draw(canvas)
            thumbnail = target
        }
    }
}
enum class PageError { SILENCE, CONNECTION, TLS, RENDER, FILTER, PRIVATE, RULES }

data class Download(val url: String, val agent: String, val disposition: String?, val mime: String?, val length: Long)

interface EngineEvents {
    fun changed(tab: Tab)
    fun visited(tab: Tab, previousRoute: String? = null)
    fun blocked(tab: Tab, kind: Hit, host: String? = null, stats: PageStats? = tab.navigation.page.stats)
    fun acceptsWindow(tab: Tab): Boolean
    fun newLink(tab: Tab, url: String)
    fun longLink(tab: Tab, url: String, isImage: Boolean)
    fun download(tab: Tab, file: Download)
    fun showVideo(tab: Tab, view: View, callback: WebChromeClient.CustomViewCallback)
    fun hideVideo()
    fun chooseFile(tab: Tab, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean
    fun hint(text: String)
}

/** A tab owns at most one WebView. No WebViewTransport ever replaces its muted WebContents. */
class BrowserEngine(private val context: Context, private val profiles: Profiles, private val events: EngineEvents) {
    private val main = Handler(Looper.getMainLooper())
    private val serial = AtomicLong()
    private val styles = DynamicStyles(profiles)
    private fun desktopAgent(mobile: String): String {
        val major = Regex("Chrome/([0-9]+)").find(mobile)?.groupValues?.get(1)
        val version = major?.let { "Chrome/$it.0.0.0 " }.orEmpty()
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) ${version}Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(tab: Tab): WebView? {
        profiles.prepare()
        val profile = if (tab.privateMode) profiles.session() ?: run {
            fail(tab,PageError.PRIVATE); return null
        } else null
        val web = Silence.create(context,profile) ?: run {
            fail(tab,PageError.SILENCE); return null
        }
        tab.view = web
        web.apply {
            setBackgroundColor(Color.WHITE)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            contentDescription = "Página web"
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                safeBrowsingEnabled = true
                setGeolocationEnabled(false)
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(true)
                mediaPlaybackRequiresUserGesture = true
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
                if (tab.privateMode) cacheMode = WebSettings.LOAD_NO_CACHE
                tab.mobileAgent = userAgentString
                if (tab.desktop) userAgentString = desktopAgent(tab.mobileAgent)
            }
            val cookies = if (profile == null) CookieManager.getInstance()
                else if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) WebViewCompat.getProfile(this).cookieManager
                else { fail(tab,PageError.PRIVATE); return null }
            cookies.setAcceptThirdPartyCookies(this,false)
            webViewClient = Client(tab)
            webChromeClient = Chrome(tab)
            tab.signals = NavigationSignals.attach(tab,this,{ stop(tab) },{ commit(tab,it,true) })
            setDownloadListener { url, agent, disposition, mime, length ->
                if (this!==tab.view || !guard(tab)) return@setDownloadListener
                val safe = Urls.http(url)
                if (safe == null) events.hint("Solo se admiten descargas por HTTP o HTTPS")
                else {
                    // Ending an attempt is independent of accepting the file.
                    // Subframe downloads cannot dismiss another main-frame URL.
                    val attempt = tab.navigation.attempt
                    val file = Download(safe,agent ?: tab.mobileAgent,disposition,mime,length)
                    events.download(tab,file)
                    if (attempt!=null && attempt.matches(safe) && tab.navigation.attempt===attempt &&
                        (tab.committed==null || this.url==tab.committed?.url)) stop(tab)
                }
            }
            setOnLongClickListener {
                val hit = hitTestResult
                val link = Urls.http(hit.extra)
                when {
                    hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        focusedLink(tab, this) { target -> events.longLink(tab,target,false) }
                        true
                    }
                    link != null && (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                            hit.type == WebView.HitTestResult.IMAGE_TYPE) -> {
                        events.longLink(tab,link, hit.type == WebView.HitTestResult.IMAGE_TYPE)
                        true
                    }
                    else -> false
                }
            }
        }
        return if (guard(tab)) web else null
    }

    fun guard(tab: Tab): Boolean {
        val view = tab.view ?: return false
        return when (Silence.audit(view)) {
            Silence.Check.MUTED -> true
            Silence.Check.RESTORED -> { tab.restoredMute++; true }
            Silence.Check.FAILED -> { fail(tab,PageError.SILENCE); false }
        }
    }

    private fun cancelDocumentCheck(tab: Tab) {
        tab.documentTimeout?.let { main.removeCallbacks(it) }
        tab.documentTimeout = null
    }

    // Confirm the extra guard on the committed top-level document without
    // providing an interface to Java. A late reply from an earlier navigation
    // cannot validate or destroy the current document, even at the same URL.
    internal fun checkDocument(tab: Tab, repeat: Boolean = false) {
        val web = tab.view ?: return
        val epoch = tab.document
        if (tab.pending || tab.paused || tab.home || tab.error!=null || (tab.guardConfirmed && !repeat) || tab.documentTimeout!=null) return
        if (Urls.http(web.url)==null) return
        tab.checkedDocument = -1L
        // A suspended renderer may postpone JavaScript. Give a visible page
        // a finite deadline and start a fresh check on return from suspension.
        val deadline = object : Runnable {
            override fun run() {
                if (tab.documentTimeout!==this) return
                cancelDocumentCheck(tab)
                if (tab.view===web && tab.document==epoch && !tab.pending && !tab.paused && tab.error==null)
                    fail(tab,PageError.SILENCE)
            }
        }
        tab.documentTimeout = deadline
        main.postDelayed(deadline,12_000L)
        fun current() = tab.view===web && tab.document==epoch && !tab.pending &&
            tab.error==null && tab.documentTimeout===deadline
        fun probe(retry: Boolean) {
            if (!current()) return
            Silence.checkDocument(web) reply@{ installed ->
                if (!current() || !guard(tab)) return@reply
                if (installed) {
                    tab.checkedDocument = epoch
                    cancelDocumentCheck(tab)
                } else if (!retry) {
                    // A commit can race the old document during a history change.
                    main.postDelayed({ probe(true) },250)
                } else fail(tab,PageError.SILENCE)
            }
        }
        probe(false)
    }

    private fun prepareDocument(tab: Tab, target: String, issued: Boolean = true) {
        cancelDocumentCheck(tab)
        tab.document = serial.incrementAndGet()
        tab.navigation = tab.navigation.begin(tab.document,target,issued)
        tab.progress = 4
    }

    fun navigate(tab: Tab, url: String, restore: Boolean = false) {
        val safe = Urls.http(url) ?: run { events.hint("La dirección no es válida"); return }
        tab.url = safe
        tab.home = false
        tab.error = null
        prepareDocument(tab,safe,false)
        if (!restore) tab.snapshot = null
        events.changed(tab)
        loadPending(tab)
    }

    // A tab may be paused while the local rule engine opens. Issue the
    // request once when the tab is foregrounded again, including existing views.
    private fun loadPending(tab: Tab) {
        val requestId = tab.navigation.attempt?.id ?: return
        Filters.open(context) {
            val attempt = tab.navigation.attempt ?: return@open
            if (attempt.id!=requestId || attempt.issued || tab.home || tab.paused) return@open
            if (!Filters.loaded) { fail(tab, PageError.RULES); return@open }
            val view = tab.view ?: create(tab) ?: return@open
            if (!guard(tab)) return@open
            events.changed(tab)
            if (tab.view!==view || tab.paused || tab.navigation.attempt!==attempt || !guard(tab)) return@open
            val state = tab.snapshot
            tab.snapshot = null
            tab.navigation = tab.navigation.copy(attempt=attempt.copy(issued=true))
            val restored = state != null && runCatching { view.restoreState(state) }.getOrNull() != null
            // restoreState can swap WebContents, even when it returns null.
            if (state!=null && (tab.view!==view || !guard(tab))) return@open
            if (!restored) view.loadUrl(attempt.target.url)
            if (tab.view===view) guard(tab)
        }
    }

    fun resume(tab: Tab) {
        val paused = tab.paused
        tab.paused = false
        if (tab.home || tab.error!=null) return
        if (tab.view!=null) {
            if (!guard(tab)) return
            tab.view?.onResume()
            if (!guard(tab)) return
        }
        when {
            tab.navigation.attempt?.issued==false -> loadPending(tab)
            tab.view==null -> navigate(tab,tab.url,true)
            !tab.pending -> {
                checkDocument(tab,repeat=paused)
                styles.show(tab)
            }
        }
    }

    fun pause(tab: Tab) {
        if (tab.paused) return
        cancelDocumentCheck(tab)
        tab.paused = true
        if (tab.view != null && guard(tab)) {
            styles.pause(tab)
            tab.view?.onPause()
            guard(tab)
        } else styles.stop(tab)
    }

    fun stop(tab: Tab) {
        cancelDocumentCheck(tab)
        val previous = tab.committed
        val inFlight = tab.pending
        tab.navigation = tab.navigation.copy(attempt=null)
        tab.document = serial.incrementAndGet()
        tab.progress = 100
        tab.view?.stopLoading()
        if (inFlight && previous==null) {
            destroy(tab)
            tab.home = true
            tab.title = ""
            tab.url = ""
            tab.visited = ""
        } else if (inFlight && previous!=null) {
            tab.url = previous.url
            tab.title = previous.title
            tab.visited = previous.url
            if (tab.view?.url!=previous.url || tab.source!=previous.url) {
                destroy(tab)
                if (!tab.home && !tab.paused) navigate(tab,previous.url,true)
                else events.changed(tab)
                return
            }
        }
        if (!tab.home && tab.view!=null && guard(tab)) {
            checkDocument(tab,repeat=true)
            styles.show(tab)
        }
        events.changed(tab)
    }

    private fun commit(tab: Tab, url: String, sameDocument: Boolean = false) {
        val attempt = tab.navigation.attempt
        if (attempt!=null && !attempt.matches(url)) return
        if (!sameDocument && attempt!=null) {
            styles.stop(tab)
            tab.thumbnail = null
            tab.favicon = null
            tab.visited = ""
            tab.title = ""
        }
        val previous = tab.source
        if (!sameDocument || previous!=url) tab.readingSpot = null
        tab.navigation = tab.navigation.commit(url,sameDocument)
        tab.url = url
        tab.committed = tab.record()
        checkDocument(tab)
        styles.show(tab)
        if (sameDocument && previous!=url && tab.visited.isNotEmpty()) {
            tab.visited = url
            events.visited(tab,previous)
        }
    }

    fun reload(tab: Tab) {
        if (tab.url.isBlank() || tab.pending) return
        if (tab.error!=null || tab.view==null) navigate(tab,tab.url)
        else if (guard(tab)) {
            prepareDocument(tab,tab.url)
            events.changed(tab)
            tab.view?.reload()
        }
    }
    fun setDesktop(tab: Tab) {
        if (!guard(tab)) return
        tab.desktop = !tab.desktop
        tab.view?.settings?.userAgentString = if (tab.desktop) desktopAgent(tab.mobileAgent) else tab.mobileAgent
        reload(tab)
    }
    fun destroy(tab: Tab, freeze: Boolean = false, crashed: Boolean = false) {
        cancelDocumentCheck(tab)
        styles.stop(tab)
        tab.document = serial.incrementAndGet()
        val web = tab.view
        val pending = tab.pending
        if (freeze && pending) {
            tab.url = tab.committed?.url.orEmpty()
            tab.title = tab.committed?.title.orEmpty()
            if (tab.url.isEmpty()) tab.home = true
        }
        tab.navigation = NavigationState()
        tab.readingSpot = null
        tab.view = null
        if (!crashed) tab.signals?.close()
        tab.signals = null
        if (!freeze) { tab.thumbnail = null; tab.snapshot = null; tab.favicon = null }
        if (web == null) return
        (web.parent as? ViewGroup)?.removeView(web)
        if (!crashed) {
            // Harden the outgoing view before saving or disposing of it. Never
            // attempt to use a view whose rendering process has already died.
            val safe = Silence.audit(web)!=Silence.Check.FAILED
            if (safe && freeze && !pending && tab.error == null) {
                val state = Bundle()
                val saved = runCatching {
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.SAVE_STATE)) {
                        WebViewCompat.saveState(web,state,256 * 1024,true)
                        !state.isEmpty
                    } else if (web.saveState(state) != null) {
                        val parcel = Parcel.obtain()
                        try {
                            state.writeToParcel(parcel,0)
                            parcel.dataSize() <= 256*1024
                        } finally { parcel.recycle() }
                    } else false
                }.getOrDefault(false)
                if (saved) tab.snapshot = state
            }
            web.stopLoading()
            web.onPause()
            web.webChromeClient = null
            web.setDownloadListener(null)
        }
        web.destroy()
    }

    private fun fail(tab: Tab, reason: PageError) {
        tab.progress = 100
        tab.error = reason
        destroy(tab,crashed = reason == PageError.RENDER)
        events.changed(tab)
    }

    private fun focusedLink(tab: Tab, view: WebView, done: (String) -> Unit) {
        val origin = tab.document
        val callback = Handler(Looper.getMainLooper()) { msg ->
            if (view == tab.view && origin == tab.document) {
                val url = Urls.http(msg.data.getString("url"))
                if (url != null) done(url) else events.blocked(tab,Hit.POPUP)
            }
            true
        }
        view.requestFocusNodeHref(Message.obtain(callback))
    }

    private inner class Client(private val tab: Tab) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (tab.view !== view) return true
            if (!request.isForMainFrame) {
                return request.url.scheme !in setOf("http","https","about","blob","data")
            }
            if (!guard(tab)) return true
            val url = Urls.http(request.url.toString())
            if (url == null) {
                if (request.hasGesture()) events.hint("Los enlaces externos están bloqueados para mantener el silencio")
                return true
            }
            val mask = profiles.policy(Urls.host(url),tab.privateMode)
            val hit = Filters.match(url,tab.source.ifEmpty { url },"document",request.method,mask)
            if (hit!=null) {
                events.blocked(tab,hit,Urls.host(url))
                events.hint(if (hit==Hit.AD) "Redirección publicitaria bloqueada" else "Redirección de rastreo bloqueada")
                if (request.isRedirect && tab.pending) stop(tab)
                return true
            }
            if (request.isRedirect && tab.pending) tab.navigation = tab.navigation.redirect(url)
            else if (tab.source.substringBefore('#')!=url.substringBefore('#') || tab.source==url)
                prepareDocument(tab,url)
            if (tab.pending) events.changed(tab)
            return false
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (!url.startsWith("https://") && !url.startsWith("http://")) return null
            val state = tab.navigation
            val top = request.isForMainFrame
            val headers = request.requestHeaders
            val owner = if (top) state.attempt?.target ?: state.page else {
                val ref = if (state.attempt!=null) headers.entries.firstOrNull { it.key.equals("Referer",true) }?.value else null
                state.owner(ref)
            }
            val source = if (top) state.page.url.ifEmpty { url } else owner?.url ?: state.page.url
            val mask = when {
                top -> profiles.policy(Urls.host(url),tab.privateMode)
                owner!=null -> profiles.policy(owner.host,tab.privateMode)
                else -> profiles.policy(state.page.host,tab.privateMode) or
                    profiles.policy(state.attempt?.target?.host.orEmpty(),tab.privateMode)
            }
            val type = if (top) "document" else Urls.resourceType(url,headers)
            val hit = Filters.match(url,source,type,request.method,mask)
                ?: if (owner==null && state.attempt!=null) {
                    Filters.match(url,state.attempt.target.url,type,request.method,mask) ?: return null
                } else return null
            main.post {
                if (tab.view!==view) return@post
                val active = tab.navigation
                events.blocked(tab,hit,Urls.host(url),owner?.stats?.takeIf { active.includes(it) })
                if (top && active.attempt?.id==state.attempt?.id &&
                    (active.attempt?.matches(url) ?: (state.page.stats===active.page.stats))) {
                    tab.url = url
                    fail(tab,PageError.FILTER)
                }
            }
            return Filters.blockedResponse()
        }

        override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) {
            if (view!==tab.view || !guard(tab)) return
            val safe = Urls.http(url) ?: return
            val attempt = tab.navigation.attempt
            if (attempt==null) {
                if (view.url!=url && tab.source.isNotEmpty()) return
                prepareDocument(tab,safe)
            } else if (!attempt.matches(safe)) {
                // Canonicalized URL or a server redirect from a classic provider.
                if (view.url!=url || tab.source==safe) return
                tab.navigation = tab.navigation.redirect(safe)
            }
            val active = tab.navigation.attempt ?: return
            tab.navigation = tab.navigation.copy(attempt=active.copy(started=true))
            tab.url = safe
            tab.progress = 8
            tab.error = null
            events.changed(tab)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (view!==tab.view || tab.error!=null) return
            val safe = Urls.http(url) ?: return
            val visible = view.url
            tab.navigation = tab.navigation.history(safe,visible)
            if (visible!=url) return
            val attempt = tab.navigation.attempt
            if (attempt==null && tab.source.isNotEmpty() && tab.navigation.page.refersTo(safe)) {
                commit(tab,safe,true)
            } else if (attempt!=null && !attempt.started && attempt.matches(safe) &&
                safe!=tab.source && safe.substringBefore('#')==tab.source.substringBefore('#')) {
                commit(tab,safe,true)
            }
            events.changed(tab)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (view!==tab.view || !guard(tab) || view.url!=url || tab.error!=null) return
            val safe = Urls.http(url) ?: return
            val attempt = tab.navigation.attempt
            if (attempt!=null && (!attempt.started || !attempt.matches(safe))) return
            if (attempt==null && safe!=tab.source) return
            commit(tab,safe)
            events.changed(tab)
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (view!==tab.view || !guard(tab) || tab.error!=null || view.url!=url) return
            val safe = Urls.http(url) ?: return
            val attempt = tab.navigation.attempt
            if (attempt!=null && (!attempt.started || !attempt.matches(safe))) return
            if (attempt==null && safe!=tab.source) return
            commit(tab,safe)
            tab.progress = 100
            tab.title = view.title.orEmpty().take(250).ifBlank { Urls.label(safe) }
            tab.committed = tab.record()
            events.changed(tab)
            if (tab.visited!=safe) {
                tab.visited = safe
                events.visited(tab)
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            val attempt = tab.navigation.attempt
            if (view===tab.view && (attempt?.matches(error.url) ?: (error.url==tab.source))) {
                val document = tab.document
                main.post { if (tab.view===view && document==tab.document) fail(tab,PageError.TLS) }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (view!==tab.view || !request.isForMainFrame || error.errorCode==ERROR_UNSUPPORTED_SCHEME) return
            val url = request.url.toString()
            val attempt = tab.navigation.attempt
            if (attempt!=null && !attempt.matches(url)) return
            if (attempt==null && url!=tab.source) return
            cancelDocumentCheck(tab)
            styles.stop(tab)
            tab.url = Urls.http(url) ?: tab.url
            tab.navigation = NavigationState()
            tab.error = if (error.errorCode==ERROR_FAILED_SSL_HANDSHAKE) PageError.TLS else PageError.CONNECTION
            tab.progress = 100
            events.changed(tab)
        }
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (tab.view === view) fail(tab,PageError.RENDER)
            return true
        }
    }

    private inner class Chrome(private val tab: Tab) : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (view === tab.view && tab.error == null) {
                tab.progress = newProgress
                events.changed(tab)
            }
        }
        override fun onReceivedTitle(view: WebView, title: String?) {
            if (view===tab.view && !tab.pending && tab.error==null && !title.isNullOrBlank()) {
                tab.title = title.take(250)
                tab.committed = tab.record()
                events.changed(tab)
            }
        }
        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (view===tab.view && !tab.pending && icon!=null) tab.favicon = icon
        }
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (view !== tab.view || !guard(tab)) return false
            val hit = view.hitTestResult
            val anchor = hit.type==WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hit.type==WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            val direct = hit.type==WebView.HitTestResult.SRC_ANCHOR_TYPE
            val actual = if (direct) Urls.http(hit.extra) else null
            val allowed = tab.popupGate.accept(android.os.SystemClock.elapsedRealtime(),
                events.acceptsWindow(tab) && view.isAttachedToWindow && view.isShown,isUserGesture,isDialog,
                anchor && (!direct || actual!=null))
            if (allowed) {
                val source = tab.url
                focusedLink(tab,view) { url ->
                    if (!events.acceptsWindow(tab) || tab.url != source) return@focusedLink
                    val mismatch = actual != null && actual.trimEnd('/') != url.trimEnd('/')
                    val blocked = Filters.match(url,source,"popup","GET",Protection.ALL) != null
                    if (mismatch || blocked || !guard(tab)) events.blocked(tab,Hit.POPUP)
                    else events.newLink(tab,url)
                }
            } else events.blocked(tab,Hit.POPUP)
            // No transport may swap in a web surface outside the muted factory.
            return false
        }
        override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin,false,false)
        }
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (guard(tab)) events.showVideo(tab,view,callback) else callback.onCustomViewHidden()
        }
        override fun onHideCustomView() = events.hideVideo()
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams) =
            view === tab.view && events.chooseFile(tab,callback,params)
    }

}
