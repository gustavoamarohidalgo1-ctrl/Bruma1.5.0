package app.bruma.browser

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import org.json.JSONObject

/** One visible page at a time. No callbacks or native results from a previous
 * document can write CSS to a new one, even when the URL is the same. */
internal class DynamicStyles(private val profiles: Profiles) {
    private val main = Handler(Looper.getMainLooper())
    private var sequence = 0L
    private var active: Session? = null

    fun stop(tab: Tab) {
        if (active?.tab !== tab) return
        active = null
        main.removeCallbacksAndMessages(null)
    }
    fun pause(tab: Tab) {
        val previous = active?.takeIf { it.tab===tab } ?: return
        stop(tab)
        if (previous.mask==0 || tab.view!==previous.web) return
        previous.web.evaluateJavascript("""
            (() => { const s=${previous.handle};
              if(s && s.key===${previous.id} && typeof s.pause==='function') s.pause();
            })()
        """.trimIndent(),null)
    }

    fun show(tab: Tab) {
        val web = tab.view ?: return
        if (tab.paused || tab.home || tab.error != null || Filters.observerScript.isBlank()) return
        val url = Urls.http(web.url) ?: return
        if (url!=tab.source) return
        val mask = profiles.policy(Urls.host(url),tab.privateMode)
        if (active?.matches(tab,web,url,mask)==true) return
        main.removeCallbacksAndMessages(null)
        Session(tab,web,url,mask,++sequence).also { active=it; it.read(true) }
    }

    private inner class Session(
        val tab: Tab, val web: WebView, val url: String, val mask: Int, val id: Long
    ) {
        val doc = tab.navigation.page.stats
        val revision = Filters.revision
        val location = JSONObject.quote(url)
        val handle = "window[Symbol.for('bruma.styles.2')]"
        var burst = 0
        var missed = 0
        fun matches(t:Tab,w:WebView,u:String,m:Int) = tab===t && web===w && u==url &&
            t.navigation.page.stats===doc && mask==m && revision==Filters.revision

        fun current(): Boolean {
            if (active!==this || tab.view!==web || tab.navigation.page.stats!==doc || tab.paused || tab.home || tab.error!=null)
                return false
            if (web.url != url || profiles.policy(Urls.host(url),tab.privateMode)!=mask || revision!=Filters.revision) {
                stop(tab)
                show(tab)
                return false
            }
            return true
        }
        fun read(start: Boolean) {
            if (!current()) return
            val cmd = if (start) "${Filters.observerScript}($id,$location,$mask,$revision)"
                else "(function(){const s=$handle;return s && s.key===$id ? s.drain() : null;})()"
            web.evaluateJavascript(cmd) { result ->
                if (!current() || mask==0) return@evaluateJavascript
                if (result==null || result=="null") {
                    // The DOM might not exist at commit time, or a site replaced it.
                    // Retry a few times without a busy loop on unsupported documents.
                    if (++missed <= 4) main.postDelayed({ read(true) },missed*350L)
                    else active = null
                    return@evaluateJavascript
                }
                missed=0
                val idle = result == "\"idle\""
                if (!start && (idle || result=="\"more\"")) {
                    schedule(idle)
                    return@evaluateJavascript
                }
                Filters.selectors(url,result,mask,start) { data ->
                    if (!current()) return@selectors
                    if (data!=null && data!="[]") {
                        val quoted = JSONObject.quote(data)
                        web.evaluateJavascript("""
                            (() => {const s=$handle;
                              if(location.href===$location && s && s.key===$id) s.apply(JSON.parse($quoted));
                            })()
                        """.trimIndent(),null)
                    }
                    schedule(idle && !start)
                }
            }
        }
        fun schedule(idle:Boolean) {
            burst = if (idle) 0 else burst+1
            val delay = when {
                idle -> 1150L
                burst > 25 -> 350L
                else -> 65L
            }
            main.postDelayed({ read(false) },delay)
        }
    }
}
