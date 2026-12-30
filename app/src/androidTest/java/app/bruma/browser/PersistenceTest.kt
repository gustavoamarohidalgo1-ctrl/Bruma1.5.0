package app.bruma.browser

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Looper
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class PersistenceTest : PageScenario() {
    private fun <T> awaitValue(start: ((T)->Unit)->Unit): T {
        val done = CountDownLatch(1)
        val result = AtomicReference<T>()
        start { result.set(it); done.countDown() }
        assertTrue(done.await(15,TimeUnit.SECONDS))
        return result.get()
    }

    // Simulate a backend that changed the map but failed to confirm a write.
    private class FailedCommit(private val prefs: SharedPreferences) : SharedPreferences by prefs {
        override fun edit(): SharedPreferences.Editor {
            val delegate = prefs.edit()
            return object: SharedPreferences.Editor by delegate {
                override fun commit(): Boolean {
                    assertNotSame(Looper.getMainLooper(),Looper.myLooper())
                    delegate.apply()
                    return false
                }
            }
        }
    }

    @Test fun failedAcceptanceOrFinalWriteStaysBlockedUntilConfirmedRetry() {
        val store=ui { it.store }
        val failed=FailedCommit(store.prefs)
        assertNull(awaitValue<String?> { SessionWriter.begin(failed,it) })
        assertTrue(store.wiping)
        val first=awaitValue<String?> { store.startWipe(it) }!!
        assertFalse(awaitValue<Boolean> { SessionWriter.finish(failed,first,it) })
        assertTrue(store.wiping && store.prefs.getBoolean("wipePending",false))
        val second=awaitValue<String?> { store.startWipe(it) }!!
        assertNotEquals(first,second)
        assertFalse(awaitValue<Boolean> { store.endWipe(first,it) })
        assertTrue(store.wiping)
        ui { it.eraseAll() }
        eventually("limpieza tras reintento",35000) { ui { !it.wiping && it.overlay==null } }
        assertFalse(store.prefs.contains("wipeId"))
    }

    @Test fun queuedSessionCannotResurrectDuringWipeAndRecreation() {
        requireSite()
        val store=ui { it.store }
        // Pause the real serialized writer, exclusively in the debug APK.
        val io = SessionWriter::class.java.getDeclaredField("io").apply { isAccessible=true }
            .get(SessionWriter) as ExecutorService
        val waiting=CountDownLatch(1)
        val release=CountDownLatch(1)
        io.execute { waiting.countDown(); release.await(12,TimeUnit.SECONDS) }
        try {
            assertTrue(waiting.await(3,TimeUnit.SECONDS))
            ui { a ->
                store.restore=true
                store.saveSession(List(48) { Entry("$site/test-$it","Local") },31)
                assertEquals(48,store.loadSession().size)
                assertEquals(31,store.active)
                a.eraseAll()
                assertTrue(a.wiping)
                assertTrue("Preparando borrado" in labels(a.overlay))
                store.saveSession(listOf(Entry("$site/ignorar","Provisional")),0)
                assertTrue(store.loadSession().isEmpty())
            }
            scene.recreate()
            ui { a ->
                assertTrue(a.wiping && a.current.home && a.current.view==null)
                a.visit("$site/descartar")
                assertTrue(a.current.home)
            }
        } finally { release.countDown() }
        eventually("limpieza tras giro",35000) { ui { !it.wiping && it.overlay==null } }
        assertTrue(store.loadSession().all { it.home && it.url.isBlank() })
        assertFalse(store.prefs.getString("tabs","").orEmpty().contains(site))
        assertFalse(store.prefs.contains("wipePending"))
    }

    @Test fun turningOffRestorationInvalidatesEvenTheLargestSnapshot() {
        val store=ui { it.store }
        val pages=List(48) { Entry("$site/$it/".padEnd(Urls.MAX_ADDRESS,'x'),"Ejemplo") }
        ui {
            store.restore=true
            store.saveSession(pages,47)
            store.restore=false
            store.restore=true
        }
        assertTrue(store.loadSession().isEmpty())
        assertFalse(store.prefs.contains("tabs"))
        val next=Entry("$site/ok","Nueva")
        store.saveSession(listOf(next),0)
        eventually("única sesión válida") { store.prefs.getString("tabs","").orEmpty().contains("/ok") }
        assertEquals(listOf(next.url),store.loadSession().map { it.url })
    }

    @Test fun libraryRetainsNewestThousandOnTiesAndPaginatesAllBookmarks() {
        org.junit.Assume.assumeTrue(android.os.Build.HARDWARE=="ranchu")
        val lib=ui { it.library }
        val history=Library.Section.HISTORY
        val marks=Library.Section.MARKS
        val base="$site/prueba-empate/"
        val at=System.currentTimeMillis()+1000
        assertTrue(awaitValue<Boolean> { lib.remove(history,null,it) })
        for (i in 1..1002) {
            val page=Entry("$base$i","Ejemplo $i",at)
            lib.put(history,page)
            lib.put(marks,page)
        }
        fun rows(section: Library.Section,offset: Int)=
            awaitValue<List<Entry>> { lib.read(section,base,1000,offset,done=it) }
        val recent=rows(history,0)
        assertEquals(1000,recent.size)
        assertEquals(base+"1002",recent.first().url)
        assertEquals(base+"3",recent.last().url)
        assertTrue(rows(history,1000).isEmpty())
        val full=rows(marks,0)+rows(marks,1000)
        assertEquals(1002,full.map { it.url }.toSet().size)
        assertTrue(awaitValue<Boolean> { lib.remove(marks,null,it) })
        assertTrue(awaitValue<Boolean> { lib.remove(history,null,it) })
    }

    @Test fun pressureDropsPreviewsWithoutClosingAnyTab() {
        ui { a ->
            for (index in 1..47) a.tabs.add(Tab(false).apply {
                lastUse=index.toLong()
                thumbnail=createBitmap(24,16,Bitmap.Config.RGB_565)
            })
            a.trimPreviews()
            assertEquals(12,a.tabs.count { it.thumbnail!=null })
            assertTrue(a.tabs.last().thumbnail!=null)
            assertNull(a.tabs[1].thumbnail)
            a.trimPreviews(0)
            assertTrue(a.tabs.none { it.thumbnail!=null })
            assertEquals(48,a.tabs.size)
        }
    }
}
