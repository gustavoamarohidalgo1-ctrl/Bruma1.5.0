package app.bruma.browser

import android.os.Process
import android.util.AtomicFile
import android.util.Log
import android.webkit.CookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.ProfileStore
import org.junit.*
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Paired process tests, run explicitly by tools/recuperacion.py on disposable debug emulators. */
@RunWith(AndroidJUnit4::class)
class RecoveryTest : BrowserScenario() {
    private val prefs get() = app.getSharedPreferences("bruma",0)
    private val probe = "https://actualizacion.invalid/recurso.js"
    private val easy = FilterList.EASY
    private val spanish = FilterList.SPANISH
    private val privacy = FilterList.PRIVACY
    private fun file(list: FilterList) = File(app.noBackupFilesDir,list.cache)
    private fun staleCount() = ui {
        ProfileStore.getInstance().allProfileNames.count { it.startsWith(PrivateCleanup.PREFIX) }
    }
    private fun nextVersion(source:FilterList): Long {
        val active = FilterList.versionTime(Filters.status(source)!!.version)
        return DateTimeFormatter.ofPattern("uuuuMMddHHmm",Locale.ROOT)
            .withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(active+60000)).toLong()
    }

    @Diagnostic @Test fun acrossProcesses() {
        requireSite()
        val step = arg.getString("recovery")
        Assume.assumeTrue(step in listOf("seed","reopen"))
        eventually("local lists") { Filters.loaded }
        if (step=="seed") {
            ui { it.visit("$local/antes-del-cierre") }
            waitPage("/antes-del-cierre")
            eval(current(),"document.cookie='anterior=si; path=/; max-age=1800';localStorage.privada='anterior'")
            ui { CookieManager.getInstance().flush(); it.newTab(true,"$local/apartar") }
            waitPage("/apartar")
            eval(current(),"document.cookie='otra=privada; path=/; max-age=1800';localStorage.test='aislada'")
            ui { it.closeTab(it.current) }
            eventually("private callback",35000) { ui { PrivateCleanup.waiting==0 } }
            val closed = staleCount()
            // Also exercise an orphan left by a process that never got onDestroy.
            ui {
                val name = PrivateCleanup.PREFIX+"test-interrupted"
                val orphan = ProfileStore.getInstance().getOrCreateProfile(name)
                orphan.cookieManager.setCookie(local,"orphan=test; Path=/; max-age=1800")
                orphan.cookieManager.flush()
                Assert.assertTrue(orphan.cookieManager.hasCookies())
            }
            Assert.assertTrue(staleCount()>closed)
            val untouched = Filters.status(privacy)!!.version
            val replacement = nextVersion(easy)
            val callback = CountDownLatch(1)
            val outcome = AtomicReference<RefreshResult>()
            ui {
                Filters.refresh(listOf(easy,spanish),{ source ->
                    val list = test.context.assets.open(source.key+".txt").bufferedReader().use { raw -> raw.readText() }
                    (list.replaceFirst(Regex("! Version: [0-9]+"),"! Version: "+nextVersion(source)) +
                        "\n||actualizacion.invalid^\n").toByteArray()
                }) { result -> outcome.set(result);callback.countDown() }
            }
            Assert.assertTrue(callback.await(90,TimeUnit.SECONDS))
            Assert.assertTrue(outcome.get().failed.isEmpty())
            Assert.assertEquals(replacement,Filters.status(easy)!!.version)
            Assert.assertEquals(Hit.AD,Filters.match(probe,local,"script","GET",Protection.ADS))
            Assert.assertTrue(file(easy).exists() && file(spanish).exists())
            file(spanish).writeBytes(file(spanish).readBytes().copyOf(200))
            val accepted = CountDownLatch(1)
            ui { it.store.startWipe { id -> if (id!=null) accepted.countDown() } }
            Assert.assertTrue("durable wipe",accepted.await(10,TimeUnit.SECONDS))
            Assert.assertTrue(prefs.edit().putInt("recoveryPid",Process.myPid()).putLong("versionTest",replacement)
                .putLong("untouchedTest",untouched).putInt("staleTest",staleCount()).commit())
            Log.i("BrumaCheck","SEED closedPending=$closed totalPending="+staleCount()+" wipe="+prefs.getBoolean("wipePending",false))
        } else {
            Assert.assertTrue(prefs.getInt("staleTest",0)>0)
            Assert.assertNotEquals(Process.myPid(),prefs.getInt("recoveryPid",-1))
            eventually("recovery completed",35000) { ui { !it.wiping && PrivateCleanup.verified } && staleCount()==0 }
            Assert.assertEquals(0,staleCount())
            Assert.assertFalse(ui { CookieManager.getInstance().hasCookies() })
            Assert.assertFalse(prefs.contains("wipePending"))
            val bundled = Properties()
            app.assets.open("rules.properties").use { bundled.load(it) }
            Assert.assertEquals(prefs.getLong("versionTest",0),Filters.status(easy)!!.version)
            Assert.assertEquals(prefs.getLong("untouchedTest",0),Filters.status(privacy)!!.version)
            Assert.assertEquals(bundled.getProperty(spanish.key).toLong(),Filters.status(spanish)!!.version)
            Assert.assertFalse(file(spanish).exists())
            Assert.assertEquals(Hit.AD,Filters.match(probe,local,"script","GET",Protection.ADS))
            Assert.assertEquals(Hit.AD,Filters.match("$local/banner-publicidad-prueba.jpg",local,"image","GET",3))
            ui { it.visit("$local/despues-del-cierre") }
            waitPage("/despues-del-cierre")
            Assert.assertEquals("null",eval(current(),"localStorage.getItem('privada')"))
            Log.i("BrumaCheck","REOPEN registered="+staleCount()+" verified="+ui { PrivateCleanup.verified }+
                " eraseRecovered=true updatedCache=true corruptCacheRecovered=true siblingUnchanged=true")
            // No synthetic local rule should survive this isolated test.
            AtomicFile(file(easy)).delete()
            prefs.edit().remove("recoveryPid").remove("versionTest").remove("untouchedTest").remove("staleTest").commit()
        }
    }
}
