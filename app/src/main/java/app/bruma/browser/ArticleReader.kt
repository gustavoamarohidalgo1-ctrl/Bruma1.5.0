package app.bruma.browser

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** A transient native overlay, owned by one confirmed page. The underlying
 * WebView retains its viewport, forms, playback state and normal watchdog. */
internal class ArticleReader(
    private val a: BrowserActivity, private val ref: DocumentRef,
    private val article: Article
) {
    private val secret = ref.tab.privateMode
    private val readerRoot = a.frame()
    private val page = a.col()
    private val top = a.frame()
    private val separator = View(a)
    private val body = a.frame()
    private val tint get() = if (secret) purple else accent
    private val prefs = a.store.prefs
    private val first = ReadingStyle(
        prefs.getInt("readerSize",ReadingStyle.DEFAULT).coerceIn(ReadingStyle.MIN,ReadingStyle.MAX),
        prefs.getBoolean("readerSerif",true),prefs.getBoolean("readerPaper",false))
    private val content = ReadingView(a,article,Urls.authority(ref.url),secret,first) { link -> ask(link) }
    private var panelView: View? = null
    private var panelBack: (() -> Unit)? = null
    private var panelFocus: View? = null
    private var search: TextView? = null
    private var searchCount: TextView? = null
    private var querySerial = 0
    private var matches = emptyList<Article.Match>()
    private var cursor = 0
    private val main = Handler(Looper.getMainLooper())
    private var task: Future<*>? = null
    internal val list get() = content.list

    fun current() = a.reader===this && ref.same(a)

    fun open() {
        if (!ref.ready(a)) return
        readerRoot.isSaveFromParentEnabled = false
        readerRoot.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (Build.VERSION.SDK_INT>=30) readerRoot.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        ViewCompat.setAccessibilityPaneTitle(readerRoot,if (secret) "Lectura privada" else "Modo de lectura")
        readerRoot.layer(page)
        page.put(top)
        page.put(separator,MATCH,1.dp)
        page.put(body,MATCH,0,1f)
        body.layer(list)
        body.addOnLayoutChangeListener { _,l,_,r,_,_,_,_,_ ->
            val margin = if (r-l < 360.dp) 18.dp else 24.dp
            val width = (r-l-2*margin).coerceIn(1,680.dp)
            if (list.layoutParams.width!=width) list.layoutParams = list.layoutParams.apply { this.width=width }
        }
        toolbar()
        a.show(readerRoot,privateContent=secret)
        a.reader = this
        a.overlayCleanup = { close() }
        ref.tab.readingSpot?.let { content.position(it,true) }
    }

    private fun close() {
        if (current()) ref.tab.readingSpot = content.spot()
        a.reader = null
        resetQuery()
        content.detach()
    }

    fun resize() {
        content.spot()?.let { content.position(it,true) }
    }

    fun back(): Boolean {
        when {
            panelView!=null -> {
                val previous = panelBack
                hidePanel()
                previous?.invoke()
            }
            search!=null -> endSearch()
            else -> return false
        }
        return true
    }

    private fun toolbar() = with(a) {
        top.removeAllViews()
        val colors = content.colors
        page.setBackgroundColor(colors.page)
        separator.setBackgroundColor(colors.line)
        val bar = row().apply {
            pad(6,4)
            put(button(Symbol.RETURN,"Volver a la página",colors.text) { dismiss() },48.dp,48.dp)
            space(4)
            put(label(if (secret) "Privada" else "Lectura",15,colors.highlight,750,0),0,WRAP,1f)
            put(button(Symbol.CONTENTS,"Índice y enlaces",colors.text) { contents() },48.dp,48.dp)
            put(button(Symbol.SEARCH,"Buscar en el artículo",colors.text) { startSearch() },48.dp,48.dp)
            put(button(Symbol.TYPE,"Ajustar lectura",colors.text,25) { settings() },48.dp,48.dp)
        }
        top.layer(bar,MATCH,WRAP)
    }

    private fun hidePanel() {
        val old = panelView ?: return
        readerRoot.removeView(old)
        panelView = null
        refreshStyle = null
        panelBack = null
        page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        page.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        val prior = panelFocus
        if (prior!=null && !readerRoot.isInTouchMode) {
            val target = if (prior.isShown) prior else (top.getChildAt(0) as? LinearLayout)?.let { bar ->
                (0 until bar.childCount).map { bar.getChildAt(it) }
                    .firstOrNull { it.contentDescription!=null && it.contentDescription==prior.contentDescription }
            }
            target?.requestFocus()
        }
        panelFocus = null
    }

    private fun popup(title: String, previous: (() -> Unit)? = null, windowed: Boolean = false, build: LinearLayout.() -> Unit) = with(a) {
        if (!current()) return@with
        hidePanel()
        val scrim = frame().apply {
            setBackgroundColor(color("9C00060D"))
            isFocusableInTouchMode = true
        }
        val card = col().apply {
            pad(18,12,18,24)
            background = shape(layer,24)
            isClickable = true
            isSoundEffectsEnabled = false
            isHapticFeedbackEnabled = false
            put(row().apply {
                put(label(title,19,snow,750,0),0,WRAP,1f)
                put(button(Symbol.CLOSE,"Cerrar panel",sub) { hidePanel() },48.dp,48.dp)
            })
            space(8)
            build()
        }
        val sheet = if (windowed) card else scroller(card).apply { isFillViewport=false }
        scrim.layer(View(a).apply { press("Cerrar panel de lectura") { hidePanel() } })
        scrim.layer(sheet,MATCH,WRAP,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        scrim.addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_ ->
            val width = (right-left).coerceAtMost(560.dp)
            if (sheet.layoutParams.width!=width) sheet.layoutParams=sheet.layoutParams.apply { this.width=width }
        }
        panelView = scrim
        panelBack = previous
        panelFocus = page.findFocus()
        page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        page.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        readerRoot.layer(scrim)
        ViewCompat.setAccessibilityPaneTitle(scrim,title)
        scrim.requestFocus()
    }

    private fun settings() = popup("Ajustar lectura") {
        val currentSize = a.label("",17,snow,730,0).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val down = a.button(Symbol.MINUS,"Reducir letra") { update(content.style.adjust(-1)) }
        val up = a.button(Symbol.ADD,"Aumentar letra") { update(content.style.adjust(1)) }
        put(a.row().apply {
            put(down,54.dp,50.dp)
            put(currentSize,0,WRAP,1f)
            put(up,54.dp,50.dp)
        })
        rule()
        fun choices(title: String, first: TextView, other: TextView) {
            paragraph(title)
            if (a.largeText) {
                put(first); put(other,top=8)
            } else put(a.row().apply {
                put(first,0,WRAP,1f)
                space(10)
                put(other,0,WRAP,1f)
            })
            space(14)
        }
        val serif = a.action("Serif") { update(content.style.copy(serif=true)) }.apply {
            typeface=android.graphics.Typeface.SERIF
        }
        val sans = a.action("Manrope") { update(content.style.copy(serif=false)) }
        choices("Tipo de letra",serif,sans)
        val night = a.action("Noche") { update(content.style.copy(paper=false)) }
        val paper = a.action("Papel") { update(content.style.copy(paper=true)) }
        choices("Fondo",night,paper)
        if (secret) paragraph("Los ajustes de esta lectura privada se descartan al salir.")
        put(a.action("Listo",tint,darkText) { hidePanel() })
        fun select(view: TextView, value: Boolean) {
            view.isSelected=value
            view.background=shape(if (value) tint else panel,16)
            view.setTextColor(if (value) darkText else snow)
        }
        refreshStyle = {
            val style = content.style
            currentSize.text = a.getString(R.string.reading_size,style.size)
            down.isEnabled = style.size>ReadingStyle.MIN
            up.isEnabled = style.size<ReadingStyle.MAX
            down.alpha = if (down.isEnabled) 1f else .45f
            up.alpha = if (up.isEnabled) 1f else .45f
            select(serif,style.serif); select(sans,!style.serif)
            select(night,!style.paper); select(paper,style.paper)
        }
        refreshStyle?.invoke()
    }
    private var refreshStyle: (() -> Unit)? = null

    private fun update(style: ReadingStyle) {
        if (!current() || content.style==style) return
        content.appearance(style)
        if (!secret) prefs.edit {
            putInt("readerSize",style.size)
            putBoolean("readerSerif",style.serif)
            putBoolean("readerPaper",style.paper)
        }
        toolbar()
        refreshStyle?.invoke()
    }

    private fun contents(restore: Int = 0) {
        val entries = mutableListOf<LinearLayout.() -> Unit>()
        entries.add {
            option(Symbol.UP,"Principio del artículo",tint=tint) {
                hidePanel()
                content.position(ReadingSpot(0))
            }
        }
        val links = linkedMapOf<String,String>()
        article.rows.forEachIndexed { i,row ->
            if (row.heading) entries.add {
                option(Symbol.CONTENTS,row.text.take(160)) {
                    hidePanel()
                    content.position(ReadingSpot(i))
                }
            }
            row.links.forEach { link ->
                if (!links.containsKey(link.destination))
                    links[link.destination]=row.text.substring(link.start,link.end).take(120)
            }
        }
        if (links.isNotEmpty()) {
            entries.add { rule(); paragraph("Enlaces del artículo") }
            links.forEach { (url,title) ->
                val index = entries.size
                entries.add { option(Symbol.ARROW,title,Urls.authority(url)) { ask(url,index) } }
            }
        } else if (entries.size==1) entries.add { paragraph("Este artículo no tiene secciones ni enlaces.") }

        // An article can contain hundreds of headings. Construct just the
        // visible rows for long lists, with a stationary close action.
        val windowed = entries.size>10
        popup("Índice y enlaces",windowed=windowed) {
            if (windowed) put(RecyclerView(a).apply {
                layoutManager = LinearLayoutManager(a)
                itemAnimator = null
                isSaveEnabled = false
                isSoundEffectsEnabled = false
                adapter = Cards(entries.size) { i -> a.col().apply(entries[i]) }
                if (restore in 1 until entries.size) scrollToPosition(restore)
            }) else entries.forEach { it(this) }
        }
    }

    private fun ask(destination: String, fromIndex: Int? = null) {
        val safe = ArticleText.link(destination) ?: return
        val restore: (() -> Unit)? = if (fromIndex!=null) ({ contents(fromIndex) }) else null
        popup(if (secret) "Abrir en otra pestaña privada" else "Abrir en otra pestaña",restore) {
            paragraph(Urls.authority(safe),if (safe.startsWith("http:")) coral else tint)
            put(a.label(safe,14,sub,520,0).apply { textDirection=View.TEXT_DIRECTION_LTR })
            put(a.action("Abrir enlace",tint,darkText) {
                if (current() && ref.ready(a)) a.newTab(secret,safe)
                else if (current()) a.hint("Espera a que se compruebe la página")
            },top=18)
            put(a.action("Cancelar",panel,snow) { back() },top=8)
        }
    }

    private fun startSearch() = with(a) {
        val anchor = content.spot()
        top.removeAllViews()
        val field = field("Buscar en el artículo").apply {
            contentDescription="Buscar en el artículo"
            filters = arrayOf(InputFilter.LengthFilter(128))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            pad(12,9)
        }
        val indicator = label("",14,tint,690,0).apply {
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        search = field
        searchCount = indicator
        val box = col().apply {
            setBackgroundColor(layer)
            if (secret) put(label("Privada",13,purple,720,0),side=14,top=4)
            put(field,side=12,top=6)
            put(row().apply {
                pad(15,0,6,0)
                put(indicator,0,WRAP,1f)
                put(button(Symbol.UP,"Coincidencia anterior") { step(-1) },48.dp,48.dp)
                put(button(Symbol.DOWN,"Coincidencia siguiente") { step(1) },48.dp,48.dp)
                put(button(Symbol.CLOSE,"Cerrar búsqueda") { endSearch() },48.dp,48.dp)
            })
        }
        top.layer(box,MATCH,WRAP)
        field.doAfterTextChanged { find(it.toString()) }
        field.setOnEditorActionListener { _,_,_ -> step(1); true }
        keyboard(field)
        if (anchor!=null) content.position(anchor,true)
    }

    private fun resetQuery() {
        querySerial++
        task?.cancel(false)
        main.removeCallbacksAndMessages(null)
        matches = emptyList()
        cursor = 0
    }

    private fun find(query: String) {
        resetQuery()
        searchCount?.text=""
        content.select(null)
        if (query.isBlank()) return
        val id = querySerial
        main.postDelayed({
            task = queries.submit {
                val found = article.find(query)
                main.post {
                    if (id!=querySerial || !current() || search==null) return@post
                    matches = found
                    step(0)
                }
            }
        },110)
    }

    private fun step(delta: Int) {
        val total = minOf(matches.size,Article.MAX_MATCHES)
        if (total==0) {
            if (search?.text?.isNotBlank()==true) searchCount?.setText(R.string.reading_empty)
            return
        }
        cursor = (cursor+delta+total)%total
        searchCount?.text = a.getString(R.string.reading_position,cursor+1,total,if (total<matches.size) "+" else "")
        content.select(matches[cursor])
    }

    private fun endSearch() {
        val anchor = content.spot()
        resetQuery()
        a.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(readerRoot.windowToken,0)
        a.input = null
        search = null
        searchCount = null
        content.select(null)
        toolbar()
        if (anchor!=null) content.position(anchor,true)
    }

    private companion object { val queries = Executors.newSingleThreadExecutor() }
}
