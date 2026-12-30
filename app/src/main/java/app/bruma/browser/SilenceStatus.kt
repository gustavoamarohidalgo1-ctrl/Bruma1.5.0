package app.bruma.browser

import android.view.View
import android.widget.LinearLayout

/** Native checks include every live WebView. A document check only has
 * meaning for a visible, committed page that can actually answer the probe. */
internal enum class SilenceStatus(val title: String, val detail: String, val short: String = title) {
    UNSUPPORTED("Carga detenida","Actualiza Android System WebView para navegar en silencio.","Actualizar WebView"),
    FAILED("Carga detenida","Bruma cerró una vista que no pudo proteger. Puedes volver a intentarlo en esa pestaña."),
    READY("Silencio preparado","Se activará antes de abrir una página.","Silencio fijo"),
    OPENING("Abriendo la página","La vista está silenciada mientras llega la página.","Abriendo…"),
    UNRESOLVED("Carga sin resolver","El sitio no confirmó una página nueva. Puedes detener la carga."),
    CHECKING("Comprobando la página","El silencio nativo está activo. Falta la respuesta de esta página.","Comprobando…"),
    CONFIRMED("Página en silencio","El silencio es permanente, incluso con los filtros en pausa.","En silencio"),
    CONNECTION("No se pudo abrir la página","Revisa la conexión o la dirección. La vista sigue silenciada.","Error de carga"),
    STOPPED("Página detenida","Revisa el aviso de la página antes de continuar."),
    PAUSED("Se revisará al volver","La vista en pausa conserva el silencio nativo.","Silencio fijo"),
    SUSPENDED("Suspendida","Bruma protegerá la vista antes de restaurar esta página.");

    val failed get() = this==UNSUPPORTED || this==FAILED
    val needsAction get() = failed || this==CONNECTION || this==STOPPED || this==UNRESOLVED
}

internal fun BrowserActivity.silenceStatus(): SilenceStatus = when {
    !Silence.supported -> SilenceStatus.UNSUPPORTED
    tabs.any { it.error==PageError.SILENCE } -> SilenceStatus.FAILED
    current.home && current.view==null -> SilenceStatus.READY
    current.error==PageError.CONNECTION && current.view!=null -> SilenceStatus.CONNECTION
    current.error!=null -> SilenceStatus.STOPPED
    current.paused || current.home -> SilenceStatus.PAUSED
    current.pending && current.progress==100 -> SilenceStatus.UNRESOLVED
    current.pending && current.view==null -> SilenceStatus.READY
    current.pending -> SilenceStatus.OPENING
    current.view==null -> SilenceStatus.SUSPENDED
    current.guardConfirmed -> SilenceStatus.CONFIRMED
    else -> SilenceStatus.CHECKING
}

internal fun BrowserActivity.stopLabel() =
    if (current.committed==null) "Detener e ir a Inicio" else "Detener y volver"

internal fun BrowserActivity.stopPending() {
    if (current.pending) {
        dismiss()
        engine.stop(current)
        saveTabs()
    }
}

internal fun BrowserActivity.silenceOption(host: LinearLayout) {
    val initial = silenceStatus()
    val status = label(initial.title,13,sub,520,0)
    host.option(Symbol.MUTE,"Silencio permanente",tint=if (initial.needsAction) coral else accent,
        arrow=true,extra=status) { silenceSheet() }
    // Keep an open menu in sync without its own timer or retaining the sheet.
    val update: (Boolean) -> Unit = {
        val next = silenceStatus().title
        if (status.text!=next) status.text=next
    }
    status.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { silenceReport=update; update(true) }
        override fun onViewDetachedFromWindow(v: View) { if (silenceReport===update) silenceReport=null }
    })
}
