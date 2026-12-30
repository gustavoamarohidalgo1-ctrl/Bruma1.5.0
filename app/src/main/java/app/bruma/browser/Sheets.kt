package app.bruma.browser

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged

internal fun BrowserActivity.sheet(title: String, backTo: (() -> Unit)? = null, content: LinearLayout.() -> Unit) {
    val scrim = frame()
    scrim.setBackgroundColor(color("A100060D"))
    val card = col().apply {
        background = shape(layer,27)
        pad(18,8,18,32)
        isClickable = true
        isSoundEffectsEnabled = false
        isHapticFeedbackEnabled = false
        put(View(context).apply { background=shape(inactive,4) },38.dp,4.dp,gravity=Gravity.CENTER_HORIZONTAL)
        val head = row().apply {
            put(label(title,21,snow,770,0),0,WRAP,1f)
            put(button(Symbol.CLOSE,"Cerrar",sub,22) { dismiss() },48.dp,48.dp)
        }
        put(head,top=6)
        space(4)
        content()
    }
    val wrap = scroller(card).apply { isFillViewport=false }
    val width = if (resources.configuration.screenWidthDp > 580) 560.dp else MATCH
    val bg = View(this).apply {
        isSoundEffectsEnabled=false
        isHapticFeedbackEnabled=false
        setOnClickListener { dismiss() }
        contentDescription="Cerrar menú"
    }
    scrim.layer(bg)
    scrim.layer(wrap,width,WRAP,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
    // This overlay intentionally survives rotation, including text being edited.
    scrim.addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_ ->
        val target = if (right-left > 580.dp) 560.dp else MATCH
        if (wrap.layoutParams.width!=target) wrap.layoutParams = wrap.layoutParams.apply { this.width=target }
    }
    (wrap.layoutParams as FrameLayout.LayoutParams).apply { topMargin = 24.dp; bottomMargin = (-13).dp }
    show(scrim,backTo)
    if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
        wrap.translationY=26.dp.toFloat()
        wrap.animate().translationY(0f).setDuration(150).start()
    }
}
internal fun LinearLayout.paragraph(body: String, color: Int = sub) {
    put(context.label(body,14,color,520,0).apply { pad(3,5,3,9) })
}
internal fun LinearLayout.rule() {
    put(View(context).apply { setBackgroundColor(edge) },MATCH,1,top = 6)
    space(6)
}
internal fun LinearLayout.option(
    symbol: Symbol, name: String, detail: String? = null, tint: Int = snow, status: Boolean? = null,
    arrow: Boolean = false, extra: TextView? = null, onClick: () -> Unit
): View {
    val ctx = context
    val opt = ctx.row().apply {
        minimumHeight = 51.dp
        pad(4,8)
        put(ctx.glyph(symbol,if (tint==snow) sub else tint,21),25.dp,30.dp)
        space(13)
        val words = ctx.col().apply {
            put(ctx.label(name,15,tint,650,0))
            if (detail!=null) put(ctx.label(detail,13,sub,500,0),top=3)
            if (extra!=null) put(extra,top=3)
        }
        put(words,0,WRAP,1f)
        if (status != null) {
            space(9)
            put(ctx.frame().apply {
                background = shape(if(status) accent else inactive,18)
                val fill = if (status) darkText else ink
                layer(View(ctx).apply { background=shape(fill,15) },18.dp,18.dp,
                      Gravity.CENTER_VERTICAL or (if(status) Gravity.END else Gravity.START),4)
            },43.dp,26.dp)
            contentDescription = name + if (status) ", activado" else ", desactivado"
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host,info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    if (Build.VERSION.SDK_INT >= 36) {
                        info.setChecked(if (status) android.view.accessibility.AccessibilityNodeInfo.CHECKED_STATE_TRUE
                            else android.view.accessibility.AccessibilityNodeInfo.CHECKED_STATE_FALSE)
                    } else {
                        @Suppress("DEPRECATION")
                        info.isChecked = status
                    }
                }
            }
        } else if (arrow) {
            space(10)
            put(ctx.glyph(Symbol.FORWARD,sub,16),20.dp,24.dp)
        }
        press(null,onClick)
    }
    put(opt)
    return opt
}
internal fun BrowserActivity.message(title: String, info: String) {
    sheet(title) {
        paragraph(info)
        put(action("Entendido") { dismiss() },top=12)
    }
}
internal fun BrowserActivity.confirm(title: String, info: String, verb: String, danger: Boolean = false, yes: () -> Unit) {
    sheet(title) {
        paragraph(info)
        put(action(verb, if (danger) coral else accent, darkText) { dismiss(); yes() },top=14)
        put(action("Cancelar",panel,snow) { dismiss() },top=8)
    }
}
internal fun BrowserActivity.silenceSheet() {
    val verified = verifySilence()
    val summary = label("",17,accent,740,0)
    val detail = label("",14,sub,540,0)
    val native = label("",14,accent,750,0)
    val document = label("",14,accent,750,0)
    val others = label("",14,sub,540,0)
    val repairs = label("",14,coral,600,0)
    val badge = glyph(Symbol.MUTE,if(verified) accent else coral,27)
    val stop = action(stopLabel(),panel,snow) { stopPending() }
    val retry = action("Reintentar",panel,snow) {
        if (current.error!=null && Silence.supported) { dismiss(); engine.reload(current) }
    }
    val review = action("Comprobar ahora",panel,snow) {
        if (verifySilence()) {
            engine.checkDocument(current,repeat=true)
            verifySilence()
        }
    }
    fun TextView.update(value: String, tone: Int) {
        if (text!=value) text=value
        if (currentTextColor!=tone) setTextColor(tone)
    }
    fun renderReport(ok: Boolean) {
        val status = silenceStatus()
        val live = tabs.filter { it.view!=null }
        val pages = live.filter { !it.paused && !it.home && !it.pending && it.error==null && it.source.isNotEmpty() }
        val count = live.size
        val confirmed = pages.count { it.guardConfirmed }
        val corrections = tabs.sumOf { it.restoredMute }
        val color = if (ok && !status.needsAction) accent else coral
        if (badge.tint!=color) { badge.tint = color; badge.invalidate() }
        summary.update(status.title,color)
        detail.update(when {
            status!=SilenceStatus.CONFIRMED -> status.detail
            count==1 -> "1 vista verificada"
            else -> "$count vistas verificadas"
        },sub)
        native.update(when {
            !ok -> "Revisar"
            count==0 -> "Listo"
            else -> "$count de $count"
        },if (ok) accent else coral)
        document.update(when {
            !ok -> "Revisar"
            pages.isEmpty() -> "Sin página"
            else -> "$confirmed de ${pages.size}"
        },if (ok && pages.isNotEmpty() && confirmed==pages.size) accent else sub)
        val notes = listOf(
            "En pausa" to live.count { (it.paused || it.home) && it.error==null },
            "Suspendidas" to tabs.count { it.view==null && !it.home && it.error==null && !it.pending },
            "Con error" to tabs.count { it.error!=null },
            "En carga" to tabs.count { it.pending && !it.paused && !it.home }
        ).filter { it.second>0 }.joinToString("   ·   ") { "${it.first} (${it.second})" }
        others.visibility = if (notes.isEmpty()) View.GONE else View.VISIBLE
        others.update(notes,sub)
        repairs.visibility = if(corrections>0) View.VISIBLE else View.GONE
        repairs.update("Correcciones detectadas · $corrections",coral)
        stop.visibility = if (current.pending && !current.home) View.VISIBLE else View.GONE
        stop.update(stopLabel(),snow)
        retry.visibility = if (current.error in setOf(PageError.SILENCE,PageError.CONNECTION,PageError.RENDER)
            && !current.home && Silence.supported) View.VISIBLE else View.GONE
        review.visibility = if(ok && count>0) View.VISIBLE else View.GONE
    }
    sheet(if (verified) "Silencio permanente" else "Silencio no disponible") {
        put(row().apply {
            background = shape(panel,17)
            pad(15,15)
            put(badge,34.dp,40.dp)
            space(12)
            put(col().apply {
                put(summary)
                put(detail,top=4)
            },0,WRAP,1f)
        },top=6)
        put(stop,top=9)
        put(retry,top=9)
        fun metric(name: String, value: TextView) {
            val stack = context.largeText
            val group = if (stack) col() else row()
            group.pad(3,6)
            val title = label(name,15,snow,650,0)
            if (stack) { group.put(title); group.put(value,top=4) }
            else { group.put(title,0,WRAP,1f); group.space(8); group.put(value,WRAP,WRAP) }
            put(group)
        }
        space(9)
        metric("Silencio nativo",native)
        metric("Protección de página",document)
        put(others,top=5)
        put(repairs,top=5)
        rule()
        paragraph("Bruma silencia todas las vistas. Comprueba la página visible al abrirla y al volver de una pausa.")
        paragraph("El vídeo puede avanzar. El volumen del teléfono, el teclado y los avisos de Android se mantienen aparte.")
        put(review,top=6)
        put(action("Entendido") { dismiss() },top=9)
    }
    renderReport(verified)
    silenceReport = ::renderReport
    overlayCleanup = { silenceReport = null }
}

internal fun BrowserActivity.menu() {
    val hasPage = !current.home && !current.pending && current.error==null && current.source.isNotEmpty()
    sheet("Menú") {
        val stacked = largeText
        put((if (stacked) col() else row()).apply {
            fun shortcut(symbol: Symbol, name: String, tint: Int, action: () -> Unit) {
                val cell = (if (stacked) row() else col()).apply {
                    background = shape(panel,16)
                    gravity = if (stacked) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
                    pad(if (stacked) 14 else 3,10)
                    minimumHeight = 50.dp
                    put(glyph(symbol,tint,23),28.dp,27.dp)
                    if (stacked) space(12)
                    val text = label(name,if (stacked) 15 else 12,snow,650,0)
                    if (stacked) put(text,0,WRAP,1f)
                    else put(text.apply { gravity = Gravity.CENTER },top=5)
                    press(name,action)
                }
                if (stacked) put(cell) else put(cell,0,WRAP,1f)
            }
            shortcut(Symbol.ADD,"Nueva",accent) { newTab(false,focus=true) }
            space(8)
            shortcut(Symbol.PRIVATE,"Privada",purple) { newTab(true,focus=true) }
            space(8)
            shortcut(Symbol.SHIELD,"Protección",accent) { protection() }
        },MATCH,WRAP,top=6)
        if (current.pending && !current.home) option(Symbol.CLOSE,stopLabel(),tint=accent) { stopPending() }
        space(6)
        if (hasPage) {
            pageTools(this)
            option(Symbol.STAR,"Guardar en favoritos") { saveBookmark() }
            option(Symbol.SHARE,"Compartir enlace") { share(current.url) }
            option(Symbol.MONITOR,"Versión para ordenador",status = current.desktop) {
                dismiss(); engine.setDesktop(current)
            }
            rule()
        }
        option(Symbol.BOOKMARK,"Favoritos") { openLibrary(Library.Section.MARKS) }
        option(Symbol.CLOCK,"Historial") { openLibrary(Library.Section.HISTORY) }
        option(Symbol.DOWNLOAD,"Descargas") {
            dismiss()
            runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
                .onFailure { hint("Consulta la carpeta Descargas de Android") }
        }
        rule()
        silenceOption(this)
        option(Symbol.SETTINGS,"Ajustes",arrow = true) { settingsScreen() }
    }
}

private fun BrowserActivity.pageTools(container: LinearLayout) = with(container) {
    val layout = resources.configuration
    val single = layout.fontScale>1.15f || layout.screenWidthDp<350
    fun pair(icon: Symbol, text: String, run: () -> Unit, icon2: Symbol, text2: String, run2: () -> Unit) {
        if (single) {
            option(icon,text,onClick=run)
            option(icon2,text2,onClick=run2)
            return
        }
        val pair = row()
        fun cell(symbol: Symbol, name: String, click: () -> Unit) {
            pair.put(row().apply {
                minimumHeight=57.dp
                pad(4,6)
                put(glyph(symbol,sub,21),25.dp,30.dp)
                space(11)
                put(label(name,15,snow,650,0),0,WRAP,1f)
                press(name,click)
            },0,WRAP,1f)
        }
        cell(icon,text,run)
        pair.space(8)
        cell(icon2,text2,run2)
        put(pair)
    }
    pair(Symbol.READER,"Modo de lectura",{ requestDocument(DocumentAction.READER) },
        Symbol.SEARCH,"Buscar en la página",{ findInPage() })
    pair(Symbol.CAPTIONS,"Subtítulos del vídeo",{ captions() },
        Symbol.PAUSE,"Pausar vídeos",{ requestDocument(DocumentAction.PAUSE) })
    rule()
}

internal fun BrowserActivity.blockedSites(tab: Tab) {
    val rows = tab.rejectedHosts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    sheet("Dominios bloqueados",{ protection() }) {
        paragraph("Solicitudes de ${Urls.authority(tab.url)}. Se muestran hasta 40 dominios de esta carga. El detalle se descarta al cambiar de página.")
        for ((name,total) in rows) {
            val host = row().apply {
                pad(4,10)
                put(label(name,14,snow,630,2).apply { textDirection = View.TEXT_DIRECTION_LTR },0,WRAP,1f)
                space(12)
                put(label(total.toString(),15,accent,730),WRAP)
            }
            put(host)
        }
        put(action("Volver a protección") { protection() },top=16)
    }
}

internal fun BrowserActivity.settingsScreen() {
    sheet("Ajustes") {
        option(Symbol.SEARCH,"Buscador",store.search.label,arrow=true) { chooseEngine() }
        option(Symbol.GLOBE,"Navegador predeterminado",
            if (isDefaultBrowser()) "Bruma · Cambiar en Android" else "Elegir en Android",
            arrow=true) { chooseDefaultBrowser() }
        option(Symbol.SHIELD,"Protección y filtros",arrow=true) { protection() }
        silenceOption(this)
        option(Symbol.EDIT,"Accesos rápidos",arrow=true) { manageSites() }
        rule()
        option(Symbol.TABS,"Restaurar pestañas","Recuperar las direcciones normales al iniciar",status=store.restore) {
            store.restore = !store.restore
            saveTabs()
            settingsScreen()
        }
        option(Symbol.CLOCK,"Guardar historial",
            if (store.restore) "Las pestañas normales se restauran por separado" else "Visitas y sugerencias locales",status=store.remember) {
            cancelRouteVisits()
            store.remember = !store.remember
            settingsScreen()
        }
        option(Symbol.PRIVATE,"Limpieza privada",PrivateCleanup.summary(),purple,arrow=true) { privateCleanupSheet() }
        option(Symbol.DELETE,"Borrar datos de navegación",tint = coral) { clearData() }
        rule()
        option(Symbol.INFO,"Acerca de Bruma","Versión " + BuildConfig.VERSION_NAME,arrow = true) { about() }
    }
}

internal fun BrowserActivity.chooseEngine() {
    sheet("Buscador", { settingsScreen() }) {
        SearchEngine.entries.forEach { provider ->
            val selected = store.search == provider
            option(if (selected) Symbol.CHECK else Symbol.GLOBE,provider.label,tint=if(selected) accent else snow) {
                store.search = provider
                dismiss()
                render(true)
                hint("Buscador seleccionado · ${provider.label}")
            }
        }
    }
}
private fun BrowserActivity.about() {
    val provider = WebView.getCurrentWebViewPackage()?.versionName ?: "no disponible"
    sheet("Bruma ${BuildConfig.VERSION_NAME}",{ settingsScreen() }) {
        paragraph("Navegador independiente para Android con silencio permanente. Usa Android System WebView $provider y adblock-rust 0.14.0.")
        paragraph("Los favoritos y el historial se guardan en este dispositivo. Las búsquedas se envían al buscador elegido al confirmarlas. La comprobación de listas se conecta a easylist.to y a easylist-downloads.adblockplus.org.")
        paragraph("EasyList, EasyList Spanish y EasyPrivacy, de The EasyList authors, easylist.to. Listas compiladas bajo CC BY-SA 3.0. Motor adblock-rust de Brave bajo MPL 2.0. Bruma es independiente de Brave.")
        option(Symbol.GLOBE,"Licencia de las listas",arrow=true) { visit("https://easylist.to/pages/licence.html") }
        option(Symbol.GLOBE,"Código de adblock-rust",arrow=true) { visit("https://crates.io/crates/adblock/0.14.0") }
        option(Symbol.INFO,"Créditos y licencias",arrow=true) { notices() }
    }
}
private fun BrowserActivity.notices() {
    val list = listOf("Manrope · OFL" to "manrope-license.txt", "Motor · MPL 2.0" to "mpl.txt","Dependencias" to "notices.txt")
    sheet("Créditos y licencias", { about() }) {
        list.forEach { (label,path) ->
            option(Symbol.INFO,label,arrow=true) {
                sheet(label,{ notices() }) {
                    paragraph(assets.open(path).bufferedReader().use { it.readText() })
                }
            }
        }
    }
}

internal fun BrowserActivity.clearData() {
    confirm("Borrar datos","Se cerrarán las pestañas y se borrarán el historial, las cookies, los datos de sitios, las excepciones y la caché. Se conservarán los favoritos, los accesos rápidos, las descargas y los contadores.","Borrar datos",true) {
        eraseAll()
    }
}

internal fun BrowserActivity.privateCleanupSheet() {
    PrivateCleanup.retry()
    sheet("Limpieza privada",{ settingsScreen() }) {
        paragraph(PrivateCleanup.summary(),if (PrivateCleanup.verified) accent else coral)
        paragraph("Las pestañas privadas usan un perfil separado. Al cerrar la última, Bruma deja de usarlo y pide borrar sus cookies y datos web.")
        paragraph("Android puede conservar un perfil cargado hasta el próximo inicio del proceso. Bruma vuelve a buscarlo al arrancar. Esta comprobación revisa el registro de WebView y no certifica el borrado físico del almacenamiento.")
        if (Silence.profiles) put(action("Volver a comprobar") { privateCleanupSheet() },top=10)
        put(action("Volver a ajustes",panel,snow) { settingsScreen() },top=8)
    }
}

internal fun BrowserActivity.linkOptions(url: String, image: Boolean) {
    sheet(if (image) "Imagen" else "Enlace") {
        paragraph(url.take(260))
        option(Symbol.ADD,"Abrir en otra pestaña") { newTab(current.privateMode,url) }
        if (!current.privateMode) option(Symbol.PRIVATE,"Abrir en privado",tint=purple) { newTab(true,url) }
        option(Symbol.COPY,"Copiar dirección") { dismiss(); copyText(url) }
        if (image) option(Symbol.DOWNLOAD,"Guardar imagen") {
            dismiss()
            download(current,Download(url,current.mobileAgent,null,null,-1))
        }
        option(Symbol.SHARE,"Compartir enlace") { share(url) }
    }
}
internal fun BrowserActivity.copyText(value: String, after: (() -> Unit)? = null) {
    val secret = current.privateMode
    fun copy() {
        val data = ClipData.newPlainText("Bruma",value)
        if (secret) data.description.extras = android.os.PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE",true)
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(data)
        if (Build.VERSION.SDK_INT<33) hint("Dirección copiada")
        after?.invoke()
    }
    if (secret) confirm("Copiar dirección","El enlace quedará en el portapapeles de Android fuera de la sesión privada.",
        "Copiar") { copy() }
    else copy()
}

internal fun BrowserActivity.share(url: String) {
    fun send() {
        dismiss()
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url)
        runCatching { startActivity(Intent.createChooser(intent,"Compartir enlace")) }
            .onFailure { hint("No se pudo compartir") }
    }
    if (current.privateMode) confirm("Compartir enlace","La aplicación que elijas recibirá esta dirección fuera de la sesión privada.",
        "Elegir aplicación") { send() }
    else send()
}

internal fun BrowserActivity.findInPage() {
    val web = current.view ?: run { dismiss(); return }
    val container = frame()
    val controls = row().apply { pad(6,8); setBackgroundColor(layer) }
    val find = field("Buscar").apply { imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING; pad(10,7) }
    val number = label("",12,sub,600).apply { gravity = Gravity.CENTER }
    if (!largeText) controls.put(find,0,WRAP,1f)
    if (largeText) controls.put(number,0,WRAP,1f) else controls.put(number,52.dp,40.dp)
    controls.put(button(Symbol.UP,"Anterior") { web.findNext(false) },48.dp,48.dp)
    controls.put(button(Symbol.DOWN,"Siguiente") { web.findNext(true) },48.dp,48.dp)
    controls.put(button(Symbol.CLOSE,"Cerrar búsqueda") { dismiss() },48.dp,48.dp)
    val searchBar = if (largeText) col().apply {
        setBackgroundColor(layer)
        put(find,side=10,top=8)
        put(controls)
    } else controls
    container.layer(searchBar,MATCH,WRAP,Gravity.TOP)
    show(container)
    container.isClickable=false
    web.setFindListener { index,total,done -> if(done) number.text = if(total==0) "0" else "${index+1}/$total" }
    find.doAfterTextChanged {
        if (it.isNullOrEmpty()) { web.clearMatches(); number.text="" } else web.findAllAsync(it.toString())
    }
    find.setOnEditorActionListener { _,_,_ -> web.findNext(true); true }
    overlayCleanup = { if (current.view === web) { web.clearMatches(); web.setFindListener(null) } }
    keyboard(find)
}
