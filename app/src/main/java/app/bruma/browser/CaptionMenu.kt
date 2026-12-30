package app.bruma.browser

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.accessibility.CaptioningManager
import android.webkit.WebView
import android.widget.LinearLayout
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

internal fun BrowserActivity.captions() {
    val tab = current
    val web = tab.view
    if (web==null || wiping || tab.paused || tab.home || tab.error!=null || tab.pending ||
        !tab.guardConfirmed || web.url!=tab.source || !engine.guard(tab)) {
        sheet("Subtítulos del vídeo") {
            paragraph("Espera a que se abra y se compruebe la página.")
            put(action("Volver") { dismiss() },top=8)
        }
        return
    }
    val script = runCatching {
        assets.open("captions.js").bufferedReader().use { it.readText() }
    }.getOrNull()
    if (script.isNullOrBlank()) {
        message("Subtítulos del vídeo","No se pudo consultar el reproductor.")
        return
    }
    lateinit var body: LinearLayout
    sheet("Subtítulos del vídeo") {
        body = col()
        put(body)
    }
    val session = CaptionMenu(this,tab,web,body,script)
    captionMenu = session
    overlayCleanup = { captionMenu=null; session.close() }
    session.start()
}

/** One user request, bound to a view, an epoch and the currently visible
 * player. Web content can return labels and status, never a native command. */
internal class CaptionMenu(
    private val browser: BrowserActivity, private val tab: Tab, private val web: WebView,
    private val body: LinearLayout, private val script: String
) {
    private val epoch = tab.document
    private val page = tab.navigation.page.stats
    private val location = tab.source
    private val token = JSONObject.quote(UUID.randomUUID().toString())
    private val main = Handler(Looper.getMainLooper())
    private val delays = longArrayOf(120,220,360,580,900,1300,1800)
    private var closed = false
    private var request = 0
    private val spanish = Locale.forLanguageTag("es")
    private val preferred = runCatching {
        browser.getSystemService(CaptioningManager::class.java).locale?.language
    }.getOrNull() ?: "es"

    fun current() = !closed && browser.captionMenu===this && browser.current===tab && !browser.wiping &&
        !browser.isFinishing && !browser.isDestroyed && tab.view===web && !tab.paused && !tab.home &&
        tab.error==null && !tab.pending && tab.document==epoch && tab.source==location && web.url==location

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        release()
    }

    private fun release() {
        // Only the matching menu can restore a track it was still loading.
        // A provisional navigation may yet leave the same page on screen.
        if (tab.view===web && tab.error==null && tab.navigation.page.stats===page)
            runCatching { web.evaluateJavascript("$script('close',$token,-1)",null) }
    }

    fun start() {
        waiting("Buscando pistas en este vídeo…")
        run("list")
    }

    private fun waiting(text: String) = with(browser) {
        body.removeAllViews()
        body.paragraph(text,accent)
        body.put(action("Cancelar",panel,snow) { dismiss() },top=12)
    }

    private fun run(command: String, index: Int = -1, step: Int = 0) {
        if (!current()) return
        if (!tab.guardConfirmed || !browser.engine.guard(tab)) {
            if (current()) explain("Vuelve a comprobar la página antes de elegir una pista.")
            return
        }
        val serial = ++request
        val deadline = Runnable {
            if (current() && serial==request) {
                request++
                explain("El reproductor tardó demasiado en responder.")
            }
        }
        main.postDelayed(deadline,4_000L)
        runCatching {
            web.evaluateJavascript("$script('$command',$token,$index)") { raw ->
                main.removeCallbacks(deadline)
                if (serial!=request || !current() || !browser.engine.guard(tab)) return@evaluateJavascript
                val value = runCatching { JSONObject(requireNotNull(raw).also { require(it.length<=16_384) }) }.getOrNull()
                when (value?.optString("s")) {
                    "list" -> if (command=="list") choices(value) else explain("El vídeo cambió.")
                    "on", "restored" -> {
                        browser.dismiss()
                        browser.hint(if (command=="undo") "Selección anterior restaurada" else "Subtítulos activados")
                    }
                    "loading" -> if (step<delays.size) {
                        main.postDelayed({ run("poll",index,step+1) },delays[step])
                    } else explain("Los subtítulos siguen sin estar disponibles. Inténtalo de nuevo en unos instantes.")
                    "many" -> explain("Hay varios vídeos visibles. Elige los subtítulos en el reproductor o deja un solo vídeo a la vista.")
                    "missing" -> explain("No encontré un vídeo visible en la página. Si está dentro de otro reproductor, usa sus controles.")
                    "none" -> explain("No encontré una pista compatible. Revisa el botón de subtítulos del reproductor.")
                    "changed" -> explain("El vídeo o sus pistas cambiaron. Vuelve a elegir.")
                    "failed" -> explain("No se pudieron cargar los subtítulos.")
                    "empty" -> explain("Esta pista aún no contiene texto. Si es una emisión en directo, vuelve a intentarlo más tarde.")
                    else -> explain("El reproductor no permite consultar estas pistas. Revisa sus controles de subtítulos.")
                }
            }
        }.onFailure {
            main.removeCallbacks(deadline)
            if (current()) explain("No se pudo consultar el reproductor.")
        }
    }

    private fun explain(text: String) = with(browser) {
        release()
        body.removeAllViews()
        body.paragraph(text)
        body.put(action("Reintentar") { if (current()) captions() },top=10)
        body.put(action("Volver al vídeo",panel,snow) { dismiss() },top=9)
    }

    private data class Track(val index: Int, val lang: String, val title: String, val detail: String, val on: Boolean)

    private fun choices(data: JSONObject) = with(browser) {
        val rows = data.optJSONArray("tracks")
        if (rows==null || rows.length() !in 1..32) {
            explain("No encontré una pista compatible.")
            return@with
        }
        val tracks = (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val lang = row.optString("lang").takeIf { it.matches(Regex("[A-Za-z0-9-]{1,35}")) }.orEmpty()
            val locale = Locale.forLanguageTag(lang)
            val title = locale.getDisplayName(spanish).take(64).ifBlank { "Pista ${i+1}" }
            val name = row.optString("name").take(48).replace(Regex("""[^\p{L}\p{M}\p{N} .()_–-]"""),"").trim()
            val detail = buildList {
                add(if (row.optBoolean("cc")) "Con sonidos descritos" else "Subtítulos")
                if (name.isNotBlank() && !name.equals(title,true)) add(name)
                if (row.optBoolean("on")) add("En uso")
            }.joinToString(" · ")
            Track(i,locale.language,title,detail,row.optBoolean("on"))
        }.sortedByDescending { it.lang==preferred }
        if (tracks.size!=rows.length()) { explain("No se pudieron leer las pistas."); return@with }
        body.removeAllViews()
        val undo = data.optBoolean("own")
        if (tracks.any { it.on }) body.paragraph(if (undo) "Subtítulos activados" else
            "El reproductor ya muestra subtítulos.",accent)
        if (tracks.any { !it.on }) {
            body.paragraph("Elige una pista del sitio. Puede requerir una descarga de texto. El vídeo seguirá en silencio.")
        }
        tracks.forEach { track ->
            val duplicate = tracks.count { it.title==track.title }>1
            val title = when {
                tracks.size==1 && !track.on && track.lang.isNotEmpty() -> "Mostrar en ${track.title}"
                else -> track.title.replaceFirstChar { it.titlecase(spanish) }
            }
            val detail = if (duplicate) "${track.detail} · Pista ${track.index+1}" else track.detail
            val button = body.option(if (track.on) Symbol.CHECK else Symbol.CAPTIONS,title,detail,
                tint=if (track.on) accent else snow) {
                if (!track.on && current()) {
                    waiting("Cargando subtítulos…")
                    run("choose",track.index)
                }
            }
            if (track.on) { button.isClickable=false; button.isSelected=true }
        }
        if (undo) body.option(Symbol.RETURN,"Deshacer mi selección",tint=accent) {
            if (current()) { waiting("Restaurando la selección…"); run("undo") }
        }
        body.put(action("Volver al vídeo",panel,snow) { dismiss() },top=10)
    }
}
