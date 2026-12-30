package app.bruma.browser

internal data class ReadingSpot(val row: Int, val character: Int = 0, val offset: Int = 0)
internal data class PassageLink(val start: Int, val end: Int, val destination: String)
internal data class Passage(val type: String, val text: String, val links: List<PassageLink> = emptyList()) {
    val heading get() = type=="h1" || type=="h2" || type=="sub"
}
internal data class Article(val title: String, val language: String, val body: List<Passage>) {
    // The source label occupies row 0. Neither the page title nor a search
    // result is ever used as a destination.
    val rows = listOf(Passage("source",""),Passage("title",title)) + body
    fun find(query: String): List<Match> {
        val needle = query.trim()
        if (needle.isEmpty() || needle.length>128) return emptyList()
        val hits = ArrayList<Match>()
        rows.forEachIndexed { index, passage ->
            var from = 0
            while (from < passage.text.length) {
                val start = passage.text.indexOf(needle,from,true)
                if (start<0) break
                from = start+needle.length
                hits += Match(index,start,from)
                if (hits.size>MAX_MATCHES) return hits
            }
        }
        return hits
    }

    data class Match(val row: Int, val start: Int, val end: Int)
    companion object { const val MAX_MATCHES = 500 }
}

internal data class ReadingStyle(val size: Int, val serif: Boolean, val paper: Boolean) {
    fun adjust(steps: Int) = copy(size=(size+2*steps.coerceIn(-1,1)).coerceIn(MIN,MAX))
    companion object {
        const val MIN = 16
        const val MAX = 26
        const val DEFAULT = 20
    }
}

internal object ArticleText {
    private val language = Regex("[a-zA-Z]{2,8}(-[a-zA-Z0-9]{1,8}){0,4}")
    private val forbidden = Regex("[\\x00-\\x08\\x0B-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]")
    fun clean(text: String, limit: Int): String {
        require(text.length<=limit)
        // Replace by a single space, preserving offsets of links in UTF-16.
        return forbidden.replace(text," ")
    }
    fun lang(value: String) = value.takeIf { language.matches(it) }.orEmpty()
    fun link(destination: String) = destination.takeIf { it.length<=3072 }?.let(Urls::http)
    fun boundary(text: String, at: Int) = at in 0..text.length &&
        (at==0 || at==text.length || !text[at-1].isHighSurrogate() || !text[at].isLowSurrogate())
}
