package app.bruma.browser

import android.app.DownloadManager
import android.app.role.RoleManager
import android.provider.Settings
import android.content.*
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Locale

class BrowserActivity : ComponentActivity(), EngineEvents {
    internal lateinit var root: FrameLayout
    internal lateinit var shell: LinearLayout
    internal lateinit var engine: BrowserEngine
    internal lateinit var store: Store
    internal lateinit var profiles: Profiles
    internal lateinit var library: Library
    internal val tabs = mutableListOf<Tab>()
    internal lateinit var current: Tab
    internal var reader: ArticleReader? = null
    internal var pageRequest: PageRequest? = null
    internal var captionMenu: CaptionMenu? = null
    internal var overlay: View? = null
    internal var overlayBack: (() -> Unit)? = null
    internal var overlayCleanup: (() -> Unit)? = null
    internal var input: EditText? = null
    internal var retainedHome: Landscape? = null
    internal var retainedPrivate: Landscape? = null
    internal var address: TextView? = null
    internal var badge: TextView? = null
    internal var loading: ProgressBar? = null
    internal var back: Glyph? = null
    internal var forward: Glyph? = null
    internal var refresh: Glyph? = null
    internal var shield: Glyph? = null
    internal var webHost: FrameLayout? = null
    internal var homeSilence: TextView? = null
    internal var homeCounts: TextView? = null
    private var screenKey = ""
    private var overlayPrivate = false
    private var activeModel: Tab? = null
    private var video: View? = null
    private var videoCallback: WebChromeClient.CustomViewCallback? = null
    private var chooser: ValueCallback<Array<Uri>>? = null
    private var chooserSource: Pair<Tab,Long>? = null
    private var returnFocus: View? = null
    private var backgrounded = false
    private val schedule = Handler(Looper.getMainLooper())
    private val saveTask = Runnable { saveTabs() }
    private val silence by lazy { SilenceMonitor(this) { verifySilence() } }
    private val refreshCounts: () -> Unit = {
        if (!isDestroyed && ::current.isInitialized && current.home) updateChrome()
    }
    internal val wiping get() = BrowsingData.running || store.wiping
    internal val wipeFinished: (BrowsingData.Phase) -> Unit = { wipeScreen(it) }

    internal var silenceReport: ((Boolean) -> Unit)? = null

    internal fun verifySilence(): Boolean {
        if (isDestroyed || isFinishing || !::current.isInitialized) return false
        val live = tabs.filter { it.view!=null }
        var verified = Silence.supported
        live.forEach { if (!engine.guard(it)) verified=false }
        val result = verified && tabs.none { it.error==PageError.SILENCE }
        silenceReport?.invoke(result)
        return result
    }

    private val askBrowserRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (isDefaultBrowser()) hint("Bruma es tu navegador predeterminado")
    }
    internal fun isDefaultBrowser(): Boolean = Build.VERSION.SDK_INT >= 29 && runCatching {
        getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_BROWSER)
    }.getOrDefault(false)

    internal fun chooseDefaultBrowser() {
        if (!Silence.supported && !isDefaultBrowser()) { silenceSheet(); return }
        dismiss()
        if (Build.VERSION.SDK_INT >= 29) {
            val asked = runCatching {
                val roles = getSystemService(RoleManager::class.java)
                if (!roles.isRoleAvailable(RoleManager.ROLE_BROWSER) || isDefaultBrowser()) false
                else { askBrowserRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)); true }
            }.getOrDefault(false)
            if (asked) return
        }
        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
            .onFailure { hint("Busca las aplicaciones predeterminadas en Ajustes de Android") }
    }

    private val pickOne = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        deliverFiles(listOfNotNull(uri))
    }
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        deliverFiles(uris)
    }
    private fun deliverFiles(uris: List<Uri>) {
        val original = chooserSource
        val valid = original != null && original.first === current && original.second == current.document
        val files = uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT }.take(25)
        chooser?.onReceiveValue(if (valid && files.isNotEmpty()) files.toTypedArray() else null)
        chooser = null; chooserSource = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        window.decorView.isSoundEffectsEnabled = false
        window.decorView.isHapticFeedbackEnabled = false
        store = Store(this)
        library = Library(applicationContext)
        profiles = Profiles(store,applicationContext)
        engine = BrowserEngine(this,profiles,this)
        root = frame().apply { setBackgroundColor(ink); isSoundEffectsEnabled = false }
        shell = col()
        root.layer(shell)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (video == null) v.setPadding(bars.left,bars.top,bars.right,maxOf(ime,bars.bottom))
            else v.setPadding(0,0,0,0)
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
        Filters.open(this) { if (!isDestroyed && !isFinishing && ::current.isInitialized && current.home) updateChrome() }
        val link = initialLink(savedInstanceState)
        if (wiping) {
            profiles.prepare()
            eraseAll()
            return
        }
        store.loadSession().take(MAX_TABS).forEach { tabs += Tab(false,it) }
        val selected = tabs.getOrNull(store.active)
        // Older releases have no consumed-task marker. A restored normal
        // destination may already be the link Android is redelivering.
        val existing = link?.let { requested ->
            selected?.takeIf { Urls.sameDestination(it.url,requested) }
                ?: tabs.firstOrNull { Urls.sameDestination(it.url,requested) }
        }
        if (existing!=null) {
            existing.home=false
            switch(existing,false)
        } else if (link != null && tabs.size < MAX_TABS) {
            tabs += Tab(false,Entry(link,""),restored=false)
            switch(tabs.last(), false)
        } else {
            if (tabs.isEmpty()) tabs += Tab(false)
            switch(selected ?: tabs.first(),false)
            if (link != null) offerRoom(link)
        }
        root.post { if (!isDestroyed) profiles.prepare() }
    }

    // Android may reconstruct the task from its original ACTION_VIEW after
    // package replacement or process death, then deliver a *new* onNewIntent.
    // Remember the task identity only. Do not persist an additional copy of
    // the incoming URL, even when restoration is turned off or data was erased.
    private fun initialLink(saved: Bundle?): String? {
        val link=external(intent) ?: return null
        val boot=runCatching { Settings.Global.getInt(contentResolver,Settings.Global.BOOT_COUNT,-1) }.getOrDefault(-1)
        val id = "$boot/$taskId"
        val previous=store.prefs.getString("externalTask",null)
        if (previous!=id) store.prefs.edit { putString("externalTask",id) }
        return link.takeIf { saved==null && previous!=id }
    }

    private fun external(intent: Intent?): String? =
        if (intent?.action == Intent.ACTION_VIEW &&
            (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0) Urls.http(intent.dataString) else null

    private fun offerRoom(link: String) {
        hideVideo()
        val selected = current
        val scope = if (selected.privateMode) "privada" else "normal"
        confirm("48 pestañas abiertas",
            "Para abrir ${Urls.host(link)} en una pestaña normal puedes cerrar la pestaña $scope actual. Si cancelas, todas se conservarán.",
            "Cerrar la actual y abrir",true) {
            if (wiping || current !== selected) return@confirm
            // Replace in place. Closing and then opening would briefly resume
            // an unrelated suspended tab, potentially starting a network load.
            val position = tabs.indexOf(selected)
            if (position<0) return@confirm
            engine.destroy(selected)
            val incoming = Tab(false,Entry(link,""),restored=false)
            tabs[position] = incoming
            if (selected.privateMode && count(true)==0) profiles.endSession()
            switch(incoming,false)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        external(intent)?.let { url ->
            if (wiping) { hint("Espera a que termine el borrado"); return }
            if (tabs.size < MAX_TABS) newTab(false,url)
            else offerRoom(url)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::current.isInitialized && video == null) {
            // Rebuild only the browser chrome. Keep open fields and in-memory drafts.
            render(true)
            reader?.resize()
            overlay?.requestLayout()
            if (overlay!=null) shell.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            verifySilence()
        }
    }

    override fun onStart() {
        super.onStart()
        Statistics.subscribe(refreshCounts)
        Filters.checkDue()
    }
    override fun onStop() {
        Statistics.unsubscribe(refreshCounts)
        Statistics.flush()
        if (::current.isInitialized) verifySilence()
        super.onStop()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::current.isInitialized) {
            verifySilence()
            silence.afterTransition()
        }
    }
    override fun onResume() {
        super.onResume()
        silence.setVisible(true)
        if (::current.isInitialized) {
            val returning = backgrounded
            backgrounded = false
            verifySilence()
            if (returning && !current.home && !wiping) engine.resume(current)
            updateChrome()
        }
    }

    override fun onPause() {
        backgrounded = true
        pageRequest?.cancel()
        if (captionMenu!=null) dismiss()
        silence.setVisible(false)
        Statistics.flush()
        if (::current.isInitialized) {
            tabs.toList().forEach { engine.pause(it) }
            saveTabs()
        }
        super.onPause()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            trimPreviews(0)
            if (retainedHome?.isAttachedToWindow!=true) retainedHome = null
            if (retainedPrivate?.isAttachedToWindow!=true) retainedPrivate = null
        }
    }

    internal fun trimPreviews(keep: Int = 12) {
        tabs.asSequence().filter { it.thumbnail!=null }.sortedByDescending { it.lastUse }.drop(keep)
            .forEach { it.thumbnail = null }
    }

    override fun onDestroy() {
        schedule.removeCallbacksAndMessages(null)
        if (isFinishing && store.prefs.getString("externalTask",null)?.endsWith("/$taskId")==true) {
            store.prefs.edit { remove("externalTask") }
        }
        BrowsingData.detach(wipeFinished)
        Statistics.unsubscribe(refreshCounts)
        silence.close()
        chooser?.onReceiveValue(null); chooser = null
        hideVideo()
        pageRequest?.cancel()
        overlayCleanup?.invoke()
        tabs.forEach { engine.destroy(it) }
        tabs.clear()
        profiles.endSession()
        library.shutdown()
        super.onDestroy()
    }

    private fun soonSave() {
        schedule.removeCallbacks(saveTask)
        schedule.postDelayed(saveTask,420)
    }

    internal fun saveTabs() {
        if (wiping) return
        val normal = tabs.filterNot { it.privateMode }
        val active = normal.indexOf(current).takeIf { it >= 0 } ?: normal.indexOf(normal.maxByOrNull { it.lastUse })
        store.saveSession(normal.map { it.record() },active.coerceAtLeast(0))
    }
    internal fun count(privateMode: Boolean = current.privateMode) = tabs.count { it.privateMode == privateMode }

    internal fun newTab(privateMode: Boolean = current.privateMode, url: String? = null, focus: Boolean = false) {
        if (wiping) return
        if (tabs.size >= MAX_TABS) { hint("Hay $MAX_TABS pestañas. Cierra una para continuar."); return }
        if (privateMode && !Silence.profiles) {
            message("Modo privado no disponible","Actualiza Android System WebView. Se necesita un perfil independiente para abrir una pestaña privada.")
            return
        }
        val fresh = Tab(privateMode)
        tabs += fresh
        switch(fresh)
        if (url != null) visit(url)
        else if (focus) openSearch()
    }

    internal fun switch(tab: Tab, capture: Boolean = true) {
        if (tab !in tabs) return
        hideVideo()
        dismiss()
        if (::current.isInitialized && current !== tab && current in tabs) {
            if (capture) current.capture()
            engine.pause(current)
        }
        current = tab
        trimPreviews()
        secureWindow()
        tab.lastUse = SystemClock.elapsedRealtime()
        // Only four live render surfaces, while additional tabs keep their in-memory navigation stack.
        tabs.filter { it !== tab && it.view != null }.sortedByDescending { it.lastUse }.drop(3)
            .forEach { engine.destroy(it,freeze = true) }
        render(true)
        engine.resume(tab)
        silence.setActive(tabs.any { it.view!=null })
        verifySilence()
        silence.afterTransition()
        soonSave()
    }

    internal fun closeTab(tab: Tab) {
        if (!tabs.contains(tab)) return
        val index = tabs.indexOf(tab)
        if (tab === current) hideVideo()
        engine.destroy(tab)
        tabs.remove(tab)
        silence.setActive(tabs.any { it.view!=null })
        if (tab.privateMode && count(true) == 0) profiles.endSession()
        if (tabs.isEmpty()) tabs += Tab(false)
        if (tab == current) {
            val target = tabs.getOrNull(index)?.takeIf { it.privateMode == tab.privateMode }
                ?: tabs.filter { it.privateMode == tab.privateMode }.maxByOrNull { it.lastUse }
                ?: tabs.maxBy { it.lastUse }
            switch(target, false)
        } else {
            updateChrome()
            soonSave()
        }
    }

    internal fun closeGroup(privateMode: Boolean) {
        val gone = tabs.filter { it.privateMode == privateMode }
        gone.forEach { engine.destroy(it) }
        tabs.removeAll(gone.toSet())
        if (privateMode) profiles.endSession()
        if (tabs.isEmpty()) tabs.add(Tab(false))
        val choice = if (current in tabs) current else tabs.maxBy { it.lastUse }
        switch(choice,false)
    }

    internal fun visit(value: String) {
        if (wiping) return
        val url = Urls.http(value) ?: run { hint("Dirección web no válida"); return }
        dismiss()
        hideVideo()
        current.paused = false
        current.view?.let {
            if (!engine.guard(current)) return
            it.onResume()
            if (!engine.guard(current)) return
        }
        engine.navigate(current,url)
    }

    internal fun goHome() {
        dismiss()
        if (current.home) return
        engine.pause(current)
        current.home = true
        render(true)
        soonSave()
    }

    internal fun navigateBack() {
        if (wiping) { moveTaskToBack(true); return }
        when {
            video != null -> hideVideo()
            reader?.back()==true -> Unit
            overlay != null -> {
                val action = overlayBack
                dismiss()
                action?.invoke()
            }
            current.home && current.url.isNotEmpty() -> {
                current.home = false
                render(true)
                engine.resume(current)
            }
            !current.home && current.pending -> { engine.stop(current); soonSave() }
            !current.home && current.view?.canGoBack() == true -> {
                current.error = null
                if (engine.guard(current)) {
                    render()
                    current.view?.goBack()
                }
            }
            tabs.size > 1 || current.privateMode -> closeTab(current)
            !current.home -> {
                engine.destroy(current)
                tabs.clear()
                tabs += Tab(false)
                switch(tabs.first(),false)
            }
            else -> moveTaskToBack(true)
        }
    }

    internal fun render(force: Boolean = false) {
        val tab = current
        val state = when {
            tab.home -> "home"
            tab.error != null -> "error-${tab.error}"
            else -> "web"
        }
        if (force || screenKey != state || activeModel !== tab) {
            screenKey = state
            activeModel = tab
            shell.removeAllViews()
            webHost?.removeAllViews()
            webHost = null
            homeCounts = null; homeSilence = null
            address = null; badge = null; back = null; forward = null
            refresh = null; shield = null; loading = null
            if (tab.home) shell.put(homeScreen(),MATCH,0,1f)
            else {
                shell.put(addressBar())
                loading = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                    max=100
                    progressTintList = android.content.res.ColorStateList.valueOf(if(tab.privateMode) purple else accent)
                }.also { shell.put(it,MATCH,2.dp) }
                if (tab.error != null) shell.put(errorScreen(requireNotNull(tab.error)), MATCH,0,1f)
                else webHost = frame().also {
                    it.setBackgroundColor(ink)
                    shell.put(it,MATCH,0,1f)
                }
            }
            val short = resources.configuration.screenHeightDp < 720
            shell.put(navigationBar(),MATCH,if (short) 58.dp else 72.dp)
        }
        val host = webHost
        val web = tab.view
        if (host != null && web != null && web.parent !== host && engine.guard(tab)) {
            (web.parent as? ViewGroup)?.removeView(web)
            host.removeAllViews()
            host.layer(web)
            if (backgrounded) engine.pause(tab)
        }
        updateChrome()
    }

    override fun changed(tab: Tab) {
        if (isDestroyed || isFinishing) return
        silence.setActive(tabs.any { it.view != null })
        if (tab.error==PageError.SILENCE) silenceReport?.invoke(false)
        if (tab !== current && current.home && tab.error==PageError.SILENCE) updateChrome()
        if (tab === current) {
            if (pageRequest?.current()==false) pageRequest?.cancel()
            if (captionMenu?.current()==false || reader?.current()==false) dismiss()
            if (tab.error != null && video != null) hideVideo()
            render()
        }
    }

    internal fun cancelRouteVisits() {
        tabs.forEach { schedule.removeCallbacksAndMessages(it) }
    }

    override fun visited(tab: Tab, previousRoute: String?) {
        soonSave()
        fun eligible() = tab in tabs && !wiping && !tab.privateMode && store.remember &&
            !tab.home && !tab.pending && tab.error==null && tab.url.length<=8192
        fun path(address: String) = address.substringBefore('#').substringBefore('?')
        // A site can change the URL for every keystroke or scroll position.
        // Keep the session current, but only index a path that stays visible.
        val route = path(tab.url)
        if (previousRoute!=null && path(previousRoute)==route) return
        schedule.removeCallbacksAndMessages(tab)
        if (!eligible()) return
        if (previousRoute==null) {
            library.put(Library.Section.HISTORY,tab.record())
        } else if (!tab.paused && tab===current) {
            val epoch = tab.document
            val url = tab.url
            schedule.postAtTime({
                if (tab.document==epoch && eligible() && tab===current && !tab.paused &&
                    tab.guardConfirmed && path(tab.url)==route && tab.view?.url==tab.url)
                    library.put(Library.Section.HISTORY,tab.record().copy(url=url))
            },tab,SystemClock.uptimeMillis()+450)
        }
    }

    override fun blocked(tab: Tab, kind: Hit, host: String?, stats: PageStats?) {
        if (tab !in tabs) return
        stats?.add(kind,host)
        if (tab.privateMode) {
            profiles.privateCounts.add(kind)
            Statistics.changed()
        } else Statistics.record(kind)
    }

    override fun acceptsWindow(tab: Tab) =
        tab === current && !tab.home && !tab.paused && tab.error==null && !backgrounded &&
            overlay==null && video==null && !wiping && hasWindowFocus()

    override fun newLink(tab: Tab, url: String) {
        if (acceptsWindow(tab)) newTab(tab.privateMode,url)
    }
    override fun longLink(tab: Tab, url: String, isImage: Boolean) {
        if (tab === current) linkOptions(url,isImage)
    }

    override fun download(tab: Tab, file: Download) {
        if (wiping || tab !== current || backgrounded || overlay != null || tab.home) return
        val name = runCatching { URLUtil.guessFileName(file.url,file.disposition,file.mime) }.getOrNull().orEmpty()
            .replace(Regex("""[^\p{L}\p{N} ._()-]"""),"_").trimStart('.',' ').take(128).ifEmpty { "descarga" }
        val size = if (file.length > 0) " · " + android.text.format.Formatter.formatShortFileSize(this,file.length) else ""
        val warning = buildString {
            if (tab.privateMode) append("\nEl archivo quedará guardado fuera de la sesión privada.")
            if (file.mime?.substringBefore('/') in setOf("audio","video") ||
                name.substringAfterLast('.',"").lowercase(Locale.ROOT) in setOf("mp3","mp4","m4a","ogg","mov","webm","wav","mkv","aac","flac"))
                append("\nSi abres el archivo en otra aplicación, podría sonar.")
        }
        confirm("Descargar archivo","$name$size\n${Urls.host(file.url)}$warning","Descargar") {
            if (current !== tab) return@confirm
            runCatching {
                val request = DownloadManager.Request(file.url.toUri())
                    .setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .addRequestHeader("User-Agent",file.agent)
                // Do not transfer browser cookies or login headers to the system download service.
                if (Build.VERSION.SDK_INT >= 29) request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name)
                else request.setDestinationInExternalFilesDir(this,Environment.DIRECTORY_DOWNLOADS,name)
                getSystemService(DownloadManager::class.java).enqueue(request)
                hint("Descarga enviada a Android")
            }.onFailure { hint("No se pudo iniciar la descarga") }
        }
    }
    override fun chooseFile(tab: Tab,callback: ValueCallback<Array<Uri>>,params: WebChromeClient.FileChooserParams): Boolean {
        if (tab !== current || chooser != null || backgrounded || overlay != null) return false
        val types = params.acceptTypes.flatMap { it.split(',') }.map { it.trim() }.filter { it.contains('/') }.ifEmpty { listOf("*/*") }
        chooser = callback; chooserSource = tab to tab.document
        return runCatching {
            when (params.mode) {
                WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE -> pickFiles.launch(types.toTypedArray())
                WebChromeClient.FileChooserParams.MODE_OPEN -> pickOne.launch(types.toTypedArray())
                else -> { chooser = null; chooserSource = null; return false }
            }
            true
        }.getOrElse {
            chooser = null; chooserSource = null; false
        }
    }

    override fun showVideo(tab: Tab, view: View, callback: WebChromeClient.CustomViewCallback) {
        if (tab !== current || tab.home || video != null || overlay != null || backgrounded || !engine.guard(tab)) {
            callback.onCustomViewHidden()
            return
        }
        video = view
        videoCallback = callback
        view.setBackgroundColor(Color.BLACK)
        view.isSoundEffectsEnabled = false
        view.isHapticFeedbackEnabled = false
        root.layer(view)
        if (!engine.guard(tab)) return
        silence.afterTransition()
        WindowCompat.getInsetsController(window,root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        root.requestApplyInsets()
    }
    override fun hideVideo() {
        val view = video ?: return
        root.removeView(view)
        video = null
        val cb = videoCallback
        videoCallback = null
        cb?.onCustomViewHidden()
        if (::current.isInitialized && !isFinishing && !isDestroyed) {
            verifySilence()
            silence.afterTransition()
        }
        WindowCompat.getInsetsController(window,root).show(WindowInsetsCompat.Type.systemBars())
        root.requestApplyInsets()
    }

    private fun secureWindow() {
        if (overlayPrivate || (::current.isInitialized && current.privateMode)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    internal fun dismiss() {
        pageRequest?.cancel()
        overlayCleanup?.invoke()
        overlayCleanup = null
        overlayBack = null
        if (input != null) getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken,0)
        input = null
        overlay?.let { root.removeView(it) }
        overlay = null
        if (overlayPrivate) { overlayPrivate = false; secureWindow() }
        shell.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        shell.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        returnFocus?.takeIf { it.isAttachedToWindow && it.isShown && !it.isInTouchMode }?.requestFocus()
        returnFocus = null
    }

    internal fun show(view: View, backTo: (() -> Unit)? = null, privateContent: Boolean = false) {
        val origin = returnFocus ?: shell.findFocus()
        dismiss()
        returnFocus = origin
        overlayPrivate = privateContent
        if (privateContent) secureWindow()
        overlay = view
        overlayBack = backTo
        shell.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Accessibility visibility alone does not stop the underlying WebView
        // from reclaiming hardware keyboard or directional focus.
        shell.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        view.isClickable = true
        view.isSoundEffectsEnabled = false
        view.isHapticFeedbackEnabled = false
        view.isFocusableInTouchMode = true
        root.layer(view)
        view.requestFocus()
    }
    internal fun keyboard(field: EditText) {
        input = field
        field.requestFocus()
        field.postDelayed({
            if (field.isAttachedToWindow && field.hasFocus()) {
                getSystemService(InputMethodManager::class.java).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)
            }
        },110)
    }
    override fun hint(text: String) {
        if (!isDestroyed && !isFinishing) Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
    }
    companion object { private const val MAX_TABS = 48 }
}
