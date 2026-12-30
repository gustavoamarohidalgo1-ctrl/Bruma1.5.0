package app.bruma.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.ServiceWorkerController
import android.webkit.WebStorage
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** AndroidX can defer deleting a profile already loaded in this process.
 * Keep only random profile identifiers in memory. A fresh process discovers
 * unfinished work from the profile registry, before opening any old profile. */
object PrivateCleanup {
    const val PREFIX = "bruma-private-"
    private val active = mutableSetOf<String>()
    private val removing = mutableSetOf<String>()
    private val pending = mutableSetOf<String>()
    private val incomplete = mutableSetOf<String>()
    private val main = Handler(Looper.getMainLooper())
    private var registryError = false
    val waiting get() = removing.size
    val remaining get() = pending.size
    val cleared get() = !registryError && incomplete.isEmpty() && removing.isEmpty()
    val verified get() = cleared && pending.isEmpty()

    fun summary(): String = when {
        waiting>0 -> "Borrando datos de la sesión cerrada…"
        registryError || incomplete.isNotEmpty() -> "No se pudo verificar el borrado. Se reintentará al iniciar."
        remaining>0 -> "Datos web borrados. Falta retirar el perfil de WebView al volver a iniciar el proceso."
        !Silence.profiles -> "Este WebView no admite perfiles independientes."
        else -> "Sin perfiles privados anteriores pendientes"
    }

    fun opened(name: String) { active.add(name) }

    fun retry() {
        runCatching {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
            val registry = ProfileStore.getInstance()
            val old = registry.allProfileNames.filter { it.startsWith(PREFIX) && it !in active && it !in removing }
            pending.retainAll(old.toSet())
            incomplete.retainAll(old.toSet())
            registryError = false
            old.forEach {
                if (it !in pending) incomplete.add(it)
                deleteIfPossible(it,registry)
            }
        }.onFailure { registryError = true }
    }

    private fun deleteIfPossible(id: String, registry: ProfileStore) {
        if (id in active || id in removing) return
        pending.add(id)
        // Never call getProfile here. Loading the old profile would prevent
        // deletion on providers which keep all loaded profiles in memory.
        val deleted = runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                // A false result is possible if another cleanup already removed it.
                registry.deleteProfile(id)
                id !in registry.allProfileNames
            } else {
                registryError = true
                false
            }
        }.getOrDefault(false)
        if (deleted) {
            pending.remove(id)
            incomplete.remove(id)
        }
    }

    fun close(context: Context, name: String, profile: Profile?) {
        active.remove(name)
        if (!removing.add(name)) return
        var completed = false
        fun finish(confirmed: Boolean) {
            if (completed) return
            completed = true
            removing.remove(name)
            pending.add(name)
            if (!confirmed) incomplete.add(name)
            runCatching {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                    deleteIfPossible(name,ProfileStore.getInstance())
                else registryError = true
            }
                .onFailure { registryError = true }
        }
        if (profile == null) { finish(false); return }
        // No page in this profile can be reused after the last tab closes.
        // A timeout marks this instance unverified instead of reporting success.
        val timeout = Runnable { finish(false) }
        main.postDelayed(timeout,30_000)
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                eraseSiteData(context,name,profile.webStorage,profile.cookieManager) { clean ->
                    main.removeCallbacks(timeout)
                    finish(clean)
                }
            } else {
                main.removeCallbacks(timeout)
                finish(false)
            }
        }.onFailure { main.removeCallbacks(timeout); finish(false) }
    }
}

/** The provider callback, cookie jar and enumerable storage must all agree.
 * No claim of instantaneous physical disk erasure is made. */
internal fun eraseSiteData(context: Context, profile: String?, storage: WebStorage,
                           cookies: CookieManager, done: (Boolean) -> Unit) {
    var inspected: Set<String>? = null
    val modern = WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)
    val main = Handler(Looper.getMainLooper())
    // WebStorage.deleteAllData() has no completion callback. Removal of the
    // cookie jar can finish before the storage backend: do not treat that
    // signal as success or failure for IndexedDB and the other web stores.
    val delays = longArrayOf(120,240,480,900,1500,2500,4000)
    fun checkAfterCallback(attempt: Int = 0, previouslyEmpty: Boolean = false) {
        runCatching {
            storage.getOrigins { origins ->
                // Legacy Cache Storage can keep an empty quota entry even after
                // an explicit deletion. Accept only origins checked directly in
                // the same profile, reporting zero bytes in two successive reads.
                val empty = runCatching {
                    origins!=null && !cookies.hasCookies() && origins.all { (key,item) ->
                        !modern && key is String && inspected?.contains(key)==true &&
                            (item as? WebStorage.Origin)?.usage==0L
                    }
                }.getOrDefault(false)
                when {
                    empty && (modern || previouslyEmpty) -> done(true)
                    modern || attempt>=delays.size -> done(false)
                    else -> main.postDelayed({ checkAfterCallback(attempt+1,empty) },delays[attempt])
                }
            }
        }.onFailure { done(false) }
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
        WebStorageCompat.deleteBrowsingData(storage) { checkAfterCallback() }
    } else {
        // Take the inventory before the legacy API can drop the origin list.
        storage.getOrigins { origins ->
            val known = origins?.keys?.filterIsInstance<String>()?.toSet()?.takeIf { it.size==origins.size }
            runCatching {
                storage.deleteAllData()
                cookies.removeAllCookies {
                    if (known==null) { done(false); return@removeAllCookies }
                    LegacySiteCleanup(context,profile) { cleaned ->
                        if (cleaned) {
                            inspected = known
                            runCatching { storage.deleteAllData(); checkAfterCallback() }.onFailure { done(false) }
                        } else done(false)
                    }.start(known)
                }
            }.onFailure { done(false) }
        }
    }
}

private class PrivateScope {
    val exceptions = ConcurrentHashMap<String,Int>()
    val counts = Counts()
    @Volatile var active = true
    fun policy(host: String): Int = exceptions[host] ?: Protection.ALL
    fun workerHit(hit: Hit) {
        if (!active) return
        counts.add(hit,true)
        Statistics.changed()
    }
}

class Profiles(private val store: Store, private val context: Context) {
    private var name: String? = null
    private var profile: Profile? = null
    @Volatile private var scope = PrivateScope()
    private var initialized = false
    val privateCounts get() = scope.counts

    fun prepare() {
        if (initialized) return
        initialized = true
        PrivateCleanup.retry()
        if (!Silence.supported) return
        runCatching {
            Filters.worker(ServiceWorkerController.getInstance(),store::policy) { Statistics.record(it,true) }
        }
    }

    fun session(): String? {
        if (!Silence.profiles) return null
        name?.let { return it }
        val candidate = PrivateCleanup.PREFIX + UUID.randomUUID()
        val isolated = scope
        var created: Profile? = null
        return runCatching {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return null
            val p = ProfileStore.getInstance().getOrCreateProfile(candidate)
            created = p
            PrivateCleanup.opened(candidate)
            Filters.worker(p.serviceWorkerController,isolated::policy,{ isolated.active },isolated::workerHit)
            profile = p
            name = candidate
            candidate
        }.getOrElse {
            isolated.active = false
            scope = PrivateScope()
            PrivateCleanup.close(context,candidate,created)
            null
        }
    }

    fun policy(host: String, privateMode: Boolean): Int =
        if (privateMode) scope.policy(host) else store.policy(host)

    fun setPolicy(host: String, privateMode: Boolean, mask: Int) {
        if (host.isBlank()) return
        if (!privateMode) store.setPolicy(host,mask)
        else if (mask==Protection.ALL) scope.exceptions.remove(host)
        else scope.exceptions[host] = mask
    }

    fun exceptions(privateMode: Boolean) =
        if (privateMode) scope.exceptions.keys.toSet() else store.exceptions()

    fun endSession() {
        scope.active = false
        scope.exceptions.clear()
        scope = PrivateScope()
        val old = name ?: return
        val previous = profile
        name = null
        profile = null
        PrivateCleanup.close(context,old,previous)
    }
}
