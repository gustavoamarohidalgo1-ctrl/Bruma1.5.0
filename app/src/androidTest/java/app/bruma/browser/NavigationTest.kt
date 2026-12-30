package app.bruma.browser

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.WebViewFeature
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class NavigationTest : PageScenario() {
    @Test fun downloadsAndEmptyResponsesPreserveTheLivePage() {
        val web=open("/estable")
        val native=ui { WebViewFeature.isFeatureSupported(WebViewFeature.NAVIGATION_LISTENER) }
        val old=ui { a ->
            a.store.restore=true
            a.blocked(a.current,Hit.AD,"ejemplo.invalid")
            a.current.navigation.page.stats
        }
        eval(web,"window.muestra=4321")
        for (path in listOf("vacio","archivo","sin-documento","fichero","redir204","redirfile")) {
            val file=path in setOf("archivo","fichero","redirfile")
            if (path=="vacio" || path=="archivo") tap(web,path) else ui { it.visit("$site/$path") }
            if (file) {
                eventually("diálogo $path") { hasLabel("Descargar archivo") }
                click("Cancelar")
            }
            if (!file && !native) {
                eventually("proveedor sin observador conserva salida $path") {
                    ui { it.current.pending && it.current.progress==100 && it.refresh?.contentDescription=="Detener carga" }
                }
                if (path=="vacio") ui { it.navigateBack() }
                else {
                    ui { it.menu() }
                    click("Detener y volver")
                }
            }
            eventually("página anterior $path") { ui { it.current.guardConfirmed && it.current.url=="$site/estable" } }
            assertSame(web,current())
            assertEquals("true",eval(web,"window.muestra===4321"))
            assertSilent()
            ui { a ->
                val t=a.current
                assertSame(old,t.navigation.page.stats)
                assertEquals(1L,t.count)
                assertEquals(1,t.rejectedHosts["ejemplo.invalid"])
                assertEquals(t.url,t.source)
                a.saveTabs()
                assertEquals(t.url,a.store.loadSession().single().url)
                a.menu()
                val options=labels(a.overlay)
                for (name in listOf("Guardar en favoritos","Buscar en la página","Compartir enlace",
                        "Versión para ordenador","Subtítulos del vídeo")) assertTrue("$path · $name",name in options)
                a.dismiss()
            }
        }
        Log.i("BrumaCheck","NAV observer=$native kept=6 actions=5 retained=true")
    }

    @Test fun firstExternalFileDoesNotBecomeRestorableOrReopenAfterCancel() {
        requireSite()
        val store=ui { it.store }
        scene.close()
        store.restore=false
        store.restore=true
        val link=Intent(Intent.ACTION_VIEW,Uri.parse("$site/fichero"),app,BrowserActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        scene=ActivityScenario.launch(link)
        eventually("descarga externa") { hasLabel("Descargar archivo") }
        click("Cancelar")
        ui { a ->
            assertTrue(a.current.home && !a.current.pending && a.current.url.isBlank())
            a.saveTabs()
            assertTrue(a.store.loadSession().all { it.home && it.url.isBlank() })
        }
        scene.recreate()
        SystemClock.sleep(550)
        ui { a -> assertTrue(a.current.home && a.current.view==null && a.overlay==null) }
    }

    @Test fun previousDocumentKeepsItsPolicyWhileAnotherOriginLoads() {
        for (allow in listOf(false,true)) {
            val from=if (allow) Protection.TRACKERS else Protection.ALL
            val to=if (allow) Protection.ALL else Protection.TRACKERS
            ui {
                it.store.setPolicy("127.0.0.1",from)
                it.store.setPolicy("localhost",to)
            }
            val web=open("/estable")
            val fetch="fetch('/banner-publicidad-prueba.jpg',{cache:'no-store'}).then(r=>window.estado=r.status).catch(e=>window.estado=-1)"
            fun status():String {
                eventually("respuesta de imagen") { eval(web,"window.estado")!="0" }
                return eval(web,"window.estado")
            }
            eval(web,"window.estado=0;$fetch;true")
            val before=status()
            assertEquals(if (allow) "200" else "204",before)
            eval(web,"window.estado=0;setTimeout(()=>{$fetch},550);true")
            ui { it.visit("http://localhost:18767/lenta") }
            assertEquals(before,status())
            ui { a ->
                assertTrue(a.current.pending)
                assertEquals("127.0.0.1",Urls.host(a.current.source))
                assertEquals(if (allow) 0L else 2L,a.current.count)
            }
            waitPage("/lenta")
            assertEquals(0L,ui { it.current.count })
            eval(web,"window.estado=0;$fetch;true")
            assertEquals(if (allow) "204" else "200",status())
            assertEquals(if (allow) 1L else 0L,ui { it.current.count })
            assertSilent()
        }
    }

    @Test fun delayedFinishHistoryRedirectAndHashKeepTheirOwnState() {
        val web=open("/estable")
        ui { it.visit("$site/lenta") }
        SystemClock.sleep(320)
        ui { it.visit("$site/redir") }
        waitPage("/estable")
        eventually("redirección confirmada") { ui { it.current.guardConfirmed } }
        val stats=ui { a ->
            a.blocked(a.current,Hit.AD,"ejemplo.invalid")
            a.current.navigation.page.stats
        }
        eval(web,"location.hash='pie'")
        eventually("fragmento") { ui { it.current.guardConfirmed && it.current.url.endsWith("#pie") } }
        SystemClock.sleep(3000)
        ui {
            assertSame(stats,it.current.navigation.page.stats)
            assertEquals(1L,it.current.count)
            assertEquals(it.current.url,web.url)
            assertTrue(it.current.url.endsWith("/estable#pie"))
            it.engine.reload(it.current)
        }
        eventually("recarga con identidad nueva") { ui { it.current.guardConfirmed && it.current.navigation.page.stats!==stats } }
        assertEquals(0L,ui { it.current.count })
        assertSilent()
    }

    @Test fun firstVisitAndSameUrlCancelNeverStoreTheAttempt() {
        requireSite()
        ui { a ->
            a.store.restore=true
            a.visit("$site/lenta")
            a.saveTabs()
            assertTrue(a.store.loadSession().single().url.isBlank())
            a.navigateBack()
            assertTrue(a.current.home && a.current.view==null)
        }
        val web=open("/estable")
        ui { a ->
            val t=a.current
            a.visit(t.url)
            assertTrue(t.pending)
            a.navigateBack()
            assertFalse(t.pending || t.home)
        }
        eventually("misma dirección") { ui { it.current.guardConfirmed } }
        assertSame(web,current())
        assertSilent()
    }

    private fun history(prefix: String): List<Entry> {
        val result=mutableListOf<Entry>()
        val latch=CountDownLatch(1)
        ui { a -> a.library.read(Library.Section.HISTORY,prefix) { result.addAll(it); latch.countDown() } }
        assertTrue(latch.await(5,TimeUnit.SECONDS))
        return result
    }

    @Test fun earlyReplaceStateFinishesTheActualDocument() {
        requireSite()
        ui { it.visit("$site/temprana") }
        eventually("primera dirección visible",5000) { ui { it.current.view?.url=="$site/ruta-inicial" } }
        eventually("ruta inicial protegida",4000) { ui { it.current.guardConfirmed && it.current.visited==it.current.view?.url } }
        ui { a ->
            assertEquals("$site/ruta-inicial",a.current.source)
            assertEquals(a.current.view!!.url,a.current.record().url)
        }
        assertSilent()
    }

    @Test fun historyOnlyRecordsStablePathsOfNormalPages() {
        val key="/spa-${SystemClock.elapsedRealtime()}"
        val web=open("/estable")
        val stats=ui { it.current.navigation.page.stats }
        eval(web,"history.pushState(null,'','$key-paso')")
        eventually("ruta transitoria") { ui { it.current.url.endsWith("$key-paso") } }
        eval(web,"history.replaceState(null,'','$key-fin');document.title='La última página'")
        eventually("ruta final") { ui { it.current.url.endsWith("$key-fin") } }
        eventually("una visita a la ruta estable",3500) { history(key).any { it.url.endsWith("$key-fin") } }
        assertEquals("La última página",history(key).single().title)
        eval(web,"history.pushState(null,'','$key-fin?avance=2#fin')")
        eventually("estado de lectura") { ui { it.current.url.endsWith("avance=2#fin") } }
        SystemClock.sleep(700)
        assertEquals("$site$key-fin",history(key).single().url)
        ui { a ->
            assertSame(stats,a.current.navigation.page.stats)
            assertEquals(a.current.url,web.url)
            assertTrue(a.current.guardConfirmed)
            a.store.remember=false
        }
        eval(web,"history.pushState(null,'','$key-olvidar')")
        eventually("sin historial") { ui { it.current.url.endsWith("-olvidar") } }
        ui { it.store.remember=true }
        SystemClock.sleep(700)
        val secure=open("/estable",true)
        eval(secure,"history.pushState(null,'','$key-privado')")
        eventually("ruta privada") { ui { it.current.url.endsWith("-privado") } }
        SystemClock.sleep(700)
        assertEquals("$site$key-fin",history(key).single().url)
        assertSilent()
    }

    @Test fun connectionFailureIsNotAnEndlessDocumentCheck() {
        requireSite()
        ui { it.visit("http://127.0.0.1:18891/error") }
        eventually("fallo local") { ui { it.current.error==PageError.CONNECTION } }
        ui { a ->
            a.silenceSheet()
            assertTrue("No se pudo abrir la página" in labels(a.overlay))
            assertTrue("Sin página" in labels(a.overlay))
            assertTrue("Reintentar" in labels(a.overlay))
            a.dismiss()
            a.newTab(false,"$site/estable")
        }
        waitPage("/estable")
        eventually("página sana") { ui { it.current.guardConfirmed } }
        ui { a ->
            a.silenceSheet()
            val text=labels(a.overlay)
            assertTrue("Página en silencio" in text)
            assertTrue("2 de 2" in text)
            assertTrue("1 de 1" in text)
            assertTrue(text.any { "Con error (1)" in it })
            a.dismiss()
        }
    }
}
