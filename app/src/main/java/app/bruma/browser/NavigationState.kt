package app.bruma.browser

/** These objects are updated on the UI thread only. Filtering threads use the
 * reference for attribution and never inspect the mutable counters. */
class PageStats {
    val counts = Counts()
    val hosts = linkedMapOf<String,Int>()

    fun add(kind: Hit, host: String?) {
        counts.add(kind)
        if (kind!=Hit.POPUP && !host.isNullOrBlank() && host.length<=253 &&
            (hosts.size<40 || host in hosts)) hosts[host] = (hosts[host] ?: 0) + 1
    }
}

internal data class PageContext(val url: String, val stats: PageStats = PageStats()) {
    val host = Urls.host(url)
    private val origin = url.substringBefore("://") + "://" + Urls.authority(url)
    fun refersTo(ref: String) = ref.startsWith("$origin/",ignoreCase=true) || ref.equals(origin,true)
}

internal data class Attempt(
    val id: Long,
    val target: PageContext,
    val issued: Boolean = false,
    val started: Boolean = false,
    val historySeen: Boolean = false
) {
    fun matches(url: String) = Urls.sameDestination(target.url,url)
}

/** A single volatile publication pairs the document still executing with its
 * possible replacement. A redirect changes the target, never the attempt ID. */
internal data class NavigationState(
    val page: PageContext = PageContext(""),
    val attempt: Attempt? = null
) {
    fun begin(id: Long, url: String, issued: Boolean) =
        copy(attempt=Attempt(id,PageContext(url),issued))
    fun redirect(url: String): NavigationState {
        val next = attempt ?: return this
        return copy(attempt=next.copy(target=next.target.copy(url=url),historySeen=false))
    }
    // A script can replace the path before the first frame. The provider
    // first reports the original history entry, even when WebView.url has
    // advanced. No other origin, unstarted attempt or stale URL may retarget it.
    fun history(url: String, visible: String?): NavigationState {
        val next = attempt?.takeIf { it.started } ?: return this
        if (next.matches(url)) return copy(attempt=next.copy(historySeen=true))
        if (!next.historySeen || url!=visible || !next.target.refersTo(url)) return this
        return copy(attempt=next.copy(target=next.target.copy(url=url)))
    }
    fun commit(url: String, sameDocument: Boolean): NavigationState {
        val target = if (sameDocument) page else attempt?.target ?: page
        return NavigationState(target.copy(url=url))
    }

    // A Referer can help attribute a request but never supplies a new site or
    // grants its own exception. If owners differ and neither is identifiable,
    // apply the union of both protections and count the hit in totals only.
    fun owner(ref: String?): PageContext? {
        val loading = attempt ?: return page
        val next = loading.target
        // During a reload the new page can issue subresources before
        // WebView dispatches onPageStarted on the main thread.
        if (page.url.isEmpty() || (loading.issued && page.url==next.url)) return next
        if (!ref.isNullOrBlank()) {
            val oldRef = page.refersTo(ref)
            val newRef = next.refersTo(ref)
            if (oldRef!=newRef) return if (oldRef) page else next
            if (oldRef) {
                val exactOld = ref==page.url.substringBefore('#')
                val exactNew = ref==next.url.substringBefore('#')
                if (exactOld!=exactNew) return if (exactOld) page else next
            }
        }
        if (page.host!=next.host) return null
        return if (loading.started) next else page
    }

    fun includes(stats: PageStats) = page.stats===stats || attempt?.target?.stats===stats
}
