package app.bruma.browser

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import org.json.JSONArray
import java.util.UUID
import java.util.concurrent.Executors

/** One queue shared by all activities. The UI hands over immutable, normal-only
 * entries. Never hold the lock while validating URLs, encoding JSON or waiting
 * for disk. A fence invalidates both queued work and work being encoded. */
internal object SessionWriter {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var latest: Snapshot? = null
    private var savedJson: String? = null
    private var dirty = false
    @Volatile private var fence: String? = null

    class Snapshot(val tabs: List<Entry>, val active: Int) {
        fun matches(other: Snapshot) = active==other.active && tabs.size==other.tabs.size &&
            tabs.indices.all { index ->
                val a = tabs[index]
                val b = other.tabs[index]
                a.url==b.url && a.title==b.title && a.home==b.home && a.desktop==b.desktop
            }
    }

    fun blocked(prefs: SharedPreferences) = fence!=null || prefs.getBoolean("wipePending",false)

    private fun invalidate() {
        latest = null
        savedJson = null
        dirty = false
    }

    fun restore(prefs: SharedPreferences, enabled: Boolean) = synchronized(lock) {
        if (!enabled) invalidate()
        prefs.edit {
            putBoolean("restore",enabled)
            if (!enabled) { remove("tabs"); remove("active") }
        }
    }

    fun pending(): Snapshot? = synchronized(lock) { latest.takeIf { dirty } }

    fun save(prefs: SharedPreferences, tabs: List<Entry>, active: Int) {
        val snapshot = Snapshot(tabs.take(48),active.coerceIn(0,(tabs.size-1).coerceIn(0,47)))
        synchronized(lock) {
            if (blocked(prefs)) return
            if (!prefs.getBoolean("restore",true) || tabs.isEmpty()) {
                invalidate()
                if (prefs.contains("tabs") || prefs.contains("active")) {
                    prefs.edit { remove("tabs"); remove("active") }
                }
                return
            }
            if (latest?.matches(snapshot)==true && (dirty ||
                    (prefs.getString("tabs",null)===savedJson && prefs.getInt("active",-1)==snapshot.active))) return
            latest = snapshot
            dirty = true
        }
        io.execute {
            if (synchronized(lock) { latest!==snapshot }) return@execute
            val json = JSONArray()
            snapshot.tabs.forEach {
                // Never turn a clipped or invalid address into another destination.
                val safe = Urls.http(it.url)
                json.put(JSONArray().put(safe.orEmpty()).put(if (safe==null) "" else it.title.take(160))
                    .put(it.home || safe==null).put(it.desktop))
            }
            val data = json.toString()
            synchronized(lock) {
                if (latest!==snapshot || blocked(prefs) || !prefs.getBoolean("restore",true)) return@execute
                prefs.edit { putString("tabs",data); putInt("active",snapshot.active) }
                savedJson = data
                dirty = false
            }
        }
    }

    // Invalidate on the caller's thread. Only a successful disk commit counts
    // as acceptance. A fresh ID also makes a retry write after a failed commit
    // (SharedPreferences can have updated memory even if writing failed).
    @android.annotation.SuppressLint("UseKtx") // KTX edit(commit=true) discards the result required here.
    fun begin(prefs: SharedPreferences, done: (String?) -> Unit) {
        val id = UUID.randomUUID().toString()
        synchronized(lock) {
            fence = id
            invalidate()
        }
        io.execute {
            val ok = runCatching {
                val edit = prefs.edit()
                edit.putBoolean("wipePending",true).putString("wipeId",id)
                    .remove("tabs").remove("active").remove("allow").remove("allowTrackers")
                edit.commit()
            }.getOrDefault(false)
            main.post { done(id.takeIf { ok && fence==id }) }
        }
    }

    fun finish(prefs: SharedPreferences, id: String, done: (Boolean) -> Unit) {
        io.execute {
            val ok = runCatching {
                if (fence!=id || prefs.getString("wipeId",null)!=id) return@runCatching false
                val edit = prefs.edit()
                edit.remove("wipePending").remove("wipeId")
                val removed = runCatching { edit.commit() }.getOrDefault(false)
                if (!removed) {
                    val retry = prefs.edit()
                    retry.putBoolean("wipePending",true).putString("wipeId",id)
                    if (!retry.commit()) return@runCatching false
                }
                removed
            }.getOrDefault(false)
            main.post {
                val finished = ok && id==fence
                if (finished) fence = null
                done(finished)
            }
        }
    }
}
