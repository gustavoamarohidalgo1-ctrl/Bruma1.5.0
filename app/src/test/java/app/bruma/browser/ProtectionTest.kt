package app.bruma.browser

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class ProtectionTest {
    @Test fun independentPermissions() {
        assertEquals(Protection.ALL,Protection.enabled(false,false))
        assertEquals(Protection.ADS,Protection.enabled(false,true))
        assertEquals(Protection.TRACKERS,Protection.enabled(true,false))
        assertEquals(0,Protection.enabled(true,true))
    }
    @Test fun oneCountPerRequestIncludingWorkersAndLegacy() {
        val totals = Counts(legacy=21)
        totals.add(Hit.AD)
        totals.add(Hit.TRACKER,true)
        totals.add(Hit.AD,true)
        totals.add(Hit.POPUP)
        assertEquals(24L,totals.requests)
        assertEquals(1L,totals.popups)
        assertEquals(2L,totals.workers)
        assertEquals(2L,totals.ads)
        assertEquals(1L,totals.trackers)
    }
    @Test fun rejectUnsolicitedAndRepeatedWindows() {
        val gate=PopupGate()
        assertFalse(gate.accept(1000,false,true,false,true))
        assertFalse(gate.accept(1000,true,false,false,true))
        assertFalse(gate.accept(1000,true,true,true,true))
        assertFalse(gate.accept(1000,true,true,false,false))
        assertTrue(gate.accept(1000,true,true,false,true))
        assertFalse(gate.accept(1001,true,true,false,true))
        assertFalse(gate.accept(1749,true,true,false,true))
        assertTrue(gate.accept(1750,true,true,false,true))
    }
    @Test fun independentRetries() {
        val day = 86_400_000L
        val now = 100*day
        assertTrue(FilterList.SPANISH.due(now,now-day,0))
        assertFalse(FilterList.EASY.due(now,now-day,0))
        assertTrue(FilterList.EASY.due(now,now-day*4,0))
        assertFalse(FilterList.PRIVACY.due(now,now-day*5,now-1000))
        assertTrue(FilterList.PRIVACY.due(now,now-day*5,now-day/4))
        assertTrue(FilterList.PRIVACY.due(now,now+day,now+day))
    }
    @Test fun rejectedCacheCannotMasqueradeAsOtherListOrVersion() {
        val sample=ByteArray(8192) { it.toByte() }
        val saved=ByteArrayOutputStream().apply {
            FilterSnapshot(202612291604L,sample).write(FilterList.EASY,this)
        }.toByteArray()
        fun read(buffer:ByteArray,list:FilterList=FilterList.EASY,min:Long=202612291604L) =
            FilterSnapshot.read(list,min,buffer.inputStream())
        assertArrayEquals(sample,read(saved).data)
        assertTrue(runCatching { read(saved,FilterList.SPANISH) }.isFailure)
        assertTrue(runCatching { read(saved,min=202612301200L) }.isFailure)
        assertTrue(runCatching { read(saved.copyOf(1250)) }.isFailure)
        assertTrue(runCatching { read(saved+1.toByte()) }.isFailure)
        val changed=saved.copyOf().also { it[300]=42 }
        assertTrue(runCatching { read(changed) }.isFailure)
    }
    @Test fun publisherLabelsAndVersionRollback() {
        val header = "[Adblock Plus 2.0]\n! Title: EasyList Spanish\n! Version: 202612291632\n"
        val list=(header+"||anuncio.example^\n".repeat(3000)).toByteArray()
        val active=202612291632L
        assertEquals(active, FilterList.SPANISH.validate(list,active))
        assertTrue(runCatching { FilterList.SPANISH.validate(list,active+1) }.isFailure)
        val wrong=String(list).replace("EasyList Spanish","EasyPrivacy").toByteArray()
        assertTrue(runCatching { FilterList.SPANISH.validate(wrong,0) }.isFailure)
        assertTrue(runCatching { FilterList.versionTime(202613402012L) }.isFailure)
        assertTrue(runCatching { FilterList.SPANISH.validate(header.toByteArray(),0) }.isFailure)
        for (text in listOf(header+"! empty line example\n".repeat(3500),
            String(list)+"\u0000",String(list).replace("! Title:","! Title: Other\n! Title:"))) {
            assertTrue(runCatching { FilterList.SPANISH.validate(text.toByteArray(),0) }.isFailure)
        }
    }
}
