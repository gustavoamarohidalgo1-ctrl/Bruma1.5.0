package app.bruma.browser

import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ShieldsTest : BrowserScenario() {
    @Test fun fourCombinationsAndCosmeticLimitsWithPackagedLists() {
        eventually("local engine") { Filters.loaded }
        val source = "https://example.org/"
        for (mask in 0..3) {
            val ads = mask and Protection.ADS != 0
            val tracking = mask and Protection.TRACKERS != 0
            Assert.assertEquals(if (ads) Hit.AD else null,Filters.match(
                source+"banner-publicidad-prueba.jpg",source,"image","GET",mask))
            Assert.assertEquals(if (tracking) Hit.TRACKER else null,Filters.match(
                "https://www.google-analytics.com/punto.js",source,"script","GET",mask))
            Assert.assertNull(Filters.match(source+"video.webm",source,"media","GET",mask))
            Assert.assertEquals(ads,RulesNative.selectors(source,"""[["ad-slot"],[]]""",mask)
                .orEmpty().contains("\".ad-slot\""))
        }
        val data = """[["ad-slot"],[]]"""
        listOf(49151,49152,49153,70000).forEach { length ->
            Assert.assertTrue(RulesNative.selectors(source,data.padEnd(length,' ')).orEmpty().contains(".ad-slot"))
        }
    }

    private fun clickSetting(name: String) = ui { a ->
        fun find(v: View): View? {
            if (v.contentDescription?.startsWith("$name,")==true) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        a.protection()
        Assert.assertTrue(requireNotNull(find(a.overlay!!)) { "Setting $name absent" }.performClick())
    }

    @Test fun realSiteControlsReloadIndependentlyAndLegacyKeepsTrackingBlocked() {
        requireSite()
        val host = "127.0.0.1"
        ui { a ->
            a.store.prefs.edit().putStringSet("allow",setOf(host)).apply()
            Assert.assertEquals(Protection.TRACKERS,a.store.policy(host))
            a.visit("$local/es-anuncio")
        }
        waitPage("/es-anuncio")
        Assert.assertEquals(0L,ui { it.current.count })
        for ((label,policy) in listOf("Bloquear anuncios" to 3,"Bloquear rastreadores" to 1,
            "Bloquear anuncios" to 0,"Bloquear rastreadores" to 2)) {
            clickSetting(label)
            eventually("reloading $label") { ui { !it.current.pending && it.current.progress==100 } }
            waitPage("/es-anuncio")
            Assert.assertEquals(policy,ui { it.store.policy(host) })
            val hits = ui { it.current.pageCounts.copy() }
            Assert.assertEquals(if (policy and 1 == 1) 1L else 0L,hits.ads)
            Assert.assertEquals(0L,hits.trackers)
        }
        tap(current(),"pop")
        eventually("automatic window still blocked") { ui { it.current.popups==1L } }
        Assert.assertEquals(1,ui { it.tabs.size })
        assertSilent()
    }

    @Test fun lateMutationsAndLargeDomSurviveRouteChanges() {
        requireSite()
        ui { it.visit("http://10.0.2.2:18766/late") }
        waitPage("/late")
        val web = current()
        fun hidden(id:String) = eval(web,"getComputedStyle(document.getElementById('$id')).display==='none'")=="true"
        eventually("initial hiding") { hidden("advert") }
        val count = ui { it.current.count }
        eval(web,"""(() => {
           const fragment=document.createDocumentFragment();
           for(let i=0;i<5200;i++){
             const d=document.createElement('div');
             if(i<840)d.className='item'+i+'x'.repeat(70);
             fragment.append(d);
           }
           const tail=document.createElement('div'); tail.id='tail'; tail.className='ads-box';
           fragment.append(tail); document.body.append(fragment);
           const late=document.createElement('div'); late.id='late'; document.body.append(late);
        })()""")
        eventually("ad after 5200 nodes and 60 KB of tokens",25000) { hidden("tail") }
        Assert.assertFalse(hidden("late"))
        ui { it.goHome() }
        SystemClock.sleep(350)
        ui { it.navigateBack() }
        waitPage("/late")
        eventually("preserved rules after returning home") { hidden("tail") && hidden("advert") }
        SystemClock.sleep(3800)
        eval(web,"document.getElementById('late').className='ad-wrapper'")
        eventually("a class changed after the initial scan") { hidden("late") }
        eval(web,"document.getElementById('bruma-estilos-locales').remove()")
        eventually("replaced stylesheet") { hidden("advert") && hidden("tail") }
        eval(web,"history.pushState(null,'','/ruta');document.getElementById('late').className='';document.getElementById('late').id='google_ads_frame'")
        eventually("single page app new ID") { hidden("google_ads_frame") && ui { it.current.url.endsWith("/ruta") } }
        Assert.assertFalse(hidden("v"))
        Assert.assertEquals(count,ui { it.current.count })
        clickSetting("Bloquear anuncios")
        eventually("route reload",15000) { ui { !it.current.pending } }
        waitPage("/ruta")
        Assert.assertFalse(hidden("advert"))
        assertSilent()
    }

    @Test fun workerIsCountedOnceAndNotAttributedToOpenTab() {
        requireSite()
        ui { it.visit("$local/probe-worker") }
        waitPage("/probe-worker")
        val before = ui { Statistics.normal.copy() }
        val page = ui { it.current.pageCounts.copy() }
        eval(current(),"""(() => {
          navigator.serviceWorker.onmessage = e => { window.result=e.data; };
          navigator.serviceWorker.register('/service.js').then(()=>navigator.serviceWorker.ready)
             .then(r=>r.active.postMessage('test')).catch(e=>window.result=String(e));
        })()""")
        eventually("background filter response",18000) { eval(current(),"window.result")!="null" }
        Assert.assertEquals("\"status:204\"",eval(current(),"window.result"))
        eventually("worker count") { ui { Statistics.normal.workers>before.workers } }
        ui { a ->
            val now=Statistics.normal.copy()
            Assert.assertEquals(before.requests+1,now.requests)
            Assert.assertEquals(before.backgroundAds+1,now.backgroundAds)
            Assert.assertEquals(before.workers+1,now.workers)
            Assert.assertEquals(page,a.current.pageCounts)
            Statistics.flush()
            Assert.assertEquals(now.backgroundAds,a.store.prefs.getLong("workerAd",-1))
        }
        eval(current(),"navigator.serviceWorker.getRegistration().then(r=>r.unregister())")
    }

    private fun refresh(sources:List<FilterList>, fetch:((FilterList)->ByteArray)?): RefreshResult {
        val result=AtomicReference<RefreshResult>()
        val signal=CountDownLatch(1)
        val callback:(RefreshResult)->Unit={ result.set(it); signal.countDown() }
        ui {
            if (fetch==null) Filters.refresh(sources,done=callback)
            else Filters.refresh(sources,fetch,callback)
        }
        Assert.assertTrue(signal.await(160,TimeUnit.SECONDS))
        return result.get()
    }

    @Test fun oneBrokenPublisherNeverInvalidatesHealthySiblings() {
        eventually("local filters") { Filters.initialized && !Filters.updating }
        val spanish = FilterList.SPANISH
        val privacy = FilterList.PRIVACY
        val untouched = Filters.status(FilterList.EASY)
        val first = Filters.status(spanish)!!
        fun sameVersion(source:FilterList):ByteArray {
            val version = Filters.status(source)!!.version
            val list = test.context.assets.open(source.key+".txt").bufferedReader().use { it.readText() }
            return list.replaceFirst(Regex("! Version: [0-9]+"),"! Version: $version").toByteArray()
        }
        val response=refresh(listOf(spanish,privacy,spanish)) {
            if (it==spanish) "truncated".toByteArray() else sameVersion(it)
        }
        Assert.assertEquals(setOf(spanish),response.failed)
        Assert.assertEquals(setOf(privacy),response.succeeded)
        Assert.assertEquals(first.version,Filters.status(spanish)!!.version)
        Assert.assertEquals(first.checked,Filters.status(spanish)!!.checked)
        Assert.assertTrue(Filters.status(spanish)!!.failed)
        Assert.assertEquals(untouched,Filters.status(FilterList.EASY))
        Assert.assertEquals(Hit.AD,Filters.match("$local/banner-publicidad-prueba.jpg",local,"image","GET",3))
        val repair=refresh(listOf(spanish),::sameVersion)
        Assert.assertEquals(setOf(spanish),repair.succeeded)
        Assert.assertFalse(Filters.status(spanish)!!.failed)
        Assert.assertEquals(untouched,Filters.status(FilterList.EASY))
    }

    @Test fun automaticAndScriptedWindowsNeverReceiveATransport() {
        requireSite()
        ui { it.visit("$local/no-emergentes") }
        waitPage("/no-emergentes")
        val web = current()
        Assert.assertFalse(ui { web.settings.javaScriptCanOpenWindowsAutomatically })
        eval(web,"for(let n=0;n<8;n++) window.open('/popup-'+n,'_blank')")
        SystemClock.sleep(320)
        Assert.assertEquals(1,ui { it.tabs.size })
        repeat(2) {
            val previous = ui { it.current.popups }
            tap(web,"pop")
            eventually("script popup blocked") { ui { it.current.popups==previous+1 } }
        }
        ui { a ->
            val message = android.os.Message.obtain()
            val transport = web.WebViewTransport()
            message.obj=transport
            a.protection()
            val old=a.current.popups
            Assert.assertFalse(web.webChromeClient!!.onCreateWindow(web,false,true,message))
            Assert.assertNull(transport.webView)
            Assert.assertEquals(old+1,a.current.popups)
            message.recycle()
            a.dismiss()
        }
        Assert.assertEquals(1,ui { it.tabs.size })
        waitPage("/no-emergentes")
    }

    @Test fun stalledListDoesNotBlockAnotherDownloadOrDuplicateRequests() {
        eventually("ready for updates") { Filters.initialized && !Filters.updating }
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(2)
        val count = java.util.concurrent.atomic.AtomicInteger()
        val failures = java.util.concurrent.atomic.AtomicInteger()
        val spanish = FilterList.SPANISH
        fun data(source: FilterList): ByteArray {
            val version = Filters.status(source)!!.version
            val text = test.context.assets.open(source.key+".txt").bufferedReader().use { it.readText() }
            return text.replaceFirst(Regex("! Version: [0-9]+"),"! Version: $version").toByteArray()
        }
        try {
            ui {
                repeat(2) {
                    Filters.refresh(listOf(spanish),{ requested ->
                        count.incrementAndGet()
                        started.countDown()
                        check(release.await(12,TimeUnit.SECONDS))
                        data(requested)
                    }) { result ->
                        if (spanish !in result.succeeded) failures.incrementAndGet()
                        finished.countDown()
                    }
                }
            }
            Assert.assertTrue(started.await(5,TimeUnit.SECONDS))
            val privacy=refresh(listOf(FilterList.PRIVACY),::data)
            Assert.assertEquals(setOf(FilterList.PRIVACY),privacy.succeeded)
            Assert.assertTrue(ui { Filters.updating(spanish) })
            Assert.assertEquals(1,count.get())
        } finally { release.countDown() }
        Assert.assertTrue(finished.await(8,TimeUnit.SECONDS))
        Assert.assertEquals(0,failures.get())
    }

    @Diagnostic @Test fun livePublisherCheck() {
        Assume.assumeTrue(arg.getString("live")=="true")
        eventually("filters initialized") { Filters.initialized }
        val outcome = refresh(FilterList.entries,null)
        FilterList.entries.forEach {
            Log.i("BrumaCheck","LIST ${it.key} ${Filters.status(it)}")
        }
        Assert.assertTrue("Unable to fetch ${outcome.failed}",outcome.failed.isEmpty())
    }
}
