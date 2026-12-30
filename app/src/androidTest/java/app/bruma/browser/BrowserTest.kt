package app.bruma.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.junit.*
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class Diagnostic

abstract class BrowserScenario {
    protected val test = InstrumentationRegistry.getInstrumentation()
    protected val app = test.targetContext
    protected val arg = InstrumentationRegistry.getArguments()
    protected val local = "http://127.0.0.1:18766"
    protected lateinit var scene: ActivityScenario<BrowserActivity>

    @Before fun before() {
        Assume.assumeTrue("Only isolated debug builds", app.packageName.endsWith(".debug"))
        test.runOnMainSync {
            app.getSharedPreferences("bruma",Context.MODE_PRIVATE).edit()
                .putBoolean("remember",true).putBoolean("restore",false).putBoolean("auto",false).remove("tabs").remove("allow").remove("allowTrackers").apply()
        }
        scene = ActivityScenario.launch(BrowserActivity::class.java)
    }
    @After fun after() { if (::scene.isInitialized) scene.close() }

    protected fun <T> ui(f: (BrowserActivity) -> T): T {
        val result = AtomicReference<T>()
        scene.onActivity { result.set(f(it)) }
        return result.get()
    }
    protected fun eventually(name:String, timeout:Long=15000, check:()->Boolean) {
        val deadline = SystemClock.elapsedRealtime()+timeout
        do {
            if (check()) return
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime()<deadline)
        Assert.fail("Timeout · $name")
    }
    protected fun requireSite() {
        Assume.assumeTrue("Start tools/sitio_pruebas.py first",arg.getString("fixture") == "true")
    }
    protected fun waitPage(suffix: String) {
        eventually("navigation to $suffix") { ui { a ->
            val tab=a.current
            tab.error == null && tab.view != null && tab.url.endsWith(suffix) &&
                tab.view!!.progress==100 && tab.view!!.url?.endsWith(suffix)==true &&
                tab.visited.endsWith(suffix)
        } }
        assertSilent()
    }
    protected fun current() = ui { it.current.view!! }
    protected fun assertSilent() = ui { a ->
        Assert.assertTrue(a.tabs.any { it.view!=null })
        for (tab in a.tabs) tab.view?.let { v ->
            Assert.assertTrue(WebViewCompat.isAudioMuted(v))
            Assert.assertTrue(v.settings.mediaPlaybackRequiresUserGesture)
            Assert.assertFalse(v.isSoundEffectsEnabled)
        }
    }

    protected fun eval(web: WebView, script:String):String {
        val latch=CountDownLatch(1)
        val result=AtomicReference<String>()
        test.runOnMainSync { web.evaluateJavascript(script) { result.set(it); latch.countDown() } }
        Assert.assertTrue(latch.await(5,TimeUnit.SECONDS))
        return result.get().orEmpty()
    }

    protected fun tap(web: WebView, id: String) {
        val coords = JSONArray(eval(web,"""(() => {
            const r = document.getElementById('$id').getBoundingClientRect();
            return [(r.left+r.width/2)*devicePixelRatio,(r.top+r.height/2)*devicePixelRatio];
        })()"""))
        val p = IntArray(2)
        test.runOnMainSync { web.getLocationOnScreen(p) }
        val x = p[0]+coords.getDouble(0).toFloat()
        val y = p[1]+coords.getDouble(1).toFloat()
        tapScreen(x,y)
    }

    protected fun tapScreen(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        fun event(action: Int) {
            val e = MotionEvent.obtain(t,SystemClock.uptimeMillis(),action,x,y,0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            test.sendPointerSync(e)
            e.recycle()
        }
        event(MotionEvent.ACTION_DOWN)
        SystemClock.sleep(72)
        event(MotionEvent.ACTION_UP)
    }

    protected fun labels(v: android.view.View?): List<String> = when (v) {
        is android.widget.TextView -> listOf(v.text.toString())
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { labels(v.getChildAt(it)) }
        else -> emptyList()
    }
}

@RunWith(AndroidJUnit4::class)
class BrowserTest : BrowserScenario() {
    @Test fun nativeFactoryIsMutedBeforeAnyDocument() {
        val tab=ui { a -> Silence.create(a,null)!! }
        try {
            ui {
                Assert.assertNull(tab.url)
                Assert.assertTrue(WebViewCompat.isAudioMuted(tab))
                Assert.assertFalse(tab.isSoundEffectsEnabled)
                Assert.assertTrue(tab.settings.mediaPlaybackRequiresUserGesture)
            }
        } finally { ui { tab.destroy() } }
    }

    @Test fun engineAndCosmeticsAreAvailableOffline() {
        eventually("filters loaded") { Filters.loaded }
        Assert.assertNotNull(Filters.match("https://ad.doubleclick.net/ads/pixel.png","$local/","image","GET",Protection.ALL))
        Assert.assertEquals(Hit.AD,Filters.match("https://example.org/banner-publicidad-prueba.jpg","https://example.org/","image","GET",Protection.ALL))
        Assert.assertNull(Filters.match("$local/video.mp4","$local/","media","GET",Protection.ALL))
        val tokens = """[["ad-slot"],[]]"""
        val css = RulesNative.selectors("https://example.org/",tokens).orEmpty()
        Assert.assertTrue(css.contains(".ad-slot"))
        // EasyList deliberately disables generic hiding on the loopback address.
        val localSelectors=RulesNative.selectors("$local/",tokens).orEmpty()
        Assert.assertFalse(localSelectors.contains("\".ad-slot\""))
    }

    @Test fun newWindowPopupAndRedirectRemainSilent() {
        requireSite()
        ui { it.visit("http://10.0.2.2:18766/start") }
        waitPage("/start")
        eventually("per-page block count") { ui { it.current.count > 0 } }
        Assert.assertTrue(ui { "ad.doubleclick.net" in it.current.rejectedHosts })
        eventually("cosmetic rule") {
            eval(current(),"getComputedStyle(document.getElementById('advert')).display")=="\"none\""
        }
        tap(current(),"another")
        waitPage("/second")
        Assert.assertEquals(2,ui { it.tabs.size })
        tap(current(),"pop")
        eventually("popup rejected") { ui { it.current.popups > 0 } }
        Assert.assertEquals(2,ui { it.tabs.size })
        tap(current(),"redir")
        waitPage("/after")
        scene.moveToState(Lifecycle.State.CREATED)
        scene.moveToState(Lifecycle.State.RESUMED)
        assertSilent()
        ui { it.switch(it.tabs.first(),false) }
        waitPage("/start")
        ui { it.engine.reload(it.current) }
        eventually("reloaded") { ui { it.current.count > 0 && it.current.progress==100 } }
        assertSilent()
    }

    @Test fun privateModeHasItsOwnCookiesAndAudioGuard() {
        requireSite()
        ui { it.visit("$local/usual") }
        waitPage("/usual")
        val web = current()
        eval(web,"document.cookie='identity=normal; path=/';localStorage.setItem('scope','normal')")
        ui { it.newTab(true,"$local/secret") }
        waitPage("/secret")
        Assert.assertEquals("null",eval(current(),"localStorage.getItem('scope')"))
        Assert.assertEquals("false",eval(current(),"document.cookie.includes('identity=normal')"))
        eval(current(),"localStorage.setItem('scope','secret')")
        ui { a -> a.store.restore=true; a.saveTabs() }
        Assert.assertTrue(ui { it.store.loadSession().none { row -> row.url.endsWith("/secret") } })
        ui { it.closeTab(it.current) }
        waitPage("/usual")
        Assert.assertEquals("\"normal\"",eval(web,"localStorage.getItem('scope')"))
        ui { it.newTab(true,"$local/secret2") }
        waitPage("/secret2")
        Assert.assertEquals("null",eval(current(),"localStorage.getItem('scope')"))
    }

    @Test fun audioGuardsInDocumentAndFrame() {
        requireSite()
        ui { it.visit("$local/probe") }
        waitPage("/probe")
        val locked = """
          (() => {
            const fixed = (o,k) => {
              if (!o || !(k in o)) return true;
              const d = Object.getOwnPropertyDescriptor(o,k);
              return !!d && !d.writable && !d.configurable;
            };
            return [window,document.querySelector('iframe').contentWindow].every(w =>
                fixed(w.speechSynthesis,'speak') &&
                fixed(w.speechSynthesis && Object.getPrototypeOf(w.speechSynthesis),'speak') &&
                fixed(w.HTMLMediaElement.prototype,'setSinkId') &&
                fixed(w.AudioContext && w.AudioContext.prototype,'setSinkId') &&
                fixed(w.RemotePlayback && w.RemotePlayback.prototype,'prompt'));
          })()
        """.trimIndent()
        Assert.assertEquals("true",eval(current(),locked))
        eventually("second layer confirmed") { ui { it.current.guardConfirmed } }
        Assert.assertEquals("true",eval(current(),"window.firstScriptGuard"))
        Assert.assertEquals("true",eval(current(),"document.querySelector('video').muted"))
        Assert.assertEquals("true",eval(current(),"document.querySelector('audio').muted"))
        Assert.assertEquals("true",eval(current(),"document.querySelector('iframe').contentDocument.querySelector('audio').muted"))
        assertSilent()
    }

    @Test fun privateSelectorAndSessionAreProtected() {
        requireSite()
        fun secured() = ui {
            it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        }
        ui { it.visit("$local/public") }
        waitPage("/public")
        Assert.assertFalse(secured())
        ui { it.newTab(true,"$local/private-tab") }
        waitPage("/private-tab")
        Assert.assertTrue(secured())
        ui { it.switch(it.tabs.first()) }
        Assert.assertFalse(secured())
        ui { it.openTabs(true) }
        Assert.assertTrue(secured())
        ui { it.dismiss() }
        Assert.assertFalse(secured())
        assertSilent()
    }

    @Test fun historyNavigationKeepsNativeMute() {
        requireSite()
        ui { it.visit("$local/begin") }
        waitPage("/begin")
        ui { it.visit("$local/end") }
        waitPage("/end")
        ui { it.navigateBack() }
        waitPage("/begin")
        ui { it.current.view!!.goForward() }
        waitPage("/end")
        ui { it.goHome() }
        assertSilent()
        ui { it.navigateBack() }
        waitPage("/end")
        ui { it.engine.setDesktop(it.current) }
        eventually("desktop") { ui { it.current.desktop && it.current.view!!.progress==100 } }
        assertSilent()
    }

    @Test fun restoreAndFreezeCheckEachSurface() {
        requireSite()
        ui { it.visit("$local/one") }
        waitPage("/one")
        for (n in 2..6) {
            ui { it.newTab(false,"$local/page$n") }
            waitPage("/page$n")
        }
        Assert.assertTrue(ui { it.tabs.count { t -> t.view != null } <= 4 })
        Assert.assertTrue(ui { it.tabs.first().view == null })
        ui { it.switch(it.tabs.first()); it.store.restore=true; it.saveTabs() }
        eventually("frozen tab returns") { ui { it.current.view?.url?.endsWith("/one")==true && it.current.progress==100 } }
        assertSilent()
        scene.recreate()
        waitPage("/one")
        Assert.assertEquals(6,ui { it.tabs.size })
    }

    @Test fun intentAndBlockedSchemes() {
        requireSite()
        val intent=Intent(Intent.ACTION_VIEW,Uri.parse("$local/external"),app,BrowserActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
        waitPage("/external")
        app.startActivity(Intent(intent).setData(Uri.parse("file:///not-opened")))
        test.waitForIdleSync()
        Assert.assertTrue(ui { it.current.url.endsWith("/external") })
        assertSilent()
    }

    // Re-run the real four-source player in a different origin with another frame inside it.
    // Only the local test document reports timing via postMessage. No native Java interface.
    private fun addCrossOriginPlayer(web: WebView) {
        ui {
            check(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(web,"""
                if (location.pathname==='/probe' && location.search==='?framed') {
                  window.addEventListener('load', () => {
                    const origin='http://127.0.0.1:18766';
                    window.parent.postMessage('loaded',origin);
                    setInterval(() => {
                      if (window.testState) window.parent.postMessage(window.testState,origin);
                    },100);
                  });
                }
            """.trimIndent(),setOf("http://localhost:18766"))
        }
        eval(web,"""
            (() => {
              const remote = 'http://localhost:18766';
              const nested = document.createElement('iframe');
              nested.style='position:fixed;inset:0;width:100%;height:100%;z-index:20;border:0';
              nested.allow='autoplay';
              window.addEventListener('message',e=>{
                 if(e.origin!==remote || e.source!==nested.contentWindow) return;
                 if (e.data==='loaded') window.crossReady=true;
                 if (Array.isArray(e.data)) window.testState=e.data;
              });
              nested.src=remote+'/probe?framed';
              document.body.appendChild(nested);
            })()
        """.trimIndent())
        eventually("cross-origin nested player") { eval(web,"window.crossReady")=="true" }
    }

    // Both peers are in this page. No microphone, STUN service, TURN service or external peer.
    private val peerScript = """
        (() => {
          window.peerState = 'pending';
          const ctx = new AudioContext();
          const signal = ctx.createOscillator();
          const gain = ctx.createGain();
          const from = ctx.createMediaStreamDestination();
          signal.frequency.value = 1681;
          gain.gain.value = .13;
          signal.connect(gain);
          gain.connect(from);
          signal.start();
          const out = new RTCPeerConnection({iceServers:[]});
          const receiver = new RTCPeerConnection({iceServers:[]});
          const speaker = new Audio();
          window.peerDebug = () => [ctx.state,speaker.paused,speaker.muted,speaker.volume,speaker.readyState,speaker.currentTime,window.peerState,window.testState];
          speaker.controls = true;
          speaker.autoplay = true;
          document.body.appendChild(speaker);
          const pendingOut = [], pendingRx = [];
          function connect(src,dest,queue) {
            src.onicecandidate = ({candidate}) => {
              if(!candidate) return;
              if(dest.remoteDescription) dest.addIceCandidate(candidate);
              else queue.push(candidate);
            };
          }
          connect(out,receiver,pendingRx);
          connect(receiver,out,pendingOut);
          receiver.ontrack = (e) => { speaker.srcObject = e.streams[0]; };
          out.addTrack(from.stream.getAudioTracks()[0],from.stream);
          (async () => {
            await out.setLocalDescription(await out.createOffer());
            await receiver.setRemoteDescription(out.localDescription);
            for (const c of pendingRx) await receiver.addIceCandidate(c);
            await receiver.setLocalDescription(await receiver.createAnswer());
            await out.setRemoteDescription(receiver.localDescription);
            for(const c of pendingOut) await out.addIceCandidate(c);
            const check = setInterval(() => {
              if (speaker.srcObject && receiver.connectionState === 'connected') {
                clearInterval(check);
                window.peerState = 'ready';
              }
            },40);
          })().catch(e => window.peerState = e.name);
          document.getElementById('play').onclick = async () => {
            ctx.resume();
            // Isolate the Web Audio control from direct HTML output.
            speaker.muted=window.decodeAndPlay;
            speaker.volume=window.decodeAndPlay ? 0 : 1;
            await speaker.play();
            // A muted media element can stop advancing totalAudioEnergy even
            // as packets arrive. Inspect decoded samples before the output stage.
            const stream = ctx.createMediaStreamSource(speaker.srcObject);
            const analyser = ctx.createAnalyser();
            analyser.fftSize = 2048;
            const values = new Float32Array(analyser.fftSize);
            const silentBranch = ctx.createGain();
            silentBranch.gain.value = 0;
            stream.connect(analyser);
            analyser.connect(silentBranch).connect(ctx.destination);
            // For the direct case the only audible route is the HTML player.
            if (window.decodeAndPlay) stream.connect(ctx.destination);
            window.receiverStream=stream;
            let energetic = 0, peak = 0;
            setInterval(async () => {
              analyser.getFloatTimeDomainData(values);
              let power=0;
              for (const n of values) power+=n*n;
              const rms=Math.sqrt(power/values.length);
              if (rms>.002) energetic++;
              peak=Math.max(peak,rms);
              const stats=await receiver.getStats();
              stats.forEach(s => {
                if (s.type==='inbound-rtp' && s.kind==='audio') {
                  window.testState=[speaker.currentTime,s.packetsReceived,speaker.muted,s.totalAudioEnergy,peak,energetic];
                  if (s.packetsReceived>5 && energetic>1 && speaker.currentTime>.1 &&
                      !speaker.paused) window.peerState='playing';
                }
              });
            },120);
          };
        })()
    """.trimIndent()

    /**
     * Optional diagnostic. A stock, unmuted control is created ONLY in the separate test APK,
     * only when requested explicitly on a virtual device. Never included in the browser.
     */
    private var zeroStream: AudioTrack? = null

    // Some virtual audio drivers deliver only occasional PCM packets while idle.
    // Keep the mixer clock running with zeros. The same zero stream is used in
    // every positive control. No focus request, volume changes or microphone.
    private fun startZeroStream() {
        val hz = 48000
        val zero = ShortArray(hz)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(hz)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(hz*2).build()
        zeroStream = track
        Assert.assertEquals(hz,track.write(zero,0,hz))
        Assert.assertEquals(AudioTrack.SUCCESS,track.setLoopPoints(0,hz,-1))
        track.play()
    }
    @After fun releaseZeroStream() { zeroStream?.release(); zeroStream=null }

    /** A separate debug process can supply silent PCM while the signed build
     * is being measured externally. It never communicates with that build. */
    @Diagnostic @Test fun mixerClock() {
        Assume.assumeTrue(arg.getString("onlyClock")=="true" && Build.HARDWARE=="ranchu")
        scene.close()
        startZeroStream()
        Log.i("BrumaProbe","MIXER_RUNNING")
        // The opt-in endurance test observes the installed browser for 72 seconds,
        // including multiple loops of each media element. Only the lab APK runs this.
        SystemClock.sleep(if (arg.getString("longClock")=="true") 90_000L else 19_000L)
        Assert.assertEquals(AudioTrack.PLAYSTATE_PLAYING,zeroStream!!.playState)
    }

    @Diagnostic @Test fun audioProbe() {
        requireSite()
        val mode = arg.getString("probe") ?: run { Assume.assumeTrue(false); return }
        Assume.assumeTrue(Build.HARDWARE.contains("ranchu") || Build.MODEL.contains("sdk_gphone"))
        val rtc = mode in listOf("rtc","rtcControl","direct","directControl")
        val incoming = mode in listOf("arrival","arrivalControl")
        val control = mode in listOf("control","rtcControl","directControl","crossControl","stressControl","arrivalControl")
        val stress = mode in listOf("stress","stressControl","nativeOnly","scriptOnly","repair")
        val isolated = control || mode=="nativeOnly" || mode=="scriptOnly"
        val native = !control && mode!="scriptOnly"
        val secondLayer = !control && mode!="nativeOnly"
        val web = if (isolated) {
            ui { a ->
                WebView(a).apply {
                    if (native) WebViewCompat.setAudioMuted(this,true)
                    if (secondLayer) {
                        val script = a.assets.open("silence.js").bufferedReader().use { it.readText() }
                        WebViewCompat.addDocumentStartJavaScript(this,script,setOf("*"))
                    }
                    settings.javaScriptEnabled=true
                    settings.allowFileAccess=false
                    settings.allowContentAccess=false
                    // The positive autoplay control alone may play without a tap.
                    settings.mediaPlaybackRequiresUserGesture=mode!="arrivalControl"
                    webViewClient=object : WebViewClient() {
                        override fun shouldInterceptRequest(view:WebView, r:android.webkit.WebResourceRequest)
                            = if (r.url.host !in setOf("127.0.0.1","localhost") || r.url.port!=18766) Filters.blockedResponse() else null
                    }
                    a.root.layer(this)
                    loadUrl(if (stress) "$local/stress" else "$local/probe")
                }
            }
        } else {
            when (mode) {
                "full" -> ui { it.visit("$local/full") }
                "stress", "repair" -> ui { it.visit("$local/stress") }
                "private" -> ui { it.newTab(true,"$local/probe") }
                "allow" -> ui { it.store.setPolicy("127.0.0.1",0); it.visit("$local/probe") }
                "new" -> {
                    ui { it.visit("$local/start") }
                    waitPage("/start")
                    tap(current(),"another")
                    waitPage("/second")
                }
                else -> ui { it.visit("$local/probe") }
            }
            if(mode!="new") waitPage(when(mode) { "full" -> "/full"; "stress", "repair" -> "/stress"; else -> "/probe" })
            eventually("verified before playback") { ui { it.current.guardConfirmed } }
            current()
        }
        eventually("ready for audio") { ui { web.progress==100 && web.url!=null } && eval(web,"document.readyState")=="\"complete\"" }
        Assert.assertEquals(native,ui { WebViewCompat.isAudioMuted(web) })
        Assert.assertEquals(secondLayer.toString(),eval(web,"window.firstScriptGuard"))
        if (rtc) {
            eval(web,"window.decodeAndPlay="+mode.startsWith("rtc")+";"+peerScript)
            eventually("loopback WebRTC connection") {
                eval(web,"window.peerState")=="\"ready\""
            }
        }
        if (mode=="cross" || mode=="crossControl") addCrossOriginPlayer(web)
        if (arg.getString("sampleClock")=="true") startZeroStream()
        val transition = mode=="switch" || mode=="background"
        fun startMeasurement() {
            Log.i("BrumaProbe","READY_$mode")
            SystemClock.sleep(2500)
        }
        startMeasurement()
        if (incoming) {
            // Capture starts on the old document. No tap is ever dispatched.
            ui { a -> if (control) web.loadUrl("$local/arrival") else a.visit("$local/arrival") }
            if (!control) {
                waitPage("/arrival")
                eventually("first script after navigation") { ui { it.current.guardConfirmed } }
                Assert.assertSame(web,current())
            }
            eventually("automatic attempts") {
                eval(web,"location.pathname==='/arrival' && window.attempts===1 && !!window.testState")=="true"
            }
        } else tap(web,"play")
        if (rtc) {
            try {
                eventually("WebRTC track playing") {
                    eval(web,"window.peerState")=="\"playing\""
                }
            } catch (e: AssertionError) {
                throw AssertionError("No advancing receiver · "+eval(web,"window.peerDebug()"),e)
            }
        } else if (incoming && !control) {
            val values = JSONArray(eval(web,"window.testState"))
            Assert.assertTrue("Guard before autoplay", listOf(4,5,7,12).all { values.getBoolean(it) })
            Assert.assertTrue("No volume at first playback", (8..10).all { values.getDouble(it)==0.0 })
        } else eventually("four streams running") {
            val data=eval(web,"window.testState")
            if(!data.startsWith("[")) false else {
                val values=JSONArray(data)
                values.getString(0)=="running" && (1..3).all { values.getDouble(it) > .18 } &&
                    listOf(4,5,7,12).all { values.getBoolean(it) == secondLayer } &&
                    (8..10).all { values.getDouble(it)==if(secondLayer) 0.0 else 1.0 }
            }
        }
        if (mode=="full") eventually("fullscreen") {
            eval(web,"!!document.fullscreenElement")=="true"
        }
        val event = if (incoming) "LOAD" else "PLAY"
        Log.i("BrumaProbe",event+"_$mode "+eval(web,"window.testState"))
        if (mode=="repair") {
            // Fault injection in the isolated test APK only. Keep the real page
            // layer active while the normal watchdog restores the native flag.
            val start = SystemClock.elapsedRealtime()
            val previous = ui { a ->
                WebViewCompat.setAudioMuted(web,false)
                Assert.assertFalse(WebViewCompat.isAudioMuted(web))
                a.current.restoredMute
            }
            eventually("repair while the player actively requests sound",4_000) {
                ui { it.current.restoredMute>previous && WebViewCompat.isAudioMuted(web) }
            }
            val elapsed = SystemClock.elapsedRealtime()-start
            Assert.assertTrue(ui { it.current.guardConfirmed })
            Log.i("BrumaProbe","RESTORED_$mode ms=$elapsed")
            assertSilent()
        }
        if (mode=="switch") {
            ui { it.newTab(false,"$local/probe?second") }
            waitPage("/probe?second")
            tap(current(),"play")
            eventually("second audio tab") {
                eval(current(),"!!window.testState && window.testState[2] > 0.1") == "true"
            }
            assertSilent()
            ui { it.switch(it.tabs.first()) }
            Assert.assertSame(web,current())
            assertSilent()
        }
        if (mode=="background") {
            scene.moveToState(Lifecycle.State.CREATED)
            SystemClock.sleep(650)
            scene.moveToState(Lifecycle.State.RESUMED)
            assertSilent()
        }
        if (transition) {
            val previous=eval(web,"window.attempts").toInt()
            tap(web,"play")
            eventually("resumed playback") {
                eval(web,"window.attempts > $previous && !document.getElementById('v').paused && !document.getElementById('a').paused") == "true"
            }
            Log.i("BrumaProbe","BACK_$mode "+eval(web,"window.testState"))
        }
        repeat(if (transition) 11 else 8) {
            SystemClock.sleep(820)
            if (!isolated) assertSilent()
            Assert.assertEquals(native,ui { WebViewCompat.isAudioMuted(web) })
        }
        if (rtc) {
            val tick = JSONArray(eval(web,"window.testState"))
            Assert.assertTrue("WebRTC playback must advance",tick.getDouble(0) > 2.0)
            Assert.assertTrue("Receiving loopback packets",tick.getInt(1) > 60)
            Assert.assertEquals(secondLayer || mode=="rtcControl",tick.getBoolean(2))
            Assert.assertTrue("No active decoded media before output",tick.getDouble(4)>.002 && tick.getInt(5)>=8)
        }
        if (stress) {
            val tick = JSONArray(eval(web,"window.testState"))
            Assert.assertTrue("Missing repeated unmute attempts",tick.getInt(11) >= 30)
            for (i in listOf(4,5,7)) Assert.assertEquals(secondLayer,tick.getBoolean(i))
            for (i in 8..10) Assert.assertEquals(if (secondLayer) 0.0 else 1.0,tick.getDouble(i),0.0)
        }
        Log.i("BrumaProbe","END_$mode "+eval(web,"window.testState")+" clock="+(zeroStream?.playState ?: 0))
        if(isolated) ui { a -> a.root.removeView(web); web.destroy() }
    }
}
