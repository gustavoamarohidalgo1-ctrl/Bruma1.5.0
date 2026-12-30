package app.bruma.browser

import java.net.IDN
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

enum class SearchEngine(val label: String, val template: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    BRAVE("Brave Search", "https://search.brave.com/search?q="),
    DUCK("DuckDuckGo", "https://duckduckgo.com/?q="),
    BING("Bing", "https://www.bing.com/search?q=");

    fun search(value: String) = template + URLEncoder.encode(value, "UTF-8")
}

object Urls {
    private val protocol = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val web = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val portHost = Regex("""^[a-zA-Z0-9.-]+:\d{1,5}(?:[/?#].*)?$""")
    private val badChars = Regex("[\\p{Cntrl}\\\\\\u202a-\\u202e\\u2066-\\u2069]")
    private val operators = setOf("site","inurl","allinurl","intitle","allintitle","filetype","intext",
        "allintext","ext","after","before","define","related","cache","source","location")
    private val reserved = setOf("http","https","javascript","data","file","content","intent","mailto",
        "tel","sms","market","blob","about","chrome","ftp","ws","wss","vbscript")
    const val MAX_ADDRESS = 32768

    fun resolve(raw: String, search: SearchEngine = SearchEngine.GOOGLE): String? {
        val input = raw.trim()
        if (input.isBlank() || input.length > MAX_ADDRESS || badChars.containsMatchIn(input)) return null
        if (web.containsMatchIn(input)) return http(input.replace(" ", "%20"))
        fun query() = if (input.length <= 8192) search.search(input).takeIf { it.length <= MAX_ADDRESS } else null
        if (protocol.containsMatchIn(input)) {
            val prefix = input.substringBefore(':').lowercase(Locale.ROOT)
            val rest = input.substringAfter(':')
            if (prefix in reserved || rest.startsWith("//")) return null
            if (prefix in operators || rest.firstOrNull()?.isWhitespace() == true) return query()
            if (portHost.matches(input)) return http("https://$input")
            return null
        }
        if (!input.any { it.isWhitespace() }) {
            val part = input.substringBefore('/').substringBefore('?').substringBefore('#')
            if ('.' in part || part.substringBefore(':').equals("localhost",true) || part.startsWith("[")) {
                val site = http("https://$input")
                if (site != null) return site
                if ('@' in part || ':' in part || part.startsWith("[")) return null
            }
        }
        return query()
    }

    /** Only network pages can enter a tab. Never pass a typed/custom URI to an external player. */
    fun http(value: String?): String? {
        if (value.isNullOrEmpty() || value.length > MAX_ADDRESS || !web.containsMatchIn(value) ||
            badChars.containsMatchIn(value)) return null
        return runCatching {
            val parts = value.split("://", limit = 2)
            val authority = parts[1].takeWhile { it !in "/?#" }
            if (authority.isEmpty() || '@' in authority || '%' in authority || authority.any(Char::isWhitespace)) return null
            val suffix = parts[1].drop(authority.length)
            val hostWithPort = if (authority.startsWith("[")) authority else {
                val host = authority.substringBefore(':')
                if (host.isBlank() || host == ".") return null
                IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT) + authority.drop(host.length)
            }
            val prefix = parts[0].lowercase(Locale.ROOT) + "://" + hostWithPort
            val uri = URI(prefix)
            if (uri.host.isNullOrEmpty() || uri.port !in -1..65535 || authority.endsWith(':')) return null
            (prefix + suffix).takeIf { it.length <= MAX_ADDRESS }
        }.getOrNull()
    }

    // Chromium adds a slash to an empty path. A slash at the end of a
    // nonempty path, a changed query or a different fragment remains distinct.
    fun sameDestination(a: String, b: String): Boolean {
        fun key(value:String): String {
            val authorityEnd=value.indexOfAny(charArrayOf('/','?','#'),value.indexOf("://")+3)
            return when {
                authorityEnd<0 -> "$value/"
                value[authorityEnd]=='/' -> value
                else -> value.substring(0,authorityEnd)+"/"+value.substring(authorityEnd)
            }
        }
        return a.isNotEmpty() && b.isNotEmpty() && key(a)==key(b)
    }

    fun host(url: String?): String {
        if (url.isNullOrEmpty()) return ""
        return url.substringAfter("://","").takeWhile { it !in "/?#" }
            .substringAfterLast('@').let { if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':') }
            .trimEnd('.').lowercase(Locale.ROOT)
    }

    /** Origin label keeps the port. The HTTP parser already rejected credentials. */
    fun authority(url: String?) = url.orEmpty().substringAfter("://","")
        .takeWhile { it !in "/?#" }.substringAfterLast('@').lowercase(Locale.ROOT)

    fun label(url: String?) = host(url).removePrefix("www.")

    fun resourceType(url: String, headers: Map<String, String>): String {
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value.orEmpty()
        when (header("Sec-Fetch-Dest").lowercase(Locale.ROOT)) {
            "iframe", "frame", "embed" -> return "subdocument"
            "script", "worker", "sharedworker" -> return "script"
            "font" -> return "font"
            "image" -> return "image"
            "style" -> return "stylesheet"
            "video", "audio", "track" -> return "media"
            "empty" -> return "xmlhttprequest"
        }
        val accept = header("Accept")
        if (accept.startsWith("image/")) return "image"
        if (accept.startsWith("text/css")) return "stylesheet"
        if (accept.startsWith("text/html")) return "subdocument"
        if (accept.startsWith("application/json")) return "xmlhttprequest"
        return when (url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "js", "mjs" -> "script"
            "css" -> "stylesheet"
            "jpg","jpeg","webp","png","gif","avif","svg","ico" -> "image"
            "ttf","otf","woff","woff2" -> "font"
            "mp4","webm","m4v","mp3","mpd","ogg","m3u8","m4a" -> "media"
            "json" -> "xmlhttprequest"
            else -> "other"
        }
    }
}
