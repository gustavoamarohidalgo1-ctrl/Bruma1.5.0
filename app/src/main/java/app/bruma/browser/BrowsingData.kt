package app.bruma.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import android.widget.ProgressBar
import androidx.webkit.WebViewFeature

/** A single operation owns the default profile across recreations. Every
 * continuation is bound to this run and each provider gets exactly one vote. */
internal object BrowsingData {
    enum class Phase { PREPARING, ERASING, SLOW, PREPARE_FAILED, INCOMPLETE, COMPLETE }
    private var operation: Erase? = null
    val running get() = operation!=null
    private val listeners = mutableSetOf<(Phase) -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    fun detach(listener: (Phase) -> Unit) { listeners.remove(listener) }

    fun erase(store: Store, context: Context, listener: (Phase) -> Unit) {
        listeners.add(listener)
        val current = operation
        if (current!=null) {
            listener(current.phase)
            return
        }
        val next = Erase(store)
        operation = next
        next.start(context.applicationContext)
    }

    private class Erase(val store: Store) {
        var phase = Phase.PREPARING
        private var history: Boolean? = null
        private var sites: Boolean? = null
        private var finishing = false
        private val delay = Runnable { if (operation===this && !finishing) publish(Phase.SLOW) }

        private fun publish(value: Phase, ended: Boolean = false) {
            if (operation!==this) return
            phase = value
            val callbacks = listeners.toList()
            if (ended) {
                main.removeCallbacks(delay)
                operation = null
                listeners.clear()
            }
            callbacks.forEach { it(value) }
        }

        fun start(context: Context) {
            publish(Phase.PREPARING)
            store.startWipe { id ->
                if (operation!==this) return@startWipe
                if (id==null) { publish(Phase.PREPARE_FAILED,true); return@startWipe }
                publish(Phase.ERASING)
                main.postDelayed(delay,15_000L)
                val library = Library(context)
                library.remove(Library.Section.HISTORY,null) {
                    if (history==null) { history=it; complete(id) }
                }
                library.shutdown()
                clearSites(context) { confirmed ->
                    if (sites==null) { sites=confirmed; complete(id) }
                }
            }
        }

        private fun clearSites(context: Context, done: (Boolean) -> Unit) {
            runCatching {
                WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
                var cache = true
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                    val cleaner = Silence.create(context,null)
                    cache = cleaner!=null
                    try { cleaner?.clearCache(true) } finally { cleaner?.destroy() }
                }
                eraseSiteData(context,null,WebStorage.getInstance(),CookieManager.getInstance()) {
                    done(it && cache)
                }
            }.onFailure { done(false) }
        }

        private fun complete(id: String) {
            if (operation!==this || finishing || history==null || sites==null) return
            finishing = true
            if (history!=true || sites!=true) {
                publish(Phase.INCOMPLETE,true)
                return
            }
            store.endWipe(id) { ok ->
                publish(if (ok) Phase.COMPLETE else Phase.INCOMPLETE,true)
            }
        }
    }
}

internal fun BrowserActivity.eraseAll() {
    dismiss()
    hideVideo()
    tabs.forEach { engine.destroy(it) }
    profiles.endSession()
    tabs.clear()
    tabs.add(Tab(false))
    switch(tabs.first(),false)
    BrowsingData.erase(store,applicationContext,wipeFinished)
}

internal fun BrowserActivity.wipeScreen(phase: BrowsingData.Phase) {
    if (isDestroyed || isFinishing) return
    if (phase==BrowsingData.Phase.COMPLETE) {
        dismiss()
        if (!PrivateCleanup.verified) hint("Datos normales borrados. Revisa la limpieza privada en Ajustes.")
        else hint("Historial y datos de sitios borrados")
        return
    }
    val retry = phase==BrowsingData.Phase.PREPARE_FAILED || phase==BrowsingData.Phase.INCOMPLETE
    val (title,info) = when (phase) {
        BrowsingData.Phase.PREPARING -> "Preparando borrado" to "Espera mientras Bruma guarda la solicitud."
        BrowsingData.Phase.PREPARE_FAILED -> "No se pudo guardar la solicitud" to
            "Libera espacio y vuelve a intentarlo antes de cerrar Bruma. El borrado aún no está confirmado."
        BrowsingData.Phase.INCOMPLETE -> "Limpieza incompleta" to
            "Falta confirmar parte del borrado. La navegación seguirá en pausa hasta que se complete."
        BrowsingData.Phase.SLOW -> "Android sigue limpiando" to
            "Puedes dejar Bruma en segundo plano. La navegación se reanudará cuando termine el borrado."
        else -> "Borrando datos de navegación" to "Los favoritos, accesos rápidos, archivos descargados y totales se conservan."
    }
    val body = col().apply {
        gravity = Gravity.CENTER
        pad(30,22)
        val icon = if (retry) glyph(Symbol.DELETE,coral,32) else ProgressBar(context)
        put(icon,48.dp,48.dp,gravity=Gravity.CENTER_HORIZONTAL)
        put(label(title,19,snow,760,0).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        },top=18)
        put(label(info,15,sub,520,0).apply { gravity=Gravity.CENTER },top=12)
        if (retry) put(action("Reintentar borrado") { if (!BrowsingData.running) eraseAll() },top=22)
        if (retry || phase==BrowsingData.Phase.SLOW)
            put(action("Dejar en segundo plano",panel,snow) { moveTaskToBack(true) },top=12)
    }
    show(scroller(body).apply { setBackgroundColor(ink) })
}
