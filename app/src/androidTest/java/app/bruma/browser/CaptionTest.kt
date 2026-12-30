package app.bruma.browser

import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptionTest : PageScenario() {
    private val disabled = "Array.from(v.textTracks).every(t=>t.mode==='disabled')"
    private val noRequest = "!performance.getEntriesByType('resource').some(e=>e.name.includes('.vtt'))"

    @Test fun onlyUserChoiceLoadsTextAndUndoKeepsPlayback() {
        val web=open("/cine")
        assertEquals("true",eval(web,"v.paused && $disabled && $noRequest"))
        openCaptions()
        eventually("dos idiomas") { hasLabel("Español") && hasLabel("Inglés") }
        assertEquals("true",eval(web,"v.paused && $disabled && $noRequest"))
        click("Volver al vídeo")
        assertEquals("true",eval(web,"v.paused && $disabled && $noRequest"))
        chooseSpanish()
        eventually("pista cargada sin reproducción") {
            eval(web,"v.textTracks[0].mode==='showing' && v.textTracks[0].cues?.length===1")=="true"
        }
        assertEquals("true",eval(web,"v.paused && v.currentTime===0 && v.textTracks[1].mode==='disabled'"))
        play(web)
        cue(web)
        val start=eval(web,"v.currentTime").toDouble()
        openCaptions()
        click("Inglés")
        cue(web,1)
        openCaptions()
        click("Deshacer mi selección")
        eventually("estado inicial") { eval(web,disabled)=="true" }
        assertTrue(eval(web,"v.currentTime").toDouble()>start)
        assertEquals("true",eval(web,"v.muted && v.volume===0"))
        assertSilent()
    }

    @Test fun respectsLanguageAlreadyInUseAndReturnsToIt() {
        val web=open("/ingles")
        play(web)
        cue(web,1)
        openCaptions()
        eventually("idioma original") { hasLabel("ya muestra subtítulos") }
        assertFalse(hasLabel("Deshacer mi selección"))
        assertEquals("true",eval(web,"v.textTracks[0].mode==='disabled' && v.textTracks[1].mode==='showing'"))
        click("Español")
        cue(web)
        openCaptions()
        click("Deshacer mi selección")
        cue(web,1)
        assertEquals("\"disabled\"",eval(web,"v.textTracks[0].mode"))
    }

    @Test fun handlesMissingAmbiguousFailedEmptyAndDynamicTracks() {
        for ((path,label) in mapOf("/sinpista" to "pista compatible","/varios" to "varios vídeos",
            "/fallida" to "No se pudieron cargar","/vacia" to "aún no contiene texto")) {
            val web=open(path)
            play(web)
            openCaptions()
            if (path in setOf("/fallida","/vacia")) click("Mostrar en español")
            eventually("mensaje para $path") { hasLabel(label) }
            assertEquals("true",eval(web,disabled))
            if (path in setOf("/sinpista","/varios")) assertEquals("true",eval(web,noRequest))
            click("Volver al vídeo")
            assertSilent()
        }
        val dynamic=open("/dinamica")
        play(dynamic)
        chooseSpanish(false)
        cue(dynamic)
        assertEquals("true",eval(dynamic,noRequest))
        val other=open("/otra")
        play(other)
        openCaptions()
        click("Mostrar en inglés")
        cue(other)
    }

    @Test fun invalidatesChangedPlayerSourceTrackOrDocument() {
        for (change in listOf("v.replaceWith(v.cloneNode(true))","v.src='/video.mp4?otra'",
                "v.querySelector('track').src='/en.vtt'", "v.textTracks[1].mode='hidden'")) {
            val web=open("/cine")
            openCaptions()
            eventually("menú con pista") { hasLabel("Español") }
            eval(web,change)
            click("Español")
            eventually("selección obsoleta") { hasLabel("cambiaron") }
            assertEquals("true",eval(web,"document.querySelector('video').textTracks[0].mode!=='showing'"))
            assertSilent()
            click("Volver al vídeo")
        }
        val old=open("/espera")
        chooseSpanish(false)
        eventually("descarga iniciada") { eval(old,"v.textTracks[0].mode==='hidden'")=="true" }
        val next=open("/cine")
        SystemClock.sleep(3400)
        assertTrue(ui { it.overlay==null && it.captionMenu==null })
        assertEquals("true",eval(next,"$disabled && $noRequest"))
        assertSilent()
    }

    @Test fun cancelOrBackgroundReleasesInFlightTrack() {
        for (user in listOf(true,false)) {
            val web=open("/espera?"+if (user) "1" else "2")
            chooseSpanish(false)
            eventually("pista provisional") { eval(web,"v.textTracks[0].mode==='hidden'")=="true" }
            if (user) click("Cancelar") else {
                scene.moveToState(Lifecycle.State.CREATED)
                scene.moveToState(Lifecycle.State.RESUMED)
            }
            eventually("solicitud cancelada") { eval(web,disabled)=="true" && ui { it.overlay==null } }
            assertSilent()
        }
    }

    @Test fun privateCaptionChoiceIsConfinedAndQuiet() {
        val normal=open("/cine")
        val web=open("/cine",true)
        play(web)
        chooseSpanish()
        cue(web)
        ui {
            assertTrue(it.current.privateMode)
            it.current.capture()
            assertNull(it.current.thumbnail)
            it.saveTabs()
            it.closeTab(it.current)
        }
        eventually("volver a la pestaña normal") { ui { it.current.guardConfirmed } }
        assertSame(normal,current())
        assertEquals("true",eval(normal,"$disabled && $noRequest"))
        assertSilent()
    }
}
