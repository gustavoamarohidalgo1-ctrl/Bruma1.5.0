package app.bruma.browser

import android.content.Context
import android.content.res.AssetManager
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.core.content.edit
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

internal object RulesNative {
    init { System.loadLibrary("bruma") }
    external fun install(slot: Int, binary: ByteArray): Boolean
    external fun compile(slot: Int, source: ByteArray): ByteArray?
    external fun classify(url: String, page: String, kind: String, method: String, mask: Int): Int
    external fun selectors(url: String, tokens: String, mask: Int = Protection.ALL, base: Boolean = true): String?
}

data class ListStatus(val version: Long, val checked: Long, val attempted: Long, val failed: Boolean)
data class RefreshResult(val succeeded: Set<FilterList>, val failed: Set<FilterList>)

object Filters {
    private val main = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    // Slow or unavailable servers cannot hold up the other publishers. Only
    // one list is compiled at a time to bound memory on low-end Android phones.
    private val network = Executors.newFixedThreadPool(FilterList.entries.size)
    private val requests = mutableMapOf<FilterList,MutableList<(Boolean)->Unit>>()
    private val css = Executors.newSingleThreadExecutor()
    private val callbacks = mutableListOf<() -> Unit>()
    private val statuses = ConcurrentHashMap<FilterList,ListStatus>()
    @Volatile var loaded = false
        private set
    @Volatile var revision = 0L
        private set
    var initialized = false
        private set
    val updating get() = requests.isNotEmpty()
    fun updating(source: FilterList) = source in requests
    private var started = false
    private lateinit var store: Store
    private lateinit var assets: AssetManager
    private lateinit var directory: File
    private val updateObservers = mutableSetOf<() -> Unit>()
    fun observeUpdates(callback: () -> Unit) { updateObservers.add(callback) }
    fun forgetUpdates(callback: () -> Unit) { updateObservers.remove(callback) }
    private fun notifyUpdates() { updateObservers.toList().forEach { it() } }
    var observerScript = ""
        private set

    fun status(source: FilterList) = statuses[source]
    private val bundledVersions = mutableMapOf<FilterList,Long>()

    fun open(context: Context, done: () -> Unit) {
        if (initialized) { done(); return }
        callbacks += done
        if (started) return
        started = true
        val app = context.applicationContext
        assets = app.assets
        directory = app.noBackupFilesDir
        store = Store(app)
        Statistics.open(store.prefs)
        disk.execute {
            val versions = Properties()
            runCatching {
                assets.open("rules.properties").use { versions.load(it) }
                observerScript = assets.open("cosmetics.js").bufferedReader().use { it.readText() }
            }
            for (source in FilterList.entries) {
                runCatching {
                    val bundled = versions.getProperty(source.key).toLong()
                    bundledVersions[source] = bundled
                    openList(source,bundled)
                }
            }
            loaded = statuses.size == FilterList.entries.size
            if (loaded) {
                // 1.0.1's combined binary cannot express independent permissions.
                AtomicFile(File(directory,"bruma-adblock-14-es.bin")).delete()
                store.prefs.edit { remove("listsDate"); remove("listsAttempt") }
            }
            main.post {
                initialized = true
                callbacks.toList().also { callbacks.clear() }.forEach { it() }
                checkDue()
                notifyUpdates()
            }
        }
    }

    private fun openList(source: FilterList, bundled: Long) {
        val cached = FilterCache(directory,source).load(bundled) { RulesNative.install(source.slot,it) }
        val key = source.versionKey
        if (cached == null) {
            assets.open(source.asset).use { check(RulesNative.install(source.slot,it.readBytes())) }
        }
        val version = cached ?: bundled
        val same = store.prefs.getLong("$key.version",0) == version
        statuses[source] = ListStatus(version,
            if (same) store.prefs.getLong("$key.checked",0) else 0L,
            if (same) store.prefs.getLong("$key.attempt",0) else 0L,
            same && store.prefs.getBoolean("$key.failure",false))
    }

    fun checkDue() {
        if (!initialized || !store.autoUpdate) return
        val now = System.currentTimeMillis()
        val due = FilterList.entries.filter { list ->
            val current = statuses[list]
            val last = current?.checked?.takeIf { it>0 } ?: current?.let { FilterList.versionTime(it.version) } ?: 0
            val attempt = current?.attempted ?: store.prefs.getLong("${list.versionKey}.attempt",0)
            !updating(list) && list.due(now,last,attempt)
        }
        if (due.isNotEmpty()) refresh(due) {}
    }

    /** Each publisher has independent scheduling, validation, binary and rollback. */
    internal fun refresh(
        requested: List<FilterList> = FilterList.entries,
        fetch: (FilterList) -> ByteArray = ::download,
        done: (RefreshResult) -> Unit
    ) {
        val sources = requested.distinct()
        if (!initialized || sources.isEmpty()) { done(RefreshResult(emptySet(),sources.toSet())); return }
        val succeeded = linkedSetOf<FilterList>()
        val failed = linkedSetOf<FilterList>()
        val wasUpdating = updating
        sources.forEach { source ->
            val listeners = requests.getOrPut(source) { mutableListOf() }
            listeners.add { success ->
                if (success) succeeded += source else failed += source
                if (succeeded.size+failed.size==sources.size) done(RefreshResult(succeeded,failed))
            }
            if (listeners.size==1) network.execute {
                val bytes = runCatching { fetch(source) }.getOrNull()
                disk.execute {
                    val success = runCatching { applyList(source,bytes) }.getOrDefault(false)
                    main.post {
                        val complete = requests.remove(source).orEmpty()
                        if (!updating) notifyUpdates()
                        complete.forEach { it(success) }
                    }
                }
            }
        }
        if (!wasUpdating) notifyUpdates()
    }

    private fun applyList(source: FilterList, bytes: ByteArray?): Boolean {
        val previous = statuses[source]
        val now = System.currentTimeMillis()
        val key = source.versionKey
        val version = runCatching {
            requireNotNull(bytes)
            val next = source.validate(bytes,previous?.version ?: 0)
            if (next != previous?.version) {
                val binary = requireNotNull(RulesNative.compile(source.slot,bytes))
                val bundled = requireNotNull(bundledVersions[source])
                FilterCache(directory,source).replace(FilterSnapshot(next,binary),
                    install={ RulesNative.install(source.slot,it) },
                    restore={ openList(source,bundled) })
                revision++
            }
            next
        }.getOrNull()
        if (version == null) {
            statuses[source]?.let { statuses[source] = it.copy(attempted=now,failed=true) }
        } else statuses[source] = ListStatus(version,now,now,false)
        store.prefs.edit {
            putLong("$key.version",statuses[source]?.version ?: 0)
            putLong("$key.attempt",now)
            putBoolean("$key.failure",version==null)
            putLong("$key.checked",statuses[source]?.checked ?: 0L)
        }
        loaded = statuses.size == FilterList.entries.size
        return version!=null
    }

    private fun download(source: FilterList): ByteArray {
        val connection = URL(source.url).openConnection() as HttpsURLConnection
        try {
            val deadline = android.os.SystemClock.elapsedRealtime()+60_000
            connection.connectTimeout = 12_000
            connection.readTimeout = 25_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("User-Agent","Bruma/${BuildConfig.VERSION_NAME} Android")
            check(connection.responseCode == 200)
            val declared = connection.contentLengthLong
            require(declared <= FilterList.MAX_SOURCE)
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(32768)
                while (true) {
                    check(android.os.SystemClock.elapsedRealtime() < deadline)
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(output.size()+n <= FilterList.MAX_SOURCE)
                    output.write(buffer,0,n)
                }
            }
            if (declared >= 0 && connection.contentEncoding == null) require(output.size().toLong() == declared)
            return output.toByteArray()
        } finally { connection.disconnect() }
    }

    fun match(url: String, source: String, type: String, method: String, mask: Int): Hit? {
        if (!loaded || mask==0 || url.length > Urls.MAX_ADDRESS || !url.startsWith("http",true)) return null
        return when (RulesNative.classify(url,source.take(Urls.MAX_ADDRESS),type,method,mask)) {
            Protection.ADS -> Hit.AD
            Protection.TRACKERS -> Hit.TRACKER
            else -> null
        }
    }

    fun blockedResponse() = WebResourceResponse("text/plain","UTF-8",204,"No Content",
        mapOf("Cache-Control" to "no-store"),ByteArrayInputStream(ByteArray(0)))

    /** Worker requests are counted separately. They may outlive the initiating tab. */
    fun worker(controller: ServiceWorkerController, policy: (String) -> Int, alive: () -> Boolean = { true }, blocked: (Hit) -> Unit) {
        controller.serviceWorkerWebSettings.apply {
            allowContentAccess = false
            allowFileAccess = false
        }
        controller.setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                if (!alive() || !loaded) return blockedResponse()
                if (request.isForMainFrame) return null
                val url = request.url.toString()
                val headers = request.requestHeaders
                fun header(key: String) = headers.entries.firstOrNull { it.key.equals(key,true) }?.value
                val source = Urls.http(header("Referer")) ?: Urls.http(header("Origin")) ?: ""
                val kind = match(url,source,Urls.resourceType(url,headers),request.method,policy(Urls.host(source)))
                    ?: return null
                main.post { blocked(kind) }
                return blockedResponse()
            }
        })
    }

    // Off the WebView thread. No markup or page-provided JavaScript is evaluated natively.
    fun selectors(url: String, json: String?, mask: Int, base: Boolean, done: (String?) -> Unit) {
        css.execute {
            val result = runCatching {
                val tokens = if (json!=null && json.length<=512_000 && json.startsWith('"')) JSONTokener(json).nextValue() as? String else null
                if (tokens==null && !base) null
                else RulesNative.selectors(url,tokens ?: "[[],[]]",mask,base)
            }.getOrNull()
            main.post { done(result) }
        }
    }
}
