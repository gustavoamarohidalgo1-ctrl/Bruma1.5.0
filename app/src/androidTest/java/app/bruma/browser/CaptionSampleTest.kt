package app.bruma.browser

import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.WebViewCompat
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Reference audio is restricted to the local fixture and the emulator's
 * diagnostic process. The other two modes use the real native controls. */
@RunWith(AndroidJUnit4::class)
class CaptionSampleTest : PageScenario() {
    private fun note(s: String) { Log.i("BrumaCCLab",s) }

    private val read="""
        (() => {
          const v=document.getElementById("v");
          const info=t=>{
            const node=Array.from(v.querySelectorAll('track')).find(k=>k.track===t);
            return [t.mode,t.language,node?node.readyState:-1,
                t.activeCues?t.activeCues.length:-1,t.cues?t.cues.length:-1];
          };
          return [v.currentTime,v.paused,v.muted,v.volume,Array.from(v.textTracks,info),
            performance.getEntriesByType("resource").filter(e=>e.name.includes(".vtt")).length];
        })()
    """
    private fun clock():AudioTrack {
        val hz=48000
        val track=AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(hz)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(hz*2).build()
        assertEquals(hz,track.write(ShortArray(hz),0,hz))
        assertEquals(AudioTrack.SUCCESS,track.setLoopPoints(0,hz,-1))
        track.play()
        return track
    }
    @Diagnostic @Test fun medir() {
        requireSite()
        assumeTrue(Build.HARDWARE=="ranchu" && arg.getString("lab")=="true")
        val mode=arg.getString("texto")?:""
        assumeTrue(mode in listOf("control","normal","privada"))
        val path="/ver?"+SystemClock.elapsedRealtime()
        val control=mode=="control"
        // Referencia positiva aislada y limitada a la página local de prueba, igual que BrowserTest.audioProbe.
        val web=if (control) ui { a ->
            WebView(a).apply {
                settings.javaScriptEnabled=true
                settings.allowContentAccess=false
                settings.allowFileAccess=false
                settings.mediaPlaybackRequiresUserGesture=true
                webViewClient=object:WebViewClient() {
                    override fun shouldInterceptRequest(view:WebView,r:android.webkit.WebResourceRequest) =
                        if (r.url.host!="127.0.0.1" || r.url.port!=18767) Filters.blockedResponse() else null
                }
                a.root.layer(this)
                loadUrl(site+path)
            }
        } else open(path,mode=="privada")
        val beat=clock()
        try {
            eventually("reproductor preparado") { ui { web.progress==100 } &&
                    eval(web,"!!document.getElementById('v') && document.getElementById('v').readyState>=2")=="true" }
            assertEquals(!control,ui { WebViewCompat.isAudioMuted(web) })
            note("LISTO_$mode")
            SystemClock.sleep(1550)
            play(web)
            note("AVANCE_$mode "+eval(web,read))
            if (control) eval(web,"document.getElementById('v').textTracks[0].mode='showing'")
            else chooseSpanish()
            eventually("texto activo") { eval(web,"v.textTracks[0].mode==='showing' && v.textTracks[0].activeCues?.length===1")=="true" }
            note("TEXTO_$mode "+eval(web,read))
            if (!control) { assertSilent(); assertTrue(ui { it.current.guardConfirmed }) }
            SystemClock.sleep(1100)
            if (mode=="normal") {
                val bitmap=test.uiAutomation.takeScreenshot()
                File(app.cacheDir,"subtitulos.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                bitmap.recycle()
            }
            SystemClock.sleep(5500)
            if (!control) cue(web)
            note("FINAL_$mode "+eval(web,read))
            if (!control) { assertSilent(); assertTrue(ui { it.current.guardConfirmed }) }
            assertEquals(AudioTrack.PLAYSTATE_PLAYING,beat.playState)
        } finally {
            beat.release()
            if (control) ui { a -> a.root.removeView(web); web.destroy() }
        }
    }
}
