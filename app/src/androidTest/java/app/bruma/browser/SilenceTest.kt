package app.bruma.browser

import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.WebViewCompat
import org.junit.Assert
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

/** Only the disposable localhost fixture is used. No device-wide media settings
 * are changed. The incomplete view below exists solely in the diagnostic APK. */
@RunWith(AndroidJUnit4::class)
class SilenceTest : BrowserScenario() {
    private fun open(path: String="/probe"): WebView {
        requireSite()
        ui { it.visit(local+path) }
        waitPage(path)
        eventually("confirmed document $path") { ui { it.current.guardConfirmed } }
        return current()
    }

    @Test fun addressBarUsesTheFullRowAndKeepsAllTabsMuted() {
        open()
        fun verifyBar(privateMode: Boolean) {
            eventually("address bar laid out") { ui { it.address?.isLaidOut == true } }
            ui { a ->
                Assert.assertEquals(privateMode, a.current.privateMode)
                val field = requireNotNull(a.address)
                val controls = field.parent as ViewGroup
                val bar = controls.parent as ViewGroup
                Assert.assertEquals(1, bar.childCount)
                Assert.assertSame(controls, bar.getChildAt(0))
                Assert.assertEquals(bar.paddingLeft, bar.paddingRight)
                Assert.assertEquals(bar.width - bar.paddingLeft - bar.paddingRight, controls.width)
                Assert.assertEquals(3, controls.childCount)
                Assert.assertSame(a.shield, controls.getChildAt(0))
                Assert.assertSame(field, controls.getChildAt(1))
                Assert.assertSame(a.refresh, controls.getChildAt(2))
                Assert.assertTrue(a.current.guardConfirmed)
            }
            assertSilent()
        }
        verifyBar(false)
        ui { it.newTab(true, "$local/private-bar") }
        waitPage("/private-bar")
        eventually("private guard") { ui { it.current.guardConfirmed } }
        verifyBar(true)
    }

    @Test fun protectsEarlyDetachedClonedAndShadowPlayers() {
        val web = open()
        val state = eval(web,"""(() => {
          const host = document.createElement('div');
          document.body.appendChild(host);
          const shadow = host.attachShadow({mode:'closed'});
          const detached = new Audio();
          const video = document.createElement('video');
          shadow.appendChild(video);
          const other = document.querySelector('video').cloneNode(true);
          const nested = document.querySelector('iframe').contentWindow;
          const players = [detached, video, other, new nested.Audio()];
          for (const p of players) {
            p.autoplay = true;
            p.muted = false;
            p.volume = 1;
            p.removeAttribute('muted');
            p.play().catch(()=>{});
          }
          return [window.firstScriptGuard,players.every(p => p.muted && p.volume===0),
            players.every(p => !('disableRemotePlayback' in p) || p.disableRemotePlayback)];
        })()""")
        Assert.assertEquals("[true,true,true]",state)
        assertSilent()
    }

    @Test fun blocksSpeechVibrationAndSwitchingOutputs() {
        val web=open()
        eval(web,"""(async () => {
          const r = [];
          if (window.speechSynthesis) {
            speechSynthesis.speak(new SpeechSynthesisUtterance(''));
            r.push(!speechSynthesis.pending && !speechSynthesis.speaking);
          }
          if (navigator.vibrate) r.push(navigator.vibrate(0) === false);
          const ctx = new AudioContext();
          const media=document.querySelector('video');
          for (const [object,method,args] of [[ctx,'setSinkId',['']], [media,'setSinkId',['']],
            [media.remote,'prompt',[]], [navigator.mediaDevices,'selectAudioOutput',[]]]) {
            if (!object || !(method in object)) continue;
            try { await object[method](...args); r.push(false); }
            catch (e) { r.push(e.name==='NotAllowedError'); }
          }
          await ctx.close();
          window.outputResult = r.every(Boolean);
        })().catch(()=>window.outputResult=false)""")
        eventually("speech and output guards") { eval(web,"typeof outputResult==='boolean'")=="true" }
        Assert.assertEquals("true",eval(web,"window.outputResult"))
        assertSilent()
    }

    @Test fun reroutingPreservesWebAudioConnectionsAndOfflineRendering() {
        val web=open()
        eval(web,"""(async () => {
          const ctx = new AudioContext();
          const gain = ctx.createGain(), speaker=ctx.destination;
          const returnsTarget = gain.connect(speaker) === speaker;
          gain.disconnect(speaker);
          gain.connect(speaker,0,0);
          gain.disconnect(speaker,0,0);
          const stream = ctx.createMediaStreamDestination();
          const graph = gain.connect(stream)===stream && stream.stream.getAudioTracks().length===1;
          gain.disconnect();
          await ctx.close();
          const off = new OfflineAudioContext(1,1024,44100);
          const source = off.createConstantSource();
          source.offset.value=.25;
          source.connect(off.destination); source.start();
          const data = await off.startRendering();
          window.offlineResult = returnsTarget && graph && data.getChannelData(0)[500]>.2;
        })().catch(()=>window.offlineResult=false)""")
        eventually("offline rendering") { eval(web,"typeof offlineResult==='boolean'")=="true" }
        Assert.assertEquals("true",eval(web,"window.offlineResult"))
        assertSilent()
    }

    @Test fun checksStrictPolicyAndTopLevelMedia() {
        val strict = open("/strict")
        Assert.assertEquals("true",eval(strict,"document.querySelector('video').muted"))
        for (path in listOf("/video.mp4","/audio.wav")) {
            val web = open(path)
            eventually("standalone media document") {
                eval(web,"!!document.querySelector('audio,video')")=="true"
            }
            Assert.assertEquals("true",eval(web,"""(() => {
              const m = document.querySelector('audio,video');
              m.volume=1; m.muted=false;
              return m.volume===0 && m.muted;
            })()"""))
            assertSilent()
        }
    }

    @Test fun protectsNewEmptyFramesBeforeTheirFirstNavigation() {
        val web=open()
        val result=eval(web,"""(() => {
            const frame = document.createElement('iframe');
            document.body.appendChild(frame);
            const w = window.frames[window.frames.length - 1];
            const m = new w.Audio();
            m.volume = 1; m.muted=false;
            const voice=w.speechSynthesis;
            const nested = w.document.createElement('iframe');
            w.document.body.appendChild(nested);
            const inner = nested.contentDocument.createElement('audio');
            inner.volume=1; inner.muted=false;
            return [m.muted, m.volume, !voice || Object.getOwnPropertyDescriptor(voice,'speak')?.writable===false,
                    w[Symbol.for('bruma.silence.3')]===true, inner.muted, inner.volume];
        })()""")
        Assert.assertEquals("[true,0,true,true,true,0]",result)
        assertSilent()
    }

    @Test fun guardsNestedSrcdocAndBlobPlayers() {
        val web=open()
        eval(web,"""(() => {
          window.embedded=[];
          for (const mode of ['srcdoc','blob']) {
            const frame=document.createElement('iframe');
            const html='<html><body><video preload="none"></video></body></html>';
            frame.onload=()=> {
              const el=frame.contentDocument.querySelector('video');
              if (!el) return;
              el.muted=false; el.volume=1;
              window.embedded.push([mode,el.muted,el.volume,
                  frame.contentWindow[Symbol.for('bruma.silence.3')]===true]);
            };
            if (mode==='blob') frame.src=URL.createObjectURL(new Blob([html],{type:'text/html'}));
            else frame.srcdoc=html;
            document.body.append(frame);
          }
        })()""")
        eventually("two nested documents") { eval(web,"window.embedded.length===2")=="true" }
        val result=eval(web,"window.embedded")
        Assert.assertEquals(result,"true",eval(web,"window.embedded.every(s=>s[1] && s[2]===0 && s[3])"))
        assertSilent()
    }

    @Test fun checkButtonRepairsSettingsAndDoesNotChangeDeviceVolume() {
        val manager=app.getSystemService(AudioManager::class.java)
        val before=manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val web = open()
        fun action(v: View?): View? {
            if (v is TextView && v.text=="Comprobar ahora") return v
            if (v is ViewGroup) for (i in 0 until v.childCount) action(v.getChildAt(i))?.let { return it }
            return null
        }
        ui { a ->
            a.silenceSheet()
            Assert.assertTrue(labels(a.overlay).contains("1 vista verificada"))
            web.isSoundEffectsEnabled=true
            web.isHapticFeedbackEnabled=true
            web.settings.mediaPlaybackRequiresUserGesture=false
            val old = a.current.restoredMute
            Assert.assertTrue(requireNotNull(action(a.overlay)).performClick())
            Assert.assertTrue(a.current.restoredMute>old)
            Assert.assertFalse(web.isSoundEffectsEnabled || web.isHapticFeedbackEnabled)
            Assert.assertTrue(web.settings.mediaPlaybackRequiresUserGesture)
            Assert.assertTrue(labels(a.overlay).any { it.contains("Correcciones detectadas") })
        }
        eventually("manual verification") { ui { it.current.guardConfirmed } }
        ui { it.dismiss(); Assert.assertNull(it.silenceReport) }
        Assert.assertEquals(before,manager.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertSilent()
    }

    @Test fun discardsAViewWithoutTheDocumentGuard() {
        requireSite()
        Assume.assumeTrue(Build.HARDWARE=="ranchu")
        val candidate=Tab(false,Entry("$local/strict",""))
        val web=ui { a ->
            WebView(a).apply {
                WebViewCompat.setAudioMuted(this,true)
                settings.javaScriptEnabled=true
                settings.allowFileAccess=false
                settings.allowContentAccess=false
                candidate.view=this
                a.root.layer(this)
                loadUrl("$local/strict")
            }
        }
        try {
            eventually("unverified document loaded") { ui { web.progress==100 && web.url=="$local/strict" } }
            ui { it.engine.checkDocument(candidate) }
            eventually("close instead of downgrading protection") { ui { candidate.error==PageError.SILENCE && candidate.view==null } }
            Log.i("BrumaCheck","GUARD missingDocumentClosed=true")
        } finally { ui { it.engine.destroy(candidate) } }
    }

    @Test fun expiresOnlyTheCurrentUnansweredCheck() {
        val web = open()
        ui { a ->
            val tab = a.current
            a.engine.checkDocument(tab, repeat=true)
            val previous = requireNotNull(tab.documentTimeout)
            a.engine.pause(tab)
            Assert.assertNull(tab.documentTimeout)
            a.engine.resume(tab)
            val live = requireNotNull(tab.documentTimeout)
            Assert.assertNotSame(previous, live)
            // Simulate an already dispatched timer. Do not stall a real renderer.
            previous.run()
            Assert.assertSame(web, tab.view)
            Assert.assertSame(live, tab.documentTimeout)
            live.run()
            Assert.assertNull(tab.view)
            Assert.assertNull(tab.documentTimeout)
            Assert.assertEquals(PageError.SILENCE, tab.error)
        }
        val replacement=open("/after-timeout")
        Assert.assertNotSame(web, replacement)
        assertSilent()
        Log.i("BrumaCheck","GUARD staleDeadlineIgnored=true timeoutClosed=true retryVerified=true")
    }

    @Test fun sameUrlReloadAndHistoryRequireNewChecks() {
        val web=open()
        val first=ui { it.current.document }
        ui { it.engine.reload(it.current) }
        eventually("same URL must be verified again") {
            ui { it.current.document!=first && it.current.guardConfirmed && it.current.progress==100 }
        }
        open("/second-page")
        ui { it.navigateBack() }
        waitPage("/probe")
        eventually("history recheck") { ui { it.current.guardConfirmed } }
        Assert.assertSame(web,current())
        Assert.assertEquals("true",eval(web,"window.firstScriptGuard"))
        assertSilent()
    }
}
