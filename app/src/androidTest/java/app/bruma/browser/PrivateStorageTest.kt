package app.bruma.browser

import android.os.Build
import android.util.Log
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.junit.Assert
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

/** Inspect the closed synthetic profile itself, not just its replacement.
 * This diagnostic is compiled into the test package only. It never opens a
 * pre-existing profile or uses a profile name obtained from outside this test. */
@RunWith(AndroidJUnit4::class)
class PrivateStorageTest : BrowserScenario() {
    private fun inventory(web: WebView): String {
        eval(web,"""(() => {
            window.storageAudit = null;
            Promise.all([
                document.cookie.split('; ').includes('bruma_marker=privada'),
                localStorage.getItem('marca') === 'privada',
                indexedDB.databases().then(d => d.some(db => db.name==='bruma_aislada')),
                caches.has('bruma_aislada'),
                navigator.serviceWorker.getRegistrations().then(all => all.length>0)
            ]).then(state => window.storageAudit = state)
              .catch(error => window.storageAudit = String(error));
        })()""")
        eventually("all storage APIs settled") { eval(web,"window.storageAudit !== null") == "true" }
        return eval(web,"window.storageAudit")
    }

    @Test fun wipesTwoOriginsWithOnlyWorkersOrCacheAndRestoresTheNetworkSettings() {
        requireSite()
        Assume.assumeTrue(Build.HARDWARE=="ranchu")
        val other = "http://localhost:18766"
        fun load(host: String, suffix: String) {
            ui { it.visit(host+suffix) }
            waitPage(suffix)
            Assert.assertEquals("\""+host+"\"",eval(current(),"window.origin"))
        }
        val networkBefore=ui { ServiceWorkerController.getInstance().serviceWorkerWebSettings.blockNetworkLoads }
        load(local,"/only-worker")
        eval(current(),"""navigator.serviceWorker.register('/service.js').then(()=>navigator.serviceWorker.ready)
            .then(()=>window.readyForWipe=true);true""")
        eventually("service worker only") { eval(current(),"window.readyForWipe===true")=="true" }
        load(other,"/only-cache")
        eval(current(),"""caches.open('cache_only').then(c=>c.put('/seed',new Response('check')))
            .then(()=>window.readyForWipe=true);true""")
        eventually("cache only") { eval(current(),"window.readyForWipe===true")=="true" }
        ui { it.eraseAll() }
        eventually("cleanup of both origins",35000) { ui { !it.wiping } }
        ui {
            Assert.assertNull(it.overlay)
            Assert.assertEquals(networkBefore,ServiceWorkerController.getInstance().serviceWorkerWebSettings.blockNetworkLoads)
        }
        load(local,"/check-worker")
        eval(current(),"navigator.serviceWorker.getRegistrations().then(s=>window.remaining=s.length);true")
        eventually("worker count") { eval(current(),"typeof window.remaining==='number'")=="true" }
        val workers=eval(current(),"window.remaining")
        load(other,"/check-cache")
        eval(current(),"caches.keys().then(s=>window.remaining=s.length);true")
        eventually("cache count") { eval(current(),"typeof window.remaining==='number'")=="true" }
        val caches=eval(current(),"window.remaining")
        Log.i("BrumaCheck","MULTI workers=$workers caches=$caches networkRestored=true")
        Assert.assertEquals("0",workers)
        Assert.assertEquals("0",caches)
        assertSilent()
    }

    @Test fun retiredProfileHasNoCookiesLocalStorageDatabasesCachesOrWorkers() {
        requireSite()
        Assume.assumeTrue(Build.HARDWARE=="ranchu")
        ui { it.visit("$local/public-marker") }
        waitPage("/public-marker")
        eval(current(),"document.cookie='bruma_marker=normal; path=/';localStorage.marca='normal'")
        ui { it.newTab(true,"$local/private-marker") }
        waitPage("/private-marker")
        val id = ui { it.profiles.session()!! }
        Assert.assertTrue(id.startsWith(PrivateCleanup.PREFIX))
        Assert.assertEquals(id,ui { WebViewCompat.getProfile(it.current.view!!).name })
        val web = current()
        eval(web,"""(() => {
            document.cookie='bruma_marker=privada; path=/; max-age=1200';
            localStorage.marca='privada';
            indexedDB.open('bruma_aislada',1).onsuccess = event => {
                event.target.result.close(); window.dbDone=true;
            };
            caches.open('bruma_aislada').then(c => c.put('/dato',new Response('prueba')))
              .then(() => window.cacheDone=true);
            navigator.serviceWorker.register('/service.js').then(() => navigator.serviceWorker.ready)
              .then(() => window.workerDone=true);
        })()""")
        eventually("private database, cache and worker seeded") {
            eval(web,"!!(window.dbDone && window.cacheDone && window.workerDone)")=="true"
        }
        val before=inventory(web)
        Assert.assertEquals("[true,true,true,true,true]",before)
        ui { it.closeTab(it.current) }
        eventually("retired session cleared",35000) { ui { PrivateCleanup.waiting==0 } }
        val confirmed = ui { PrivateCleanup.cleared }
        val retained = ui { id in ProfileStore.getInstance().allProfileNames }
        val modern = WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)
        if (!confirmed && retained) {
            // Inspect only our synthetic profile. Check eventual completion
            // without weakening the assertion on the original callback below.
            repeat(3) { sample ->
                android.os.SystemClock.sleep(400L*(sample+1))
                ui {
                    val profile = checkNotNull(ProfileStore.getInstance().getProfile(id))
                    profile.webStorage.getOrigins { origins ->
                        Log.i("BrumaCheck","PENDING pass=$sample origins=${origins?.size} cookies=${profile.cookieManager.hasCookies()}")
                    }
                }
            }
        }
        val after = if (!retained) "unregistered" else {
            // Only an already registered and synchronously checked test profile can be probed.
            val audit = ui { a ->
                Assert.assertTrue(id in ProfileStore.getInstance().allProfileNames)
                checkNotNull(Silence.create(a,id)).apply {
                    Assert.assertEquals(id,WebViewCompat.getProfile(this).name)
                    Assert.assertTrue(WebViewCompat.isAudioMuted(this))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, r: WebResourceRequest) =
                            if (r.url.scheme=="http" && r.url.host=="127.0.0.1" && r.url.port==18766)
                                null else Filters.blockedResponse()
                    }
                    a.root.layer(this)
                    loadUrl("$local/frame")
                }
            }
            try {
                eventually("controlled document in retained private profile") {
                    ui { audit.progress==100 && audit.url=="$local/frame" } &&
                        eval(audit,"location.origin")=="\"$local\"" &&
                        eval(audit,"!!document.querySelector('audio')")=="true"
                }
                inventory(audit).also {
                    Log.i("BrumaCheck","STORAGE deleteBrowsingData=$modern callback=$confirmed remaining=$it")
                    Assert.assertEquals("[false,false,false,false,false]",it)
                }
            } finally {
                ui { a -> a.root.removeView(audit); audit.destroy() }
            }
        }
        waitPage("/public-marker")
        Assert.assertEquals("true",eval(current(),"document.cookie.includes('bruma_marker=normal') && localStorage.marca==='normal'"))
        eval(current(),"document.cookie='bruma_marker=; path=/; max-age=0';localStorage.removeItem('marca')")
        Log.i("BrumaCheck","PRIVATE cookie_localStorage_indexedDB_cache_worker=$before after=$after normalPreserved=true")
        Assert.assertTrue("Provider did not confirm the original cleanup",confirmed)
    }
}
