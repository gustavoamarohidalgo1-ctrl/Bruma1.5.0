package app.bruma.browser

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.text.NumberFormat
import java.util.Locale

internal fun BrowserActivity.homeScreen(): View {
    val secret = current.privateMode
    val highlight = if (secret) purple else accent
    val status = silenceStatus()
    val available = !status.failed
    val audioColor = if (available) highlight else coral
    val audioHint = if (available) "Silencio permanente. Ver comprobaciones" else "Comprobar disponibilidad del silencio"
    val screen = resources.configuration.screenHeightDp
    val compact = screen < 720
    val narrow = resources.configuration.screenWidthDp < 360
    val stacked = largeText || (!available && narrow)
    val heroHeight = if (stacked) 305 else if (compact) (screen - 416).coerceIn(211,270)
                     else minOf(((screen - 70) * .47f).toInt(), screen - 477).coerceIn(248,430)
    val content = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
    val hero = frame()
    val scene = if (secret) retainedPrivate ?: Landscape(this,true).also { retainedPrivate = it }
                else retainedHome ?: Landscape(this,false).also { retainedHome = it }
    (scene.parent as? ViewGroup)?.removeView(scene)
    hero.layer(scene)
    val top = col()
    val brand = row().apply {
        pad(6,0,20,0)
        val logo = ImageView(context).apply { setImageResource(R.drawable.ic_bruma) }
        val logoSize = if (compact) 55.dp else 65.dp
        put(logo,logoSize,logoSize)
        val title = label("Bruma",if(narrow) 23 else if(compact) 25 else 27,snow,800)
        put(title,0,WRAP,1f)
        (title.layoutParams as LinearLayout.LayoutParams).leftMargin = (-9).dp
    }
    val locked = row().apply {
        background = shape(color("AE122437"),30,color("55498091"))
        pad(if(narrow) 10 else 13,6)
        put(glyph(Symbol.MUTE,audioColor,18),20.dp,24.dp)
        space(7)
        homeSilence = label(status.short,13,audioColor,720,0).also { put(it,WRAP,WRAP) }
    }
    val hit = frame().apply {
        minimumHeight = 48.dp
        layer(locked,WRAP,WRAP)
        press(audioHint) { silenceSheet() }
    }
    if (stacked) {
        top.put(brand)
        top.put(hit,WRAP,WRAP,gravity=Gravity.START,side=16)
    } else {
        brand.put(hit,WRAP,WRAP)
        top.put(brand,MATCH,if(compact) 60.dp else 74.dp)
    }
    hero.layer(top,MATCH,WRAP,Gravity.TOP)
    val maxBody = 670.dp
    val bodyWidth = if (resources.displayMetrics.widthPixels > maxBody) maxBody else MATCH
    val search = row().apply {
        background = shape(if (secret) color("F2EFFE") else color("F5FBFF"),31)
        elevation = 4.dp.toFloat()
        pad(17,0,18,0)
        if (store.search == SearchEngine.GOOGLE) put(Badge(context,"google.com","G",22),26.dp,28.dp)
        else put(glyph(Symbol.GLOBE,darkText,23),26.dp,28.dp)
        space(12)
        put(label(if (largeText) "Buscar" else "Buscar o escribir URL",if(narrow) 14 else 16,color("415361"),610),0,WRAP,1f)
        put(glyph(Symbol.SEARCH,color("233F4F"),23),26.dp,30.dp)
        press("Buscar o escribir URL") { openSearch() }
    }
    val searchLayer = frame()
    searchLayer.layer(search,MATCH,if (largeText) 64.dp else if(compact) 51.dp else 58.dp,Gravity.CENTER,if(narrow)16 else 20)
    hero.layer(searchLayer,bodyWidth,if(compact && !largeText) 62.dp else 78.dp,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
    content.put(hero,MATCH,heroHeight.dp)
    val margin = if (narrow) 16 else 20
    val body = col().apply { pad(margin,0,margin,if (compact) 10 else 18) }
    val shortcuts = row()
    shortcuts.put(label(if (secret) "Pestaña privada" else "Accesos rápidos",17,snow,740,0),0,WRAP,1f)
    if (!secret) shortcuts.put(button(Symbol.EDIT,"Editar accesos rápidos",sub,19) { manageSites() },48.dp,48.dp)
    else shortcuts.put(glyph(Symbol.PRIVATE,purple,24),44.dp,44.dp)
    body.put(shortcuts,MATCH,WRAP,top = if (screen > 820) 14 else 4)
    if (secret) {
        body.put(label("Esta sesión usa cookies separadas. Al cerrar todas las pestañas privadas, Bruma descarta la sesión y no conserva las direcciones en tu historial.",15,sub,510,0))
        body.space(20)
        body.put(action("Abrir una pestaña normal",panel,snow) { newTab(false) })
    } else {
        val list = store.sites
        if (list.isEmpty()) body.put(action("Añadir acceso rápido",layer,accent) { editSite() })
        val columns = if (largeText) 2 else if (narrow) 3 else 4
        list.chunked(columns).forEachIndexed { line, group ->
            val groupRow = row()
            group.forEach { item ->
                val card = col().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    val badge = Badge(context,Urls.host(item.url),item.title,if (screen >= 720) 30 else 27)
                    badge.background = shape(badge.surface,19)
                    val iconSize = if (compact) 48 else 57
                    put(badge,iconSize.dp,iconSize.dp)
                    space(if(compact) 6 else 9)
                    put(label(item.title,if(narrow) 12 else 13,snow,600,2).apply { gravity=Gravity.CENTER },MATCH)
                    pad(1,6)
                    press(item.title) { visit(item.url) }
                    hold { editSite(item) }
                }
                groupRow.put(card,0,WRAP,1f)
            }
            repeat(columns-group.size) { groupRow.space() }
            body.put(groupRow,top = if(line == 0) 2 else 10)
        }
    }
    val stats = row().apply {
        background = shape(layer,22,edge)
        pad(16,15)
        val shield = frame().apply {
            background = shape(if(secret) color("302C49") else color("173944"),16)
            layer(glyph(Symbol.SHIELD,highlight,23),28.dp,28.dp)
        }
        put(shield,43.dp,43.dp)
        space(12)
        put(col().apply {
            put(label(if (secret) "Protección privada" else "Protección",16,snow,740,0))
            homeCounts = label("",13,sub,540,0).also { put(it,top=4) }
        },0,WRAP,1f)
        space(6)
        put(glyph(Symbol.FORWARD,sub,17),20.dp,24.dp)
        press(null) { protection() }
    }
    body.put(stats,top = if (screen > 820) 26 else if(compact) 10 else 14)
    content.put(body,bodyWidth)
    return scroller(content).apply { defaultFocusHighlightEnabled = false }
}

internal fun BrowserActivity.addressBar(): View {
    val bar = row().apply { pad(10,6,10,4); setBackgroundColor(ink) }
    val height = if (largeText) 78.dp else 48.dp
    val inside = row().apply {
        background = shape(layer,22,edge)
        pad(1,0,3,0)
        shield = button(Symbol.SHIELD,"Protección del sitio",accent,21) { protection() }
            .also { put(it,48.dp,48.dp) }
        address = label("",if (largeText) 13 else 15,snow,640).apply {
            if (largeText) gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.START
            textDirection = View.TEXT_DIRECTION_LTR
            press("Editar dirección") { openSearch() }
            hold { if (!current.pending) copyText(current.url) else hint("Espera a que termine la carga") }
        }.also { put(it,0,height,1f) }
        refresh = button(Symbol.RELOAD,"Recargar",snow,20) {
            if (current.stopping) { engine.stop(current); saveTabs() }
            else engine.reload(current)
        }.also { put(it,48.dp,48.dp) }
    }
    bar.put(inside,MATCH,height)
    return bar
}

internal fun BrowserActivity.navigationBar(): View {
    val holder = frame().apply { setBackgroundColor(ink) }
    holder.layer(View(this).apply { setBackgroundColor(edge) },MATCH,1,Gravity.TOP)
    val controls = row().apply { pad(7,0) }
    fun icon(view: View) = controls.put(view,0,52.dp,1f)
    if (current.home) {
        icon(button(Symbol.BOOKMARK,"Favoritos",snow,24) { openLibrary(Library.Section.MARKS) })
        icon(button(Symbol.CLOCK,"Historial",snow,24) { openLibrary(Library.Section.HISTORY) })
    } else {
        back = button(Symbol.BACK,"Atrás",snow,26) { navigateBack() }.also { icon(it) }
        forward = button(Symbol.FORWARD,"Adelante",snow,26) {
            if (current.view?.canGoForward() == true && engine.guard(current)) {
                current.error = null
                render()
                current.view?.goForward()
            }
        }.also { icon(it) }
    }
    val center = frame()
    val middle = if (current.home) button(Symbol.ADD,"Nueva pestaña",darkText,25) {
        newTab(focus=true)
    } else button(Symbol.HOME,"Inicio",snow,23) { goHome() }
    if (current.home) {
        middle.background = shape(if (current.privateMode) purple else accent,26)
        middle.hold { newTab(true,focus = true) }
    } else middle.hold { newTab(focus = true) }
    center.layer(middle,48.dp,48.dp)
    icon(center)
    val number = frame().apply {
        val size = if (largeText) 34 else 27
        layer(glyph(Symbol.TABS,if (current.privateMode) purple else snow,size),38.dp,38.dp)
        badge = label("",12,if(current.privateMode) purple else snow,800).apply {
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setAutoSizeTextTypeUniformWithConfiguration(10.dp,if (largeText) 16.dp else 13.dp,1,
                android.util.TypedValue.COMPLEX_UNIT_PX)
        }.also { layer(it,if (largeText) 23.dp else 19.dp,if (largeText) 23.dp else 19.dp) }
        press("Pestañas") { openTabs() }
        hold { newTab(focus = true) }
    }
    icon(number)
    icon(button(Symbol.MENU,"Menú",snow,23) { menu() })
    holder.layer(controls,if (resources.configuration.screenWidthDp > 680) 670.dp else MATCH,64.dp)
    return holder
}

internal fun BrowserActivity.updateChrome() {
    val tab = current
    val target = Urls.host(tab.url)
    val mask = profiles.policy(target,tab.privateMode)
    val applying = mask != 0
    val secure = tab.url.startsWith("https://")
    address?.apply {
        val shown = (if (secure || largeText) "" else "HTTP · ") + Urls.authority(tab.url).ifEmpty { "Buscar" }
        val mode = when {
            tab.privateMode && !secure && largeText -> "Privada · HTTP"
            tab.privateMode -> "Privada"
            !secure && largeText -> "HTTP"
            else -> ""
        }
        if (tag!=mode) {
            tag = mode
            val chip = if (mode.isEmpty()) null else AddressTag(context,mode,tab.privateMode)
            if (largeText) setCompoundDrawablesRelativeWithIntrinsicBounds(null,chip,null,null)
            else setCompoundDrawablesRelativeWithIntrinsicBounds(chip,null,null,null)
            compoundDrawablePadding = if (largeText) 2.dp else 6.dp
        }
        if (text.toString()!=shown) text=shown
        contentDescription = "Editar dirección, " + (if (tab.privateMode) "privada, " else "") + tab.url
        setTextColor(if (secure) snow else coral)
    }
    shield?.apply {
        tint = when {
            !applying || !Filters.loaded -> inactive
            mask != Protection.ALL -> coral
            tab.privateMode -> purple
            else -> accent
        }
        symbol = if (!applying) Symbol.SETTINGS else Symbol.SHIELD
        contentDescription = when (mask) {
            Protection.ALL -> "Protección del sitio"
            Protection.ADS -> "Protección del sitio. Solo anuncios"
            Protection.TRACKERS -> "Protección del sitio. Solo rastreadores"
            else -> "Protección del sitio. Filtros en pausa"
        }
        invalidate()
    }
    refresh?.apply {
        symbol = if (tab.stopping) Symbol.CLOSE else Symbol.RELOAD
        contentDescription = if (tab.stopping) "Detener carga" else "Recargar"
        invalidate()
    }
    badge?.text = "%d".format(Locale.ROOT,count())
    (badge?.parent as? View)?.contentDescription =
        if (tab.privateMode) "Pestañas privadas, ${count()}" else "Pestañas, ${count()}"
    loading?.apply {
        progress = tab.progress
        visibility = if (tab.progress < 100) View.VISIBLE else View.INVISIBLE
    }
    forward?.apply {
        isEnabled = !tab.pending && tab.view?.canGoForward()==true
        alpha = if (isEnabled) 1f else .34f
    }
    homeSilence?.let {
        val status = silenceStatus()
        if (it.text!=status.short) it.text=status.short
        it.setTextColor(if (status.needsAction) coral else if (tab.privateMode) purple else accent)
        ((it.parent as? View)?.parent as? View)?.contentDescription = "${status.title}. Ver comprobaciones"
    }
    homeCounts?.let {
        val counts = if (tab.privateMode) profiles.privateCounts else Statistics.normal
        val format = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-PE"))
        val summary = when (counts.requests) {
            0L -> "Filtros y actividad de navegación"
            1L -> "1 solicitud bloqueada"
            else -> "${format.format(counts.requests)} solicitudes bloqueadas"
        }
        if (it.text!=summary) it.text=summary
    }
}

internal fun BrowserActivity.errorScreen(reason: PageError): View {
    val (title,detail) = when(reason) {
        PageError.SILENCE -> "Silencio no disponible" to if (Silence.supported)
            "Bruma cerró esta vista porque no pudo verificar el silencio. Vuelve a intentarlo. Si se repite, actualiza Android System WebView."
        else "Bruma detuvo la carga. Actualiza Android System WebView desde Google Play para que el navegador pueda confirmar el silencio antes de abrir una página."
        PageError.PRIVATE -> "Perfil privado no disponible" to "No se pudo aislar la sesión. Actualiza Android System WebView y vuelve a intentarlo."
        PageError.CONNECTION -> "No se pudo abrir el sitio" to "Revisa la dirección o la conexión a Internet y vuelve a intentarlo."
        PageError.TLS -> "Conexión no segura" to "El sitio no presentó un certificado válido. Bruma canceló la conexión para proteger tus datos."
        PageError.RENDER -> "Esta página se detuvo" to "Android cerró el proceso de la página. Puedes volver a cargarla en una pestaña silenciada."
        PageError.FILTER -> "Sitio bloqueado" to "La dirección coincide con las reglas de protección. Puedes revisar los filtros para este sitio."
        PageError.RULES -> "Filtros no disponibles" to "No se pudo cargar el motor de protección. Revisa las listas y vuelve a intentarlo."
    }
    return scroller(col().apply {
        gravity = Gravity.CENTER
        pad(30,20)
        put(glyph(if(reason == PageError.SILENCE) Symbol.MUTE else Symbol.BROKEN,accent,42),56.dp,60.dp)
        put(label(title,23,snow,760,0).apply { gravity = Gravity.CENTER },top=12)
        put(label(detail,15,sub,520,0).apply { gravity = Gravity.CENTER },top=11)
        put(action(if (reason == PageError.FILTER || reason == PageError.RULES) "Ver protección" else "Reintentar") {
            if (reason == PageError.FILTER || reason == PageError.RULES) protection() else engine.reload(current)
        },top=28)
        put(action("Ir al inicio",layer,snow) { goHome() },top=12)
    })
}
