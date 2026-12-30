package app.bruma.browser

import android.webkit.WebView
import androidx.webkit.Navigation
import androidx.webkit.NavigationListener
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** The listener is optional. A stale completion cannot cancel a newer load,
 * even one going to the same URL. Classic providers retain an explicit Stop. */
internal class NavigationSignals private constructor(
    private val tab: Tab,
    private val web: WebView,
    private val unchanged: () -> Unit,
    private val samePage: (String) -> Unit
) : NavigationListener {
    private var active: Navigation? = null
    private var id: Long? = null

    override fun onNavigationStarted(navigation: Navigation) {
        if (tab.view!==web) return
        active = navigation
        id = tab.navigation.attempt?.takeIf { it.matches(navigation.url) }?.id
    }

    override fun onNavigationRedirected(navigation: Navigation) {
        if (active!=navigation || tab.view!==web || id!=tab.navigation.attempt?.id) return
        val target = Urls.http(navigation.url) ?: return
        tab.navigation = tab.navigation.redirect(target)
    }

    override fun onNavigationCompleted(navigation: Navigation) {
        val attempt = tab.navigation.attempt ?: return
        if (active!=navigation || tab.view!==web || id!=attempt.id || navigation.didCommitErrorPage()) return
        val url = Urls.http(navigation.url) ?: return
        if (!attempt.matches(url)) return
        val same = navigation.isSameDocument()
        if (navigation.didCommit() && !same) return
        val previous = tab.committed
        // Let DownloadListener deliver its own choice first. Do not interpret
        // a failed initial connection or TLS error as a successful empty load.
        if (previous==null && navigation.statusCode !in 204..205) return
        web.post {
            if (tab.view!==web || active!=navigation || tab.navigation.attempt?.id!=attempt.id ||
                tab.error!=null || previous!==tab.committed) return@post
            if (same && web.url==url) samePage(url)
            else if (!same && (previous==null || web.url==previous.url)) unchanged()
        }
    }

    fun close() {
        active = null
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.NAVIGATION_LISTENER))
                WebViewCompat.removeNavigationListener(web,this)
        }
    }

    companion object {
        fun attach(tab: Tab, web: WebView, unchanged: () -> Unit, samePage: (String) -> Unit): NavigationSignals? =
            runCatching {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.NAVIGATION_LISTENER)) return null
                NavigationSignals(tab,web,unchanged,samePage).also { WebViewCompat.addNavigationListener(web,it) }
            }.getOrNull()
    }
}
