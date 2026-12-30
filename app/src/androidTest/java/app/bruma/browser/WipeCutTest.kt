package app.bruma.browser

import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Ends this disposable test process at the exact acceptance callback.
 * No second commit is allowed to accidentally make the result durable. */
@RunWith(AndroidJUnit4::class)
class WipeCutTest {
    @Diagnostic @Test fun atAcceptance() {
        val test=InstrumentationRegistry.getInstrumentation()
        val app=test.targetContext
        assumeTrue(app.packageName=="app.bruma.browser.debug" && Build.HARDWARE=="ranchu")
        assumeTrue(InstrumentationRegistry.getArguments().getString("lab")=="fase-avd-efimera")
        val store=Store(app)
        val address="http://127.0.0.1:18767/solo-marcador"
        val seed=store.prefs.edit()
        seed.remove("wipePending").remove("wipeId").putBoolean("restore",true)
            .putStringSet("allow",setOf("uno.invalid")).putStringSet("allowTrackers",setOf("otro.invalid"))
            .putString("tabs","""[["$address","Ejemplo local",false,false]]""").putInt("active",0)
        assertTrue(seed.commit())
        assertEquals(address,store.loadSession().single().url)
        Log.i("BrumaFase","semilla=150")
        val returned=CountDownLatch(1)
        test.runOnMainSync {
            val start=SystemClock.elapsedRealtimeNanos()
            store.startWipe { id ->
                if (id!=null) {
                    val elapsed=(SystemClock.elapsedRealtimeNanos()-start)/1000
                    Log.i("BrumaFase","guardadoUs=$elapsed")
                    Process.killProcess(Process.myPid())
                }
                returned.countDown()
            }
        }
        returned.await(10,TimeUnit.SECONDS)
        fail("El proceso siguió activo tras la prueba de corte")
    }
}
