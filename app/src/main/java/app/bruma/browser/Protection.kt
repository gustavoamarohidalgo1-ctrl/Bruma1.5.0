package app.bruma.browser

/** Stable ABI with the native matcher. A request contributes at most one hit. */
object Protection {
    const val ADS = 1
    const val TRACKERS = 2
    const val ALL = ADS or TRACKERS
    fun enabled(skipAds: Boolean, skipTrackers: Boolean): Int =
        (if (skipAds) 0 else ADS) or (if (skipTrackers) 0 else TRACKERS)
}

enum class Hit { AD, TRACKER, POPUP }

data class Counts(
    var ads: Long = 0, var trackers: Long = 0, var popups: Long = 0,
    var backgroundAds: Long = 0, var backgroundTrackers: Long = 0,
    val legacy: Long = 0
) {
    val requests get() = ads + trackers + legacy
    val workers get() = backgroundAds + backgroundTrackers
    fun add(kind: Hit, worker: Boolean = false) {
        when (kind) {
            Hit.AD -> { ads++; if (worker) backgroundAds++ }
            Hit.TRACKER -> { trackers++; if (worker) backgroundTrackers++ }
            Hit.POPUP -> popups++
        }
    }
}

/** A scripted window never obtains a WebViewTransport. Only a fresh user gesture on
 * a network anchor in the visible document may be converted to a normal tab. */
class PopupGate {
    private var last = -1L
    fun accept(now: Long, visible: Boolean, gesture: Boolean, dialog: Boolean, anchor: Boolean): Boolean {
        if (!visible || !gesture || dialog || !anchor) return false
        if (last >= 0 && now - last in 0L until 750L) return false
        last = now
        return true
    }
}
