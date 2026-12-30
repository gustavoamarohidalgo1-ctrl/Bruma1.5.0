package app.bruma.browser

import androidx.core.content.edit
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.util.concurrent.Executors

data class Entry(val url: String, val title: String, val at: Long = System.currentTimeMillis(),
                 val home: Boolean = url.isEmpty(), val desktop: Boolean = false)

/** One serialized worker for the local library. A private visit is never passed here. */
class Library(context: Context) : SQLiteOpenHelper(context, "library.db", null, 1) {
    // A wipe in a recreated activity must wait for all earlier history writes.
    private companion object { val io = Executors.newSingleThreadExecutor() }
    private val main = Handler(Looper.getMainLooper())
    enum class Section(val table: String, val label: String) {
        MARKS("marks", "Favoritos"), HISTORY("history", "Historial")
    }

    override fun onCreate(db: SQLiteDatabase) {
        Section.entries.forEach {
            db.execSQL("CREATE TABLE ${it.table}(url TEXT PRIMARY KEY, title TEXT NOT NULL, stamp INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX ${it.table}_stamp ON ${it.table}(stamp DESC)")
        }
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun put(section: Section, entry: Entry, done: ((Boolean) -> Unit)? = null) {
        io.execute {
            val success = runCatching {
                val row = ContentValues().apply {
                    require(entry.url.length <= 8192 && Urls.http(entry.url)!=null)
                    put("url", entry.url)
                    put("title", entry.title.take(300))
                    put("stamp", entry.at)
                }
                writableDatabase.insertWithOnConflict(section.table, null, row, SQLiteDatabase.CONFLICT_REPLACE) != -1L
            }.getOrDefault(false)
            if (success && section == Section.HISTORY) {
                runCatching { writableDatabase.execSQL("DELETE FROM history WHERE rowid IN (SELECT rowid FROM history ORDER BY stamp DESC, rowid DESC LIMIT -1 OFFSET 1000)") }
            }
            if (done != null) main.post { done(success) }
        }
    }

    fun remove(section: Section, url: String?, done: (Boolean) -> Unit) {
        io.execute {
            val deleted = runCatching {
                if (url != null) writableDatabase.delete(section.table, "url=?", arrayOf(url))
                else writableDatabase.delete(section.table, null, null)
                url != null || readableDatabase.rawQuery("SELECT 1 FROM ${section.table} LIMIT 1",null).use { !it.moveToFirst() }
            }.getOrDefault(false)
            main.post { done(deleted) }
        }
    }

    fun read(section: Section, filter: String = "", limit: Int = 1000, offset: Int = 0,
             failed: (() -> Unit)? = null, done: (List<Entry>) -> Unit) {
        io.execute {
            val result = runCatching {
                val rows = mutableListOf<Entry>()
                val where = if (filter.isEmpty()) null else "instr(lower(title), lower(?))>0 OR instr(lower(url), lower(?))>0"
                val args = if (where == null) null else arrayOf(filter, filter)
                readableDatabase.query(section.table, arrayOf("url","title","stamp"), where, args,
                    null, null, "stamp DESC, rowid DESC", "${offset.coerceAtLeast(0)},${limit.coerceIn(1,1000)}").use { c ->
                    while (c.moveToNext()) rows += Entry(c.getString(0), c.getString(1), c.getLong(2))
                }
                rows
            }.getOrNull()
            main.post { if (result==null && failed!=null) failed() else done(result.orEmpty()) }
        }
    }
    fun shutdown() { io.execute { close() } }
}

class Store(context: Context) {
    val prefs = context.getSharedPreferences("bruma", Context.MODE_PRIVATE)
    val wiping get() = SessionWriter.blocked(prefs)
    fun startWipe(done: (String?) -> Unit) = SessionWriter.begin(prefs,done)
    fun endWipe(id: String, done: (Boolean) -> Unit) = SessionWriter.finish(prefs,id,done)
    var search: SearchEngine
        get() = SearchEngine.entries.firstOrNull { it.name == prefs.getString("search", "") } ?: SearchEngine.GOOGLE
        set(value) = prefs.edit { putString("search", value.name) }
    var restore: Boolean
        get() = prefs.getBoolean("restore", true)
        set(value) = SessionWriter.restore(prefs,value)
    var remember: Boolean
        get() = prefs.getBoolean("remember", true)
        set(value) = prefs.edit { putBoolean("remember", value) }
    var autoUpdate: Boolean
        get() = prefs.getBoolean("auto", true)
        set(value) = prefs.edit { putBoolean("auto", value) }
    // In 1.0.1 "allow" referred to ads and tracking together. Preserve the stated
    // ad exception. Tracking requires its own explicit user choice from 1.2 on.
    fun policy(host: String): Int = if (host.isBlank()) Protection.ALL else Protection.enabled(
        prefs.getStringSet("allow",null)?.contains(host) == true,
        prefs.getStringSet("allowTrackers",null)?.contains(host) == true
    )

    fun setPolicy(host: String, mask: Int) {
        if (wiping || host.isBlank()) return
        prefs.edit {
            for ((key, bit) in listOf("allow" to Protection.ADS, "allowTrackers" to Protection.TRACKERS)) {
                val sites = prefs.getStringSet(key,null).orEmpty().toMutableSet()
                if ((mask and bit) == 0) sites.add(host) else sites.remove(host)
                putStringSet(key,sites)
            }
        }
    }
    fun exceptions() = prefs.getStringSet("allow",null).orEmpty() +
        prefs.getStringSet("allowTrackers",null).orEmpty()
    fun clearExceptions() { prefs.edit { remove("allow"); remove("allowTrackers") } }

    fun saveSession(tabs: List<Entry>, active: Int) = SessionWriter.save(prefs,tabs,active)

    // Recreation can beat the worker. The pending snapshot obeys the same
    // validation as a disk read and only exists until the write is applied.
    fun loadSession(): List<Entry> {
        if (wiping || !restore) return emptyList()
        val snapshot = SessionWriter.pending() ?: return entries("tabs",true)
        return snapshot.tabs.map {
            if (Urls.http(it.url)==null) Entry("","") else it.copy(title=it.title.take(160))
        }
    }
    val active get() = if (!restore || wiping) 0 else SessionWriter.pending()?.active ?: prefs.getInt("active",0)
    private fun entries(key: String, allowHome: Boolean): List<Entry> = runCatching {
        val arr = JSONArray(prefs.getString(key,"[]"))
        val limit = if (allowHome) 48 else 12
        (0 until minOf(arr.length(),limit)).mapNotNull {
            val line = arr.optJSONArray(it)
                ?: return@mapNotNull if (allowHome) Entry("","") else null
            val url = line.optString(0,"")
            when {
                allowHome && url.isBlank() -> Entry("","")
                // The old two-column format clipped at exactly 8192 characters.
                // A potentially partial destination must never be reopened automatically.
                allowHome && line.length() == 2 && url.length == 8192 -> Entry("","")
                Urls.http(url) != null -> Entry(url,line.optString(1,"").take(160),home = line.optBoolean(2,false),
                    desktop = line.optBoolean(3,false))
                allowHome -> Entry("","")
                else -> null
            }
        }
    }.getOrElse { emptyList() }

    var sites: List<Entry>
        get() = if (prefs.contains("sites")) entries("sites",false) else listOf(
            Entry("https://www.google.com/","Google"), Entry("https://m.youtube.com/","YouTube"),
            Entry("https://es.wikipedia.org/","Wikipedia"), Entry("https://www.reddit.com/","Reddit")
        )
        set(value) {
            val arr = JSONArray()
            value.forEach { arr.put(JSONArray().put(it.url).put(it.title.take(32))) }
            prefs.edit { putString("sites",arr.toString()) }
        }
}
