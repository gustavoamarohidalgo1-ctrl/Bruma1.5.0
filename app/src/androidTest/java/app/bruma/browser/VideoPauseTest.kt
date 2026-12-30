package app.bruma.browser

import android.os.SystemClock
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoPauseTest : PageScenario() {
    private fun pause() {
        ui { it.menu() }
        click("Pausar vídeos")
        eventually("pausa resuelta") { ui { it.pageRequest==null && it.overlay==null } }
    }
    private fun quietPlayer(web: WebView) {
        eventually("en pausa") { eval(web,"v.paused && v.muted && v.volume===0")=="true" }
        val time = eval(web,"v.currentTime").toDouble()
        assertTrue(time>.1)
        SystemClock.sleep(430)
        assertEquals(time,eval(web,"v.currentTime").toDouble(),.05)
        assertSilent()
    }

    @Test fun oneShotPreservesCaptionPositionAndOnlyTheUserResumes() {
        val web=open("/cine")
        play(web)
        chooseSpanish()
        cue(web)
        pause()
        quietPlayer(web)
        assertEquals("true",eval(web,"v.textTracks[0].mode==='showing'"))
        val time=eval(web,"v.currentTime").toDouble()
        pause()
        quietPlayer(web)
        tap(web,"jugar")
        eventually("reanudar en la página") {
            eval(web,"!v.paused && v.currentTime>$time+0.4 && v.muted && v.volume===0")=="true"
        }
        cue(web)
    }

    @Test fun pausesBothVideosInPrivateWithNoTransportOrVolumeChange() {
        val web=open("/articulo-dos",true)
        play(web)
        eventually("segundo vídeo") { eval(web,"!otro.paused && otro.currentTime>0.2")=="true" }
        pause()
        quietPlayer(web)
        assertEquals("true",eval(web,"otro.paused && otro.muted && otro.volume===0"))
        assertTrue(ui { it.current.privateMode && it.current.thumbnail==null && it.current.guardConfirmed })
    }

    @Test fun readerAndSilentVideoCanCoexistWithoutAnImplicitPause() {
        val web=open("/articulo-video")
        play(web)
        val before=eval(web,"v.currentTime").toDouble()
        ui { it.menu() }
        click("Modo de lectura")
        eventually("lectura sobre vídeo") { hasLabel("Cartas desde el río") }
        eventually("avance con lectura") {
            eval(web,"v.currentTime>$before+0.5 && !v.paused && v.muted && v.volume===0")=="true"
        }
        ui { it.navigateBack() }
        pause()
        quietPlayer(web)
    }

    @Test fun ignoresOtherTabsFramesAndAudioElements() {
        val first=open("/cine")
        eval(first,"window.calls=0;v.addEventListener('pause',()=>window.calls++);true")
        val second=open("/estable",true)
        eval(second,"""(() => {
            const audio=document.createElement('audio'),frame=document.createElement('iframe');
            window.extra=0;
            audio.pause=()=>window.extra++;
            frame.srcdoc='<video></video>';document.body.append(audio,frame);
            window.frame=frame;return true
        })()""")
        eventually("vídeo en otro marco") { eval(second,"!!frame.contentDocument.querySelector('video')")=="true" }
        ui { it.menu() }
        click("Pausar vídeos")
        eventually("sin controles en el documento principal") { hasLabel("No encontré vídeos") }
        click("Volver a la página")
        assertEquals("0",eval(second,"extra"))
        ui { it.closeTab(it.current) }
        assertEquals("0",eval(first,"calls"))
        assertSilent()
    }

    @Test fun cancelBeforeDispatchCannotAffectTheNextPage() {
        val web=open("/cine")
        play(web)
        ui { a ->
            a.menu()
            a.requestDocument(DocumentAction.PAUSE)
            a.dismiss()
        }
        SystemClock.sleep(450)
        assertEquals("false",eval(web,"v.paused"))
        ui { a ->
            a.menu()
            a.requestDocument(DocumentAction.PAUSE)
            a.visit(site+"/otra")
        }
        waitPage("/otra")
        eventually("protección") { ui { it.current.guardConfirmed } }
        play(current())
        SystemClock.sleep(200)
        assertEquals("true",eval(current(),"!v.paused && v.muted && v.volume===0"))
        assertTrue(ui { it.pageRequest==null && it.overlay==null })
        assertSilent()
    }
}
