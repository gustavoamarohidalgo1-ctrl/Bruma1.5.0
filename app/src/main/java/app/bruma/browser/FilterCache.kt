package app.bruma.browser

import android.system.Os
import android.util.AtomicFile
import java.io.File

/** Only called by the serialized filter worker. The current file remains the
 * recovery point until the exact, reread bytes have passed native validation. */
internal class FilterCache(directory: File, private val source: FilterList) {
    private val current = File(directory,source.cache)
    private val candidate = File(directory,source.cache+".candidate")

    fun load(minimum: Long, install: (ByteArray) -> Boolean): Long? {
        // An interrupted preparation is never permission to promote the file.
        candidate.delete()
        val cache = AtomicFile(current)
        val version = runCatching {
            val saved = cache.openRead().use { FilterSnapshot.read(source,minimum,it) }
            check(install(saved.data))
            saved.version
        }.getOrNull()
        if (version==null) cache.delete()
        return version
    }

    fun replace(
        snapshot: FilterSnapshot,
        install: (ByteArray) -> Boolean,
        restore: () -> Unit,
        publish: (File,File) -> Unit = { from,to -> Os.rename(from.path,to.path) }
    ) {
        try {
            candidate.outputStream().use { stream ->
                snapshot.write(source,stream)
                stream.fd.sync()
            }
            val saved = candidate.inputStream().use { FilterSnapshot.read(source,snapshot.version,it) }
            check(saved.version==snapshot.version && saved.data.contentEquals(snapshot.data))
            // Native install builds and tests a separate engine first. A false
            // result keeps the previous engine and leaves its file untouched.
            check(install(saved.data))
            try {
                // Both files live in the same app-private directory.
                publish(candidate,current)
            } catch (failure: Throwable) {
                restore()
                throw failure
            }
        } finally {
            candidate.delete()
        }
    }
}
