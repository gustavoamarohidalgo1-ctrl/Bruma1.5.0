package app.bruma.browser

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.Future

internal enum class DocumentAction(val file: String, val title: String) {
    READER("reader.js","Modo de lectura"),
    PAUSE("pause.js","Pausar vídeos")
}

/** A menu choice belongs to a specific live, checked main document. */
internal class DocumentRef(val tab: Tab, val web: WebView) {
    private val epoch = tab.document
    private val page = tab.navigation.page.stats
    val url = tab.source
    fun same(a: BrowserActivity) = !a.isFinishing && !a.isDestroyed && !a.wiping &&
        a.current===tab && !tab.home && tab.error==null && tab.view===web && !tab.pending &&
        epoch==tab.document && page===tab.navigation.page.stats && tab.source==url && web.url==url
    fun ready(a: BrowserActivity) = same(a) && !tab.paused && tab.guardConfirmed && a.engine.guard(tab)
}

internal fun BrowserActivity.requestDocument(action: DocumentAction) {
    val ref = current.view?.let { DocumentRef(current,it) }
    if (ref==null || !ref.ready(this)) {
        message(action.title,"Espera a que se abra y se compruebe la página.")
        return
    }
    // Keep the menu in place for fast replies. Back, another selection, a new
    // page or a tab change invalidates the callback.
    PageRequest(this,ref,action).start()
}

internal class PageRequest(
    private val browser: BrowserActivity,
    private val ref: DocumentRef,
    private val action: DocumentAction
) {
    private val main = Handler(Looper.getMainLooper())
    private var job: Future<*>? = null
    private var closed = false

    fun current() = !closed && browser.pageRequest===this && ref.same(browser) && !ref.tab.paused
    fun cancel() {
        closed = true
        job?.cancel(false)
        main.removeCallbacksAndMessages(null)
        if (browser.pageRequest===this) browser.pageRequest = null
    }

    fun start() {
        browser.pageRequest?.cancel()
        browser.pageRequest = this
        main.postDelayed({
            if (current()) explain("La página tardó demasiado en responder.")
            else cancel()
        },5_000)
        // Load assets and decode bounded replies off the UI thread.
        val assets = browser.assets
        job = worker.submit {
            val script = runCatching { assets.open(action.file).bufferedReader().use { it.readText() } }.getOrNull()
            main.post {
                if (!current()) { cancel(); return@post }
                if (script.isNullOrBlank() || !ref.ready(browser)) { unavailable(); return@post }
                runCatching {
                    val argument = JSONObject.quote(ref.url)
                    ref.web.evaluateJavascript("$script($argument)") { raw ->
                        if (!current()) { cancel(); return@evaluateJavascript }
                        if (raw==null || raw.length>210_000) { unavailable(); return@evaluateJavascript }
                        decode(raw)
                    }
                }.onFailure { unavailable() }
            }
        }
    }

    private fun decode(raw: String) {
        job = worker.submit {
            val result = runCatching { DocumentReply.parse(action,raw) }.getOrNull()
            main.post {
                if (!current()) { cancel(); return@post }
                if (result==null || !ref.ready(browser)) { unavailable(); return@post }
                when (result) {
                    is DocumentReply.Reading -> {
                        cancel()
                        ArticleReader(browser,ref,result.article).open()
                    }
                    is DocumentReply.Pause -> when {
                        result.total==0 -> explain("No encontré vídeos en la página principal. Si están dentro de otro reproductor, usa sus controles.")
                        result.active==0 -> done("Los vídeos ya están en pausa o han terminado")
                        result.paused!=result.active -> explain("Algún vídeo sigue activo. Prueba con los controles del sitio.")
                        else -> done(if (result.paused==1) "Un vídeo en pausa" else result.paused.toString()+" vídeos en pausa")
                    }
                    is DocumentReply.Note -> when (result.code) {
                        "many" -> explain(if (action==DocumentAction.PAUSE)
                            "Hay demasiados vídeos. Usa los controles del sitio." else
                            "Hay varios artículos en esta página. Abre uno y vuelve a intentarlo.")
                        "changed" -> explain("La página cambió. Vuelve a intentarlo.")
                        "large" -> explain("Esta página es demasiado extensa para mostrar el artículo completo. Puedes seguir leyendo en el sitio.")
                        "blocked" -> explain("Cierra primero el aviso de la página y vuelve a intentarlo.")
                        else -> unavailable()
                    }
                }
            }
        }
    }

    private fun unavailable() {
        if (current()) explain(if (action==DocumentAction.READER)
            "No encontré un artículo para leer. Prueba en una página con un título y varios párrafos."
            else "Este sitio no permite pausar los vídeos desde aquí. Prueba en el reproductor.")
        else cancel()
    }
    private fun done(message: String) {
        cancel()
        browser.dismiss()
        browser.hint(message)
    }
    private fun explain(message: String) {
        cancel()
        browser.sheet(action.title) {
            paragraph(message)
            put(browser.action("Volver a la página") { browser.dismiss() },top=10)
        }
    }
    private companion object { val worker = Executors.newSingleThreadExecutor() }
}
