package app.bruma.browser

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.junit.*
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ReliabilityTest : BrowserScenario() {
    private fun entries(section: Library.Section): List<Entry> {
        val done = CountDownLatch(1)
        val rows = AtomicReference<List<Entry>>()
        ui { it.library.read(section) { result -> rows.set(result); done.countDown() } }
        Assert.assertTrue(done.await(5,TimeUnit.SECONDS))
        return rows.get()
    }

    @Test fun verifyMuteDetectsAndRepairsALostFlag() {
        requireSite()
        ui { it.visit("$local/probe") }
        waitPage("/probe")
        // A fault is injected solely into an idle test document, never in the installed application.
        ui { a ->
            val web = a.current.view!!
            val before = a.current.restoredMute
            WebViewCompat.setAudioMuted(web,false)
            Assert.assertFalse(WebViewCompat.isAudioMuted(web))
            Assert.assertTrue(a.verifySilence())
            Assert.assertEquals(before+1,a.current.restoredMute)
            Assert.assertTrue(WebViewCompat.isAudioMuted(web))
            a.silenceSheet()
            Assert.assertTrue(labels(a.overlay).any { "Correcciones detectadas" in it })
        }
        assertSilent()
        ui { a ->
            a.engine.destroy(a.current)
            a.current.error=PageError.SILENCE
            a.silenceSheet()
            Assert.assertFalse(a.verifySilence())
            Assert.assertTrue(labels(a.overlay).contains("Carga detenida"))
        }
    }

    @Test fun watchdogCoversBackgroundTabsWhileVisible() {
        requireSite()
        ui { it.visit("$local/silent") }
        waitPage("/silent")
        ui { it.newTab(false,"$local/other") }
        waitPage("/other")
        val before = ui { a ->
            val hidden = a.tabs.first()
            WebViewCompat.setAudioMuted(hidden.view!!,false)
            hidden.restoredMute
        }
        eventually("periodic audit of a stopped tab",5500) {
            ui { it.tabs.first().restoredMute > before }
        }
        assertSilent()
    }

    @Test fun homeAndDesktopSurviveRecreationAndDraftSurvivesRotation() {
        requireSite()
        ui { it.visit("$local/home-restore") }
        waitPage("/home-restore")
        ui { it.engine.setDesktop(it.current) }
        eventually("desktop reload") { ui { a -> !a.current.pending && a.current.desktop } }
        ui { it.goHome(); it.store.restore=true; it.saveTabs() }
        scene.recreate()
        ui { a ->
            Assert.assertTrue(a.current.home && a.current.desktop)
            Assert.assertEquals("$local/home-restore",a.current.url)
            Assert.assertNull(a.current.view)
            a.openSearch()
            val draft = "site:edu.pe álgebra para niños"
            a.input!!.setText(draft)
            a.onConfigurationChanged(Configuration(a.resources.configuration))
            Assert.assertEquals(draft,a.input!!.text.toString())
            a.navigateBack()
            Assert.assertTrue(a.current.home)
            a.navigateBack()
        }
        waitPage("/home-restore")
        Assert.assertTrue(ui { it.current.view!!.settings.userAgentString.contains("X11") })
        ui { it.goHome(); it.visit("$local/despues") }
        waitPage("/despues")
        Assert.assertFalse(ui { it.current.paused })
    }

    @Test fun cancellingSlowNavigationNeverSavesUncommittedDestination() {
        requireSite()
        ui { it.visit("$local/estable") }
        waitPage("/estable")
        ui { a -> a.store.restore=true; a.visit("$local/lento") }
        eventually("slow load started") { ui { it.current.pending && it.current.url.endsWith("/lento") } }
        SystemClock.sleep(440)
        ui { a ->
            a.saveTabs()
            Assert.assertTrue(a.store.loadSession().single().url.endsWith("/estable"))
            a.navigateBack()
        }
        SystemClock.sleep(4200)
        ui { a ->
            a.saveTabs()
            Assert.assertTrue(a.current.url.endsWith("/estable"))
            Assert.assertEquals(a.current.url,a.current.view?.url)
            Assert.assertEquals(a.current.url,a.store.loadSession().single().url)
            Assert.assertFalse(a.current.pending)
            Assert.assertNull(a.current.error)
        }
        Assert.assertTrue(entries(Library.Section.HISTORY).none { it.url.endsWith("/lento") })
        assertSilent()
        ui { a -> a.newTab(false,"$local/lento"); a.engine.stop(a.current) }
        Assert.assertTrue(ui { it.current.home && it.current.url.isEmpty() })
    }

    @Test fun coldAndWarmExternalLinksAtTabLimitDoNotDiscardAnything() {
        requireSite()
        val db = ui { it.store }
        scene.close()
        val tabs = List(48) { Entry("$local/tab-$it","Sitio $it") }
        db.restore=true
        db.saveSession(tabs,17)
        val intent = Intent(Intent.ACTION_VIEW,Uri.parse("$local/entrante"),app,BrowserActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // ActivityScenario adds FLAG_ACTIVITY_CLEAR_TASK to its argument.
        scene = ActivityScenario.launch(Intent(intent))
        waitPage("/tab-17")
        repeat(2) {
            eventually("explicit replacement prompt") { ui { "48 pestañas abiertas" in labels(it.overlay) } }
            ui { a ->
                Assert.assertEquals(tabs.map { it.url },a.tabs.map { it.url })
                a.navigateBack()
                Assert.assertNull(a.overlay)
                Assert.assertEquals(48,a.tabs.size)
                Assert.assertTrue(a.current.url.endsWith("/tab-17"))
            }
            if (it==0) app.startActivity(intent)
        }
        ui { a -> a.closeTab(a.tabs.last()) }
        app.startActivity(intent)
        waitPage("/entrante")
        Assert.assertEquals(48,ui { it.tabs.size })
        scene.recreate()
        waitPage("/entrante")
        Assert.assertEquals(48,ui { it.tabs.size })
        app.startActivity(Intent(intent).setData(Uri.parse("$local/reemplazo")))
        eventually("replacement prompt") { ui { it.overlay!=null } }
        ui { a ->
            fun replace(v:android.view.View):Boolean {
                if (v is android.widget.TextView && v.text.toString()=="Cerrar la actual y abrir")
                    return v.performClick()
                if (v is android.view.ViewGroup)
                    for (i in 0 until v.childCount) if (replace(v.getChildAt(i))) return true
                return false
            }
            Assert.assertTrue(replace(a.overlay!!))
        }
        waitPage("/reemplazo")
        Assert.assertEquals(48,ui { it.tabs.size })
        Assert.assertEquals(tabs.take(47).map { it.url },ui { a -> a.tabs.take(47).map { it.url } })
    }

    @Test fun disabledHistoryDoesNotOfferOldSuggestionsOrSaveNewVisits() {
        requireSite()
        ui { it.visit("$local/antigua") }
        waitPage("/antigua")
        Assert.assertTrue(entries(Library.Section.HISTORY).any { it.url.endsWith("/antigua") })
        ui {
            it.store.remember=false
            it.visit("$local/no-historial")
        }
        waitPage("/no-historial")
        val history = entries(Library.Section.HISTORY)
        Assert.assertTrue(history.none { it.url.endsWith("/no-historial") })
        ui { it.goHome(); it.openSearch() }
        test.waitForIdleSync()
        ui { a ->
            Assert.assertFalse("Historial en este dispositivo" in labels(a.overlay))
            a.dismiss()
            a.store.restore=false
            a.saveTabs()
            Assert.assertFalse(a.store.prefs.contains("tabs"))
        }
        scene.recreate()
        Assert.assertTrue(ui { it.current.home && it.current.url.isEmpty() })
    }

    @Test fun rapidNavigationSupersedesSlowDocumentAndKeepsBackStack() {
        requireSite()
        ui { it.visit("$local/primero") }
        waitPage("/primero")
        ui { it.visit("$local/lento") }
        SystemClock.sleep(300)
        ui { it.visit("$local/definitivo") }
        waitPage("/definitivo")
        SystemClock.sleep(4050)
        waitPage("/definitivo")
        Assert.assertFalse(ui { it.current.pending })
        Assert.assertTrue(entries(Library.Section.HISTORY).none { it.url.endsWith("/lento") })
        ui { it.navigateBack() }
        waitPage("/primero")
        assertSilent()
    }

    @Test fun coldIntentReusesMatchingRestoredTabEvenWhenFull() {
        requireSite()
        val db=ui { it.store }
        scene.close()
        db.restore=true
        val list=List(48) { Entry("$local/py-$it","$it") }
        db.saveSession(list,17)
        val target="$local/py-17"
        val incoming=Intent(Intent.ACTION_VIEW,Uri.parse(target),app,BrowserActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        scene=ActivityScenario.launch(Intent(incoming))
        waitPage("/py-17")
        Assert.assertTrue(ui { a -> a.overlay==null && a.tabs.size==48 && a.tabs.count { it.url==target }==1 })
        ui { it.closeTab(it.tabs.last()) }
        app.startActivity(Intent(incoming).setData(Uri.parse("$local/nuevo-enlace")))
        waitPage("/nuevo-enlace")
        Assert.assertEquals(48,ui { it.tabs.size })
        scene.recreate()
        waitPage("/nuevo-enlace")
        Assert.assertNull(ui { it.overlay })
    }

    @Test fun neverRestoresTruncatedUrlsAndPreservesOldIndices() {
        val store = ui { it.store }
        store.restore=true
        val old = "$local/".padEnd(8192,'b')
        val data = JSONArray().put(JSONArray().put(old).put("recortada"))
            .put("fila mal formada")
            .put(JSONArray().put("data:text/plain,test").put("esquema"))
            .put(JSONArray().put("$local/ok").put("válida"))
        store.prefs.edit().putString("tabs",data.toString()).putInt("active",3).apply()
        Assert.assertEquals(listOf("","","","$local/ok"),store.loadSession().map { it.url })
        Assert.assertEquals(3,store.active)
        store.saveSession(listOf(Entry(old+"completa","título"),Entry("","")),0)
        Assert.assertEquals(old+"completa",store.loadSession().first().url)
    }

    @Test fun lastPrivateTabClearsSessionAndTracksProfileUntilDeletion() {
        requireSite()
        ui { it.visit("$local/public") }
        waitPage("/public")
        val normal = ui { Statistics.normal.copy() }
        ui { it.newTab(true,"$local/privada-a") }
        waitPage("/privada-a")
        val id = ui { a ->
            a.profiles.setPolicy("solo-privado.example",true,0)
            a.blocked(a.current,Hit.AD,"privado.example")
            a.blocked(a.current,Hit.TRACKER)
            a.blocked(a.current,Hit.POPUP)
            a.profiles.session()!!
        }
        eval(current(),"document.cookie='solo=privada; path=/';localStorage.secreto='abc'")
        ui { it.newTab(true,"$local/privada-b") }
        waitPage("/privada-b")
        Assert.assertEquals("\"abc\"",eval(current(),"localStorage.secreto"))
        Assert.assertEquals("true",eval(current(),"document.cookie.includes('solo=privada')"))
        ui { a ->
            a.closeTab(a.current)
            Assert.assertEquals(2L,a.profiles.privateCounts.requests)
            Assert.assertEquals(1L,a.profiles.privateCounts.popups)
            Assert.assertEquals(0,a.profiles.policy("solo-privado.example",true))
            a.closeTab(a.current)
            Assert.assertEquals(Counts(),a.profiles.privateCounts)
            Assert.assertEquals(Protection.ALL,a.profiles.policy("solo-privado.example",true))
            Statistics.flush()
            Assert.assertEquals(normal,Statistics.normal)
            Assert.assertFalse(a.store.prefs.all.toString().contains("solo-privado.example"))
        }
        eventually("private erase callback",35000) { ui { PrivateCleanup.waiting==0 } }
        ui {
            val registered = id in ProfileStore.getInstance().allProfileNames
            Log.i("BrumaCheck","CLOSED registered=$registered pending=${PrivateCleanup.remaining} verified=${PrivateCleanup.verified}")
            Assert.assertTrue(PrivateCleanup.cleared)
            if (registered) Assert.assertTrue(PrivateCleanup.remaining>0 && !PrivateCleanup.verified)
            else Assert.assertFalse(id in ProfileStore.getInstance().allProfileNames)
        }
        Assert.assertTrue(entries(Library.Section.HISTORY).none { "/privada-" in it.url })
        ui { it.newTab(true,"$local/privada-c") }
        waitPage("/privada-c")
        Assert.assertNotEquals(id,ui { it.profiles.session() })
        Assert.assertEquals("null",eval(current(),"localStorage.getItem('secreto')"))
        Assert.assertEquals("false",eval(current(),"document.cookie.includes('solo=privada')"))
    }

    @Test fun confirmedWipeRemovesCookiesStorageHistoryAndRestoredTabs() {
        requireSite()
        ui { it.store.restore=true; it.visit("$local/limpiar") }
        waitPage("/limpiar")
        val web = current()
        eval(web,"""(() => {
           document.cookie='prueba=guardada; path=/';
           localStorage.setItem('bruma','guardada');
           indexedDB.open('bruma_prueba',1).onsuccess=e=>{e.target.result.close();window.dbReady=true};
           caches.open('bruma_temporal').then(c=>c.put('/dato',new Response('temporal'))).then(()=>window.cacheReady=true);
           navigator.serviceWorker.register('/service.js').then(()=>navigator.serviceWorker.ready).then(()=>window.swReady=true);
        })()""")
        eventually("database, cache and worker created") {
            eval(web,"window.dbReady && window.cacheReady && window.swReady")=="true"
        }
        Assert.assertEquals("true",eval(web,"document.cookie.includes('prueba=guardada')"))
        ui { a ->
            a.store.setPolicy("example.invalid",0)
            a.library.put(Library.Section.MARKS,Entry("$local/guardar","Favorito"))
            a.saveTabs()
            Assert.assertTrue(a.store.loadSession().isNotEmpty())
        }
        Assert.assertTrue(entries(Library.Section.HISTORY).any { it.url.endsWith("/limpiar") })
        ui { a ->
            a.eraseAll()
            Assert.assertTrue(a.wiping)
            a.visit("$local/no-cargar")
            Assert.assertTrue(a.current.home && a.tabs.size==1)
        }
        eventually("verified erasure",35000) { ui { !it.wiping } }
        ui { a ->
            Assert.assertNull(a.overlay)
            Assert.assertFalse(CookieManager.getInstance().hasCookies())
            Assert.assertTrue(a.store.loadSession().all { it.home && it.url.isEmpty() })
            Assert.assertTrue(a.store.exceptions().isEmpty())
        }
        Assert.assertTrue(entries(Library.Section.HISTORY).isEmpty())
        Assert.assertTrue(entries(Library.Section.MARKS).any { it.url.endsWith("/guardar") })
        ui { it.visit("$local/limpio") }
        waitPage("/limpio")
        Assert.assertEquals("null",eval(current(),"localStorage.getItem('bruma')"))
        Assert.assertEquals("false",eval(current(),"document.cookie.includes('prueba=guardada')"))
        eval(current(),"""(() => {
            indexedDB.databases().then(d=>window.noDB=d.every(db=>db.name!=='bruma_prueba'));
            caches.keys().then(keys=>window.noCache=!keys.includes('bruma_temporal'));
            navigator.serviceWorker.getRegistrations().then(l=>window.noWorker=l.length===0);
        })()""")
        eventually("all three APIs replied") {
            eval(current(),"[window.noDB,window.noCache,window.noWorker].every(x=>typeof x==='boolean')")=="true"
        }
        val outcomes = eval(current(),"[window.noDB,window.noCache,window.noWorker]")
        val supported = WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)
        Log.i("BrumaCheck","WIPE deleteBrowsingData=$supported indexedDB_cache_worker=$outcomes")
        Assert.assertEquals("[true,true,true]",outcomes)
    }
}
