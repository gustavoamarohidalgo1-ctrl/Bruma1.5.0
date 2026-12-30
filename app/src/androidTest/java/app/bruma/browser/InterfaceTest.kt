package app.bruma.browser

import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Also run at 320 dp with 150% and 200% system text on the test AVD. */
@RunWith(AndroidJUnit4::class)
class InterfaceTest : PageScenario() {
    private fun inspect(stage: String) {
        test.waitForIdleSync()
        SystemClock.sleep(220)
        ui { a ->
            val screen=a.overlay ?: a.shell
            val density=a.resources.displayMetrics.density
            val problems=mutableListOf<String>()
            var words=0
            var controls=0
            for (node in allViews(screen)) {
                if (!node.isShown || node.width==0 || node.height==0) continue
                if (node.isClickable && node !is android.webkit.WebView && node !is android.widget.ScrollView &&
                        (node.hasOnClickListeners() || node is TextView || node.contentDescription!=null)) {
                    controls++
                    if (node.isSoundEffectsEnabled || node.isHapticFeedbackEnabled)
                        problems.add("interacción ${node.contentDescription}")
                    if (node.width<47.6*density || node.height<47.6*density)
                        problems.add("objetivo ${node.contentDescription} ${node.width}x${node.height}")
                }
                if (node !is TextView || node.text.isBlank()) continue
                val layout=node.layout ?: continue
                val lost=(0 until layout.lineCount).sumOf { layout.getEllipsisCount(it) }
                val short=layout.height+node.compoundPaddingTop+node.compoundPaddingBottom>node.height+2
                words++
                if (node!==a.address && (lost>0 || short))
                    problems.add("texto ${node.text.take(45)} ($lost, $short)")
            }
            val width=(a.root.width/density).toInt()
            val font=a.resources.configuration.fontScale
            Log.i("BrumaCheck","UI stage=$stage width=$width scale=$font text=$words controls=$controls issues=${problems.size}")
            assertTrue("$stage · "+problems.joinToString(" / "),problems.isEmpty())
        }
    }

    @Test fun readableActionsAndNoInterfaceSound() {
        requireSite()
        inspect("inicio")
        open("/estable")
        inspect("web")
        ui { a ->
            val row=a.address!!.parent as ViewGroup
            val badge=a.badge!!.parent as View
            assertEquals(3,row.childCount)
            assertTrue(badge.contentDescription.contains("1"))
            a.menu()
        }
        inspect("menu")
        ui { it.silenceSheet() }
        inspect("silencio")
        ui { it.settingsScreen() }
        inspect("ajustes")
        ui { it.clearData() }
        inspect("borrado")
        ui { it.openTabs() }
        inspect("pestanas")
        ui { it.dismiss();it.protection() }
        inspect("proteccion")
        ui { it.dismiss() }
        open("/cine")
        openCaptions()
        eventually("opciones") { hasLabel("Español") }
        inspect("subtitulos")
        ui { it.dismiss() }
        open("/articulo")
        fun action(name: String) {
            eventually("control $name",4000) {
                ui { a -> a.overlay?.let { o -> allViews(o).find { it.contentDescription==name && it.isShown }?.performClick() }==true }
            }
        }
        fun read() {
            ui { it.menu() }
            click("Modo de lectura")
            eventually("cuerpo de lectura") { ui { it.reader?.list?.childCount?.let { n -> n>0 }==true } }
        }
        read()
        inspect("lector")
        action("Ajustar lectura")
        inspect("aspecto")
        click("Listo")
        action("Índice y enlaces")
        inspect("indice")
        click("seguir a pie")
        inspect("enlace")
        click("Cancelar")
        action("Cerrar panel")
        action("Buscar en el artículo")
        ui { it.input!!.setText("brújula") }
        eventually("coincidencias") { hasLabel("1 de 10") }
        inspect("buscarTexto")
        action("Cerrar búsqueda")
        action("Volver a la página")
        open("/articulo",true)
        read()
        inspect("lecturaPrivada")
        action("Ajustar lectura")
        inspect("aspectoPrivado")
        click("Listo")
        action("Buscar en el artículo")
        ui { it.input!!.setText("naranja") }
        eventually("coincidencia privada") { hasLabel("1 de 1") && hasLabel("Privada") }
        inspect("buscarPrivado")
        action("Cerrar búsqueda")
        action("Volver a la página")
        ui { it.visit(site+"/privada") }
        waitPage("/privada")
        ui { a ->
            assertTrue(a.address!!.contentDescription.contains("privada"))
            assertTrue(a.address!!.compoundDrawablesRelative.any { it is AddressTag })
            assertTrue((a.badge!!.parent as View).contentDescription.contains("privadas"))
            a.goHome()
        }
        inspect("privada")
        ui { it.copyText("http://ejemplo.invalid/") }
        assertTrue(hasLabel("fuera de la sesión privada"))
        click("Cancelar")
        ui { it.share("http://ejemplo.invalid/") }
        assertTrue(hasLabel("fuera de la sesión privada"))
        click("Cancelar")
        assertSilent()
    }
}
