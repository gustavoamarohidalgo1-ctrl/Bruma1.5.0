package app.bruma.browser

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

enum class FilterList(
    val slot: Int, val key: String, val title: String, val url: String,
    val days: Int, private val minBytes: Int, private val minLines: Int
) {
    EASY(0,"easylist","EasyList","https://easylist.to/easylist/easylist.txt",4,1_000_000,40_000),
    SPANISH(1,"easylistspanish","EasyList Spanish","https://easylist-downloads.adblockplus.org/easylistspanish.txt",1,50_000,1_000),
    PRIVACY(2,"easyprivacy","EasyPrivacy","https://easylist.to/easylist/easyprivacy.txt",4,700_000,30_000);

    val asset get() = "rules-$key.dat"
    val cache get() = "bruma-v2-$key.bin"
    val versionKey get() = "list.$key"
    fun due(now: Long, checked: Long, attempted: Long): Boolean {
        // A clock correction must not permanently prevent updates.
        val old = checked <= 0 || checked > now || now - checked >= days * 86_400_000L
        return old && (attempted <= 0 || attempted > now || now-attempted >= 6 * 3_600_000L)
    }
    fun validate(bytes: ByteArray, current: Long): Long {
        require(bytes.size in minBytes..MAX_SOURCE)
        // Avoid accepting a large HTML response or an almost empty document
        // padded with comments. Native compilation adds an independent smoke test.
        var start = true
        var lines = 0
        for (b in bytes) when (b.toInt()) {
            0 -> throw IllegalArgumentException("NUL in filter source")
            10 -> start = true
            13,32,9 -> Unit
            else -> if (start) {
                start = false
                if (b.toInt()!=33 && b.toInt()!=91) lines++
            }
        }
        require(lines >= minLines)
        val header = String(bytes,0,2048,Charsets.UTF_8).lineSequence().map { it.trim() }.toList()
        require(header.first().startsWith("[Adblock Plus") && header.first().endsWith("]"))
        require(header.single { it.startsWith("! Title:",true) }.equals("! Title: $title",true))
        val version = header.single { it.startsWith("! Version:") }.substringAfter(':').trim().toLong()
        require(version >= current)
        versionTime(version)
        return version
    }

    companion object {
        const val MAX_SOURCE = 7_000_000
        private val format = DateTimeFormatter.ofPattern("uuuuMMddHHmm",Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
        fun versionTime(version: Long): Long = LocalDateTime.parse(version.toString(),format)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
    }
}

/** Metadata and payload are committed as one AtomicFile. The digest detects local
 * corruption. The publisher is authenticated by HTTPS, not by this digest. */
data class FilterSnapshot(val version: Long, val data: ByteArray) {
    fun write(list: FilterList, target: OutputStream) {
        require(data.size in 1024..MAX_BINARY)
        DataOutputStream(target).apply {
            writeInt(FORMAT)
            writeInt(list.slot)
            writeLong(version)
            writeInt(data.size)
            write(digest(list,version,data))
            write(data)
            flush()
        }
    }
    companion object {
        private const val FORMAT = 0x42520102
        private const val MAX_BINARY = 32_000_000
        private fun digest(list: FilterList, version: Long, data: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").apply {
                update("${list.key}@$version:".toByteArray())
            }.digest(data)
        fun read(list: FilterList, minimum: Long, input: InputStream): FilterSnapshot {
            val stream = DataInputStream(input)
            require(stream.readInt() == FORMAT && stream.readInt() == list.slot)
            val version = stream.readLong()
            require(version >= minimum)
            FilterList.versionTime(version)
            val size = stream.readInt()
            require(size in 1024..MAX_BINARY)
            val expected = ByteArray(32).also { stream.readFully(it) }
            val data = ByteArray(size).also { stream.readFully(it) }
            require(stream.read() == -1 && expected.contentEquals(digest(list,version,data)))
            return FilterSnapshot(version,data)
        }
    }
}
