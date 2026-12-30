package app.bruma.browser

import android.content.ClipboardManager
import android.graphics.Color
import android.text.InputType
import android.text.format.DateUtils
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

internal class Bound(val host: FrameLayout) : RecyclerView.ViewHolder(host)
internal class Cards(val size: Int, val card: (Int) -> View): RecyclerView.Adapter<Bound>() {
    override fun getItemCount() = size
    override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Bound(FrameLayout(parent.context).apply {
        layoutParams = RecyclerView.LayoutParams(MATCH,WRAP)
    })
    override fun onBindViewHolder(holder: Bound, position: Int) {
        holder.host.removeAllViews()
        holder.host.layer(card(position),MATCH,WRAP)
    }
}

private fun BrowserActivity.backTitle(label: String, back: () -> Unit): LinearLayout {
    val bar = row().apply { pad(6,6,12,6) }
    bar.put(button(Symbol.RETURN,"Volver",snow,22,back),48.dp,48.dp)
    bar.put(label(label,21,snow,770,0),0,WRAP,1f)
    return bar
}

internal fun BrowserActivity.openTabs(privateMode: Boolean = current.privateMode) {
    if (current.view != null && overlay == null) current.capture()
    trimPreviews()
    val screen = col().apply { setBackgroundColor(ink) }
    val header = row().apply { pad(9,6) }
    val stackModes = largeText || resources.configuration.screenWidthDp<350
    val modes = (if (stackModes) col() else row()).apply { background = shape(layer,18); pad(4) }
    val highlight = if (privateMode) purple else accent
    for (mode in listOf(false,true)) {
        val name = if (mode) "Privadas" else "Normales"
        val active = mode == privateMode
        val tab = label("$name  ${count(mode)}",13,if (active) highlight else sub,700,0).apply {
            minimumHeight = 48.dp
            isSelected = active
            pad(4,6)
            gravity = Gravity.CENTER
            if (active) background = shape(if(mode) color("352F4B") else color("1B3F45"),15)
            press("$name, ${count(mode)}") { openTabs(mode) }
        }
        if (stackModes) modes.put(tab) else modes.put(tab,0,WRAP,1f)
    }
    header.put(button(Symbol.CLOSE,"Cerrar selector de pestañas") { dismiss() },48.dp,48.dp)
    header.put(modes,0,WRAP,1f)
    val list = tabs.filter { it.privateMode == privateMode }
    header.put(button(Symbol.DELETE,"Cerrar todas",if(list.isEmpty()) inactive else sub,20) {
        if(list.isNotEmpty()) confirm("Cerrar pestañas","Se cerrarán las ${list.size} pestañas ${if(privateMode) "privadas" else "normales"}.","Cerrar todas",true) {
            closeGroup(privateMode)
        }
    },48.dp,48.dp)
    screen.put(header)
    if (list.isEmpty()) {
        screen.put(col().apply {
            gravity = Gravity.CENTER
            pad(24,12)
            put(glyph(if(privateMode) Symbol.PRIVATE else Symbol.TABS,highlight,42),60.dp,60.dp)
            put(label(if(privateMode) "Navegación privada" else "Sin pestañas",21,snow,750,2).apply { gravity=Gravity.CENTER },top=14)
            val info = if (privateMode) "La sesión usa cookies independientes y no guarda tus visitas en el historial de Bruma." else "Abre una pestaña nueva para navegar."
            put(label(info,15,sub,520,0).apply { gravity=Gravity.CENTER },top=12)
        },MATCH,0,1f)
    } else {
        val grid = RecyclerView(this)
        val columns = (resources.configuration.screenWidthDp / (if (largeText) 302 else 172)).coerceIn(1,5)
        grid.layoutManager = GridLayoutManager(this,columns)
        grid.pad(10,8)
        grid.clipToPadding=false
        grid.adapter = Cards(list.size) { index ->
            val item = list[index]
            val card = col().apply {
                background = shape(if (item===current) panel else layer,20,if(item===current) highlight else edge)
                pad(5,2,5,5)
                press("Seleccionar " + item.displayName) { switch(item,false) }
            }
            val title = row()
            title.space(5)
            val icon = item.favicon
            if (icon == null || item.home) title.put(glyph(if (privateMode) Symbol.PRIVATE else Symbol.GLOBE,highlight,16),19.dp,24.dp)
            else title.put(ImageView(this).apply { setImageBitmap(icon) },18.dp,18.dp)
            title.space(6)
            title.put(label(item.displayName,13,snow,650,2),0,WRAP,1f)
            title.put(button(Symbol.CLOSE,"Cerrar " + item.displayName,sub,18) {
                closeTab(item)
                if(tabs.isNotEmpty() && count(privateMode)>0) openTabs(privateMode) else dismiss()
            },48.dp,48.dp)
            card.put(title)
            val photo = frame().apply {
                background=shape(ink,15)
                clipToOutline=true
            }
            val image = item.thumbnail
            if (!item.home && image != null && !item.privateMode) photo.layer(ImageView(this).apply {
                setImageBitmap(image); scaleType=ImageView.ScaleType.CENTER_CROP
            }) else {
                val fallback = if(item.privateMode) glyph(Symbol.PRIVATE,purple,39) else if(item.home)
                    ImageView(this).apply { setImageResource(R.drawable.ic_bruma) } else
                    Badge(this,Urls.host(item.url),item.title,30).apply { background=shape(surface,16) }
                photo.layer(fallback,62.dp,62.dp)
            }
            val height = (resources.configuration.screenWidthDp/columns).coerceIn(145,230)
            card.put(photo,MATCH,height.dp)
            frame().apply { layer(card,MATCH,WRAP,Gravity.CENTER,6,6) }
        }
        val pos = list.indexOf(current)
        if(pos>0) grid.scrollToPosition(pos)
        screen.put(grid,MATCH,0,1f)
    }
    screen.put(action(if(privateMode) "+  Nueva pestaña privada" else "+  Nueva pestaña",highlight) {
        newTab(privateMode,focus=true)
    },side=20,top=10)
    screen.space(16)
    show(screen,privateContent = privateMode)
}

internal fun BrowserActivity.openSearch() {
    val screen = col().apply { setBackgroundColor(ink); pad(12,8) }
    val bar = row()
    val preset = if (current.home) "" else current.url
    val search = field("Buscar o escribir URL",preset).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        contentDescription = "Dirección o búsqueda"
        pad(13,8,44,8)
    }
    bar.put(button(Symbol.RETURN,"Cancelar") { dismiss() },48.dp,48.dp)
    val wrap = frame()
    wrap.layer(search,MATCH,if (largeText) 62.dp else 52.dp)
    val reset = button(Symbol.CLOSE,"Limpiar",sub,19) { search.text.clear() }
    wrap.layer(reset,48.dp,48.dp,Gravity.END or Gravity.CENTER_VERTICAL)
    bar.put(wrap,0,if (largeText) 64.dp else 54.dp,1f)
    screen.put(bar)
    val list = col().apply { pad(6,9) }
    screen.put(scroller(list),MATCH,0,1f)
    fun go(raw:String) {
        val target = Urls.resolve(raw,store.search)
        if (target == null) search.error = "Escribe una búsqueda o una dirección HTTP o HTTPS"
        else visit(target)
    }
    var revision = 0
    fun suggest() {
        val tag = ++revision
        val value = search.text.toString().trim()
        reset.visibility = if(value.isEmpty()) View.INVISIBLE else View.VISIBLE
        list.removeAllViews()
        if (value.isNotBlank()) {
            val dest = Urls.resolve(value,store.search)
            if (dest != null) {
                val query = dest.startsWith(store.search.template)
                list.option(if(query) Symbol.SEARCH else Symbol.GLOBE, value.take(96),
                    if(query) "Buscar con ${store.search.label}" else Urls.host(dest),accent,arrow=true) { go(value) }
            } else list.paragraph("Solo puedes abrir direcciones HTTP o HTTPS",coral)
            if (preset.isNotBlank() && value == preset) {
                list.option(Symbol.COPY,"Copiar dirección") { copyText(value) }
                list.option(Symbol.SHARE,"Compartir enlace") { share(value) }
            }
        } else {
            list.option(Symbol.CLIP,"Pegar desde el portapapeles") {
                val clip = getSystemService(ClipboardManager::class.java).primaryClip
                val content = clip?.takeIf { it.itemCount>0 }?.getItemAt(0)?.text
                if (content.isNullOrBlank()) hint("No hay texto para pegar")
                else if (content.length > Urls.MAX_ADDRESS) search.error = "El texto es demasiado largo para abrirlo completo"
                else { search.setText(content); search.setSelection(search.length()) }
            }
            list.option(Symbol.SEARCH,"Buscador · ${store.search.label}",arrow=true) { chooseEngine() }
        }
        if (!current.privateMode && store.remember) {
            library.read(Library.Section.HISTORY,value,6) { history ->
                if (revision!=tag || overlay !== screen || history.isEmpty()) return@read
                list.rule()
                list.paragraph("Historial en este dispositivo")
                history.forEach { row ->
                    list.option(Symbol.CLOCK,row.title.ifEmpty { Urls.label(row.url) },Urls.label(row.url)) { visit(row.url) }
                }
            }
        } else if (current.privateMode) list.paragraph("Modo privado · Sin sugerencias del historial",purple)
    }
    search.doAfterTextChanged { suggest() }
    search.setOnEditorActionListener { _,action,event ->
        if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_SEARCH ||
            action == EditorInfo.IME_ACTION_DONE || event?.keyCode==KeyEvent.KEYCODE_ENTER && event.action==KeyEvent.ACTION_DOWN) {
            go(search.text.toString()); true
        } else false
    }
    show(screen)
    suggest()
    keyboard(search)
    if(preset.isNotEmpty()) search.selectAll()
}

internal fun BrowserActivity.saveBookmark() {
    val entry = current.record()
    if (entry.url.length>8192 || Urls.http(entry.url) == null) { hint("Esta dirección no se puede guardar"); return }
    sheet("Guardar favorito") {
        if(current.privateMode) paragraph("El favorito permanecerá guardado al cerrar la sesión privada.",purple)
        val name = field("Nombre",entry.title.ifEmpty { Urls.label(entry.url) })
        put(name,top=6)
        paragraph(Urls.host(entry.url))
        put(action("Guardar") {
            val item = entry.copy(title=name.text.toString().trim().ifEmpty { Urls.label(entry.url) })
            dismiss()
            library.put(Library.Section.MARKS,item) { hint(if(it) "Guardado en favoritos" else "No se pudo guardar") }
        },top=8)
    }
}

internal fun BrowserActivity.openLibrary(section: Library.Section) {
    val history = section == Library.Section.HISTORY
    val screen = col().apply { setBackgroundColor(ink) }
    val toolbar = backTitle(section.label) { dismiss() }
    if (history) toolbar.put(button(Symbol.DELETE,"Borrar historial",sub,21) {
        confirm("Borrar historial","Se borrarán las páginas de esta lista. Las pestañas abiertas y las cookies se conservarán.","Borrar historial",true) {
            cancelRouteVisits()
            library.remove(section,null) { ok ->
                if (!isDestroyed && !wiping) {
                    if (!ok) hint("No se pudo borrar todo el historial")
                    openLibrary(section)
                }
            }
        }
    },48.dp,48.dp)
    screen.put(toolbar)
    val search = field("Buscar en ${section.label.lowercase()}").apply { inputType=InputType.TYPE_CLASS_TEXT }
    screen.put(search,side=18,top=5)
    val pages = RecyclerView(this)
    pages.layoutManager = LinearLayoutManager(this)
    pages.pad(15,6)
    val host = frame()
    screen.put(host,MATCH,0,1f,top=8)
    show(screen)
    input=search
    var revision=0
    val pageSize = 100
    fun populate(offset: Int = 0) {
        val seq=++revision
        val query=search.text.toString()
        fun failed() {
            if (seq!=revision || overlay!==screen) return
            host.removeAllViews()
            host.layer(col().apply {
                gravity=Gravity.CENTER
                pad(22)
                put(label("No se pudo leer la lista",17,snow,720,0).apply { gravity=Gravity.CENTER })
                put(action("Reintentar") { populate(offset) },top=12)
            })
        }
        library.read(section,query,pageSize+1,offset,::failed) { rows ->
            val entries = rows.take(pageSize)
            if(seq!=revision || overlay!==screen) return@read
            host.removeAllViews()
            if (entries.isEmpty() && offset>0) { populate((offset-pageSize).coerceAtLeast(0)); return@read }
            if(entries.isEmpty()) {
                val empty = if(query.isNotEmpty()) "Sin resultados" else if(history) "Todavía no hay visitas" else "Todavía no hay favoritos"
                val note = when {
                    query.isNotEmpty() -> "Prueba con otro nombre o dirección."
                    history -> "Las páginas que visites en modo normal aparecerán aquí si el historial está activo."
                    else -> "Abre una página y elige «Guardar en favoritos» en el menú."
                }
                host.layer(col().apply {
                    gravity=Gravity.CENTER
                    pad(28,22)
                    put(glyph(if(history) Symbol.CLOCK else Symbol.BOOKMARK,accent,37),55.dp,54.dp)
                    put(label(empty,18,snow,700,2).apply { gravity=Gravity.CENTER },top=13)
                    put(label(note,14,sub,500,0).apply { gravity=Gravity.CENTER },top=8)
                })
            } else {
                val more = rows.size>pageSize
                val controls = if (more || offset>0) 1 else 0
                pages.adapter= Cards(entries.size+controls) { index ->
                    if (index==entries.size) return@Cards col().apply {
                        if (more) put(action("Siguiente página") { populate(offset+pageSize) },top=8)
                        if (offset>0) put(action("Página anterior",panel,snow) { populate(offset-pageSize) },top=8)
                        space(14)
                    }
                    val page = entries[index]
                    val header = row().apply { pad(4,7) }
                    header.put(Badge(this,Urls.host(page.url),page.title,21).apply { background=shape(surface,12) },40.dp,40.dp)
                    header.space(12)
                    val desc=Urls.label(page.url) + if(history) "  ·  " + DateUtils.getRelativeTimeSpanString(
                        page.at,System.currentTimeMillis(),DateUtils.MINUTE_IN_MILLIS) else ""
                    header.put(col().apply {
                        put(label(page.title.ifBlank { Urls.label(page.url) },15,snow,650))
                        put(label(desc,12,sub,540),top=4)
                    },0,WRAP,1f)
                    header.put(button(Symbol.MORE,"Opciones de " + page.title,sub,21) {
                        sheet(page.title,{ openLibrary(section) }) {
                            paragraph(page.url.take(180))
                            option(Symbol.ADD,"Abrir en otra pestaña") { newTab(current.privateMode,page.url) }
                            option(Symbol.COPY,"Copiar dirección") { copyText(page.url) { openLibrary(section) } }
                            if (!history) option(Symbol.HOME,"Añadir a accesos rápidos") {
                                editSite(initial = page)
                            }
                            option(Symbol.DELETE,"Eliminar",tint = coral) {
                                if (history) cancelRouteVisits()
                                library.remove(section,page.url) { ok ->
                                    if (!isDestroyed && !wiping) {
                                        if (!ok) hint("No se pudo eliminar la entrada")
                                        openLibrary(section)
                                    }
                                }
                            }
                        }
                    },48.dp,50.dp)
                    header.press(page.title) { visit(page.url) }
                    header
                }
                host.layer(pages)
                pages.scrollToPosition(0)
            }
        }
    }
    search.doAfterTextChanged { populate() }
    populate()
}

internal fun BrowserActivity.manageSites() {
    sheet("Accesos rápidos") {
        val sites = store.sites
        sites.forEach { site ->
            option(Symbol.EDIT,site.title,Urls.label(site.url),arrow=true) { editSite(site) }
        }
        if (sites.size < 12) put(action("Añadir acceso rápido") { editSite() },top=15)
        else paragraph("Para añadir otro acceso, elimina uno de los doce actuales.")
    }
}

internal fun BrowserActivity.editSite(existing: Entry? = null, initial: Entry? = null) {
    if (existing == null && store.sites.size>=12) {hint("Puedes guardar hasta 12 accesos"); return}
    sheet(if(existing!=null) "Editar acceso" else "Añadir acceso", { manageSites() }) {
        val item = existing ?: initial
        val name = field("Nombre",item?.title.orEmpty())
        val url = field("Dirección web",item?.url.orEmpty()).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        put(name,top=6)
        put(url,top=10)
        put(action("Guardar") {
            val raw=url.text.toString().trim()
            val safe=Urls.http(if(raw.contains("://")) raw else "https://$raw")
            if (safe==null || safe.length>8192) { url.error="Escribe una dirección HTTP o HTTPS"; return@action }
            val data = store.sites.toMutableList()
            val entry=Entry(safe,name.text.toString().trim().ifEmpty { Urls.label(safe) })
            val position = data.indexOfFirst { it.url == existing?.url }
            if (data.any { it.url==safe && it.url!=existing?.url }) {url.error="La dirección ya existe";return@action}
            if (position>=0) data[position]=entry else data.add(entry)
            store.sites=data
            dismiss()
            render(true)
        },top=16)
        if(existing != null) option(Symbol.DELETE,"Eliminar acceso",tint = coral) {
            store.sites = store.sites.filterNot { it.url == existing.url }
            dismiss()
            render(true)
        }
    }
}
