package app.bruma.browser

import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Same test body for the previous and current source trees. Measures only
 * hand-off on the UI thread, then independently checks completed persistence. */
@RunWith(AndroidJUnit4::class)
class PerformanceTest : BrowserScenario() {
    @Diagnostic @Test fun saveNormalSession() {
        assumeTrue(Build.HARDWARE=="ranchu" && arg.getString("benchmark")=="true")
        val store=ui { it.store }
        store.restore=true
        try {
            for (length in listOf(60,2048,8192,32768)) {
                val pages=List(48) { n -> Entry("$local/prueba-$n/".padEnd(length,'x'),"Prueba $n") }
                val results=mutableListOf<Long>()
                val complete=mutableListOf<Long>()
                repeat(10) { i ->
                    val start=SystemClock.elapsedRealtimeNanos()
                    val micros=ui {
                        val mark=SystemClock.elapsedRealtimeNanos()
                        store.saveSession(pages,i)
                        (SystemClock.elapsedRealtimeNanos()-mark)/1000
                    }
                    val until=SystemClock.elapsedRealtime()+8000
                    while (store.prefs.getInt("active",-1)!=i && SystemClock.elapsedRealtime()<until)
                        SystemClock.sleep(1)
                    assertEquals(i,store.prefs.getInt("active",-1))
                    assertTrue(store.prefs.edit().putInt("benchIndex",length+i).commit())
                    if (i>0) {
                        results.add(micros)
                        complete.add((SystemClock.elapsedRealtimeNanos()-start)/1000)
                    }
                    SystemClock.sleep(80)
                }
                val restored=store.loadSession()
                assertEquals(pages.map {it.url},restored.map {it.url})
                Log.i("BrumaCheck","SAVE length=$length uiUs="+results.joinToString(",")+
                    " completionUs="+complete.joinToString(",")+" restored="+restored.size)
            }
        } finally {
            store.restore=false
            store.saveSession(emptyList(),0)
            assertTrue(store.prefs.edit().remove("benchIndex").commit())
        }
    }
}
