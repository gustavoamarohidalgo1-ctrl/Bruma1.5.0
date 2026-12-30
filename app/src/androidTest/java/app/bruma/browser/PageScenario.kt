package app.bruma.browser

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import org.junit.Assert.*

abstract class PageScenario : BrowserScenario() {
    protected val site = "http://127.0.0.1:18767"
    protected fun open(path: String, priv: Boolean = false): WebView {
        requireSite()
        ui { if (priv) it.newTab(true,site+path) else it.visit(site+path) }
        waitPage(path)
        eventually("protección del documento") { ui { it.current.guardConfirmed } }
        return current()
    }

    protected fun allViews(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(allViews(root.getChildAt(i)))
    }

    protected fun hasLabel(text: String) = ui { a -> labels(a.overlay).any { text in it } }

    protected fun click(text: String) {
        eventually("botón $text",6500) {
            ui { a ->
                val screen = a.overlay ?: return@ui false
                // Panels cover the article, which can contain the same heading.
                var v: View? = allViews(screen).filterIsInstance<TextView>().lastOrNull {
                    it.text.toString()==text && it.isShown
                } ?: return@ui false
                while (v!=null && v!==screen && !v.isClickable) v = v.parent as? View
                if (v===screen || v==null) return@ui false
                v.performClick()
            }
        }
    }

    protected fun openCaptions() {
        ui { it.menu() }
        click("Subtítulos del vídeo")
    }
    protected fun chooseSpanish(multiple: Boolean = true) {
        openCaptions()
        click(if (multiple) "Español" else "Mostrar en español")
    }
    protected fun play(web: WebView) {
        eventually("vídeo disponible") { eval(web,"document.getElementById('v').readyState>=2")=="true" }
        tap(web,"jugar")
        eventually("vídeo en movimiento") { eval(web,"document.getElementById('v').currentTime>0.4")=="true" }
    }
    protected fun cue(web: WebView, index: Int=0) {
        eventually("entrada de texto activa") {
            eval(web,"v.textTracks[$index].mode==='showing' && v.textTracks[$index].activeCues?.length===1")=="true"
        }
        assertSilent()
        assertTrue(ui { it.current.guardConfirmed })
    }
}
