package app.bruma.browser

import org.junit.Assert.*
import org.junit.Test

class NavigationStateTest {
    private val a = PageContext("https://a.example/uno")
    private val state = NavigationState(a).begin(7,"https://b.example/dos",true)

    @Test fun ambiguousResourceNeverInheritsASiteException() {
        assertNull(state.owner(null))
        assertNull(state.owner("https://other.example/"))
        assertNull(state.owner("https://a.example.invalid/"))
        assertNull(state.owner("http://a.example/"))
        assertNull(state.owner("https://a.example:444/"))
        assertSame(a,state.owner("https://a.example/"))
        assertSame(state.attempt!!.target,state.owner("https://b.example/"))
    }

    @Test fun redirectPreservesAttemptAndCancelPreservesPage() {
        a.stats.add(Hit.AD,"test.invalid")
        val next=state.redirect("https://c.example/").redirect("https://final.example/")
        assertEquals(7L,next.attempt!!.id)
        assertSame(state.attempt!!.target.stats,next.attempt!!.target.stats)
        assertSame(a,next.page)
        val cancel=next.copy(attempt=null)
        assertEquals(1L,cancel.page.stats.counts.ads)
        assertEquals(1,cancel.page.stats.hosts["test.invalid"])
        assertFalse(cancel.includes(next.attempt!!.target.stats))
    }

    @Test fun commitPublishesOnlyTheDestinationCounters() {
        val target=state.attempt!!.target
        target.stats.add(Hit.TRACKER,"b.example")
        val committed=state.commit(target.url,false)
        a.stats.add(Hit.AD,"a.example")
        assertFalse(committed.includes(a.stats))
        assertTrue(committed.includes(target.stats))
        assertEquals(0L,committed.page.stats.counts.ads)
        assertEquals(1L,committed.page.stats.counts.trackers)
        assertEquals(mapOf("b.example" to 1),committed.page.stats.hosts)
    }

    @Test fun sameDocumentKeepsItsStatsButReloadOwnsEarlyHits() {
        val fragment=state.commit(a.url+"#parte",true)
        assertSame(a.stats,fragment.page.stats)
        val reload=fragment.begin(8,fragment.page.url,true)
        assertSame(reload.attempt!!.target,reload.owner(null))
        assertNotSame(a.stats,reload.attempt!!.target.stats)
        val another=reload.begin(9,"https://a.example/tres",true)
        assertSame(fragment.page,another.owner(a.url))
        assertSame(another.attempt!!.target,another.owner("https://a.example/tres"))
        assertFalse(another.includes(reload.attempt!!.target.stats))
    }

    @Test fun earlyReplacementRequiresAnObservedEntryAndTheCorrectOrigin() {
        val url = "https://b.example/dos"
        val path = "https://b.example/ruta"
        assertSame(state,state.history(url,url))
        val started = state.copy(attempt=state.attempt!!.copy(started=true))
        assertSame(started,started.history(path,path))
        val initial = started.history(url,path)
        assertSame(initial,initial.history(path,"https://b.example/distinta"))
        for (other in listOf("http://b.example/ruta","https://b.example:444/ruta","https://b.example.invalid/ruta")) {
            assertSame(initial,initial.history(other,other))
        }
        val route = initial.history(path,path)
        assertEquals(path,route.attempt!!.target.url)
        assertSame(state.attempt.target.stats,route.attempt.target.stats)
        assertSame(a,route.page)
        assertFalse(route.redirect("https://c.example/").attempt!!.historySeen)
    }

    @Test fun capsHostListWhileCountingAllRequests() {
        repeat(500) { a.stats.add(Hit.AD,"site$it.example") }
        a.stats.add(Hit.TRACKER,"site0.example")
        a.stats.add(Hit.POPUP,"popup.example")
        assertEquals(40,a.stats.hosts.size)
        assertEquals(2,a.stats.hosts["site0.example"])
        assertEquals(501L,a.stats.counts.requests)
        assertEquals(1L,a.stats.counts.popups)
    }
}
