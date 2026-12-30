package app.bruma.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FilterCacheTest {
    @Test fun failedActivationInterruptedWriteAndRenameRetainTheLastGoodVersion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(context.packageName.endsWith(".debug"))
        val dir=File(context.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdir())
        val list=FilterList.SPANISH
        val cache=FilterCache(dir,list)
        val old=FilterSnapshot(202601010001L,ByteArray(4096) { 1 })
        val next=FilterSnapshot(202601010002L,ByteArray(4096) { 2 })
        var engine=0
        fun activate(bytes: ByteArray): Boolean { engine=bytes[0].toInt();return true }
        fun restore() { assertEquals(old.version,cache.load(old.version,::activate)) }
        try {
            cache.replace(old,::activate,{ fail("primer guardado") })
            val installed=File(dir,list.cache)
            val previous=installed.readBytes()
            val partial=File(dir,list.cache+".candidate")
            partial.writeBytes(previous.copyOf(190))
            restore()
            assertFalse(partial.exists())
            assertEquals(1,engine)
            assertThrows(IllegalStateException::class.java) {
                cache.replace(next,{ false },{ fail("el motor rechazó el candidato") })
            }
            assertArrayEquals(previous,installed.readBytes())
            assertFalse(partial.exists())
            assertEquals(1,engine)
            assertThrows(IOException::class.java) {
                cache.replace(next,::activate,::restore) { _,_ ->
                    assertEquals(2,engine)
                    assertArrayEquals(previous,installed.readBytes())
                    throw IOException("publicación fallida")
                }
            }
            assertEquals(1,engine)
            assertArrayEquals(previous,installed.readBytes())
            // A full, valid candidate alone must never be loaded at startup.
            partial.outputStream().use { next.write(list,it) }
            restore()
            assertFalse(partial.exists())
            cache.replace(next,::activate,::restore)
            assertEquals(2,engine)
            assertEquals(next.version,FilterCache(dir,list).load(old.version,::activate))
            assertEquals(2,engine)
        } finally { dir.deleteRecursively() }
    }
}
