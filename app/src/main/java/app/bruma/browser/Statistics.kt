package app.bruma.browser

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit

/** Main-thread aggregation. Only totals for the regular profile are flushed to disk.
 * No names, origins, URLs or per-visit records enter this class. */
object Statistics {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private val observers = mutableSetOf<() -> Unit>()
    private var dirty = false
    private var scheduled = false
    private val batch = Runnable { flush() }
    var normal = Counts()
        private set

    fun open(settings: SharedPreferences) {
        if (::prefs.isInitialized) return
        prefs = settings
        normal = Counts(
            ads = prefs.getLong("hitsAd",0), trackers = prefs.getLong("hitsTracker",0),
            popups = prefs.getLong("popups",0), legacy = prefs.getLong("ads",0),
            backgroundAds = prefs.getLong("workerAd",0), backgroundTrackers = prefs.getLong("workerTracker",0)
        )
    }

    fun subscribe(callback: () -> Unit) { observers.add(callback) }
    fun unsubscribe(callback: () -> Unit) { observers.remove(callback) }

    fun record(hit: Hit, worker: Boolean = false) {
        normal.add(hit,worker)
        dirty = true
        changed()
    }

    fun changed() {
        if (!scheduled) {
            scheduled = true
            main.postDelayed(batch,350)
        }
    }

    fun flush() {
        main.removeCallbacks(batch)
        val notify = scheduled
        scheduled = false
        if (dirty) {
            dirty = false
            prefs.edit {
                putLong("hitsAd",normal.ads); putLong("hitsTracker",normal.trackers)
                putLong("popups",normal.popups); putLong("ads",normal.legacy)
                putLong("workerAd",normal.backgroundAds); putLong("workerTracker",normal.backgroundTrackers)
            }
        }
        if (notify) observers.toList().forEach { it() }
    }
    fun reset() {
        normal = Counts()
        dirty = true
        scheduled = true
        flush()
    }
}
