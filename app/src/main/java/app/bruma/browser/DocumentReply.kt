package app.bruma.browser

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader

/** Only arrays of plain text, HTTP(S) links and bounded counts are accepted.
 * The page cannot choose the native action, describe markup or send callbacks. */
internal sealed interface DocumentReply {
    data class Reading(val article: Article): DocumentReply
    data class Pause(val total: Int, val active: Int, val paused: Int): DocumentReply
    data class Note(val code: String): DocumentReply

    companion object {
        private val types = setOf("h1","h2","sub","p","quote","li","pre")
        private fun JsonReader.string(): String {
            require(peek()==JsonToken.STRING)
            return nextString()
        }
        private fun JsonReader.count(): Int {
            require(peek()==JsonToken.NUMBER)
            return nextInt()
        }

        fun parse(action: DocumentAction, raw: String): DocumentReply {
            require(raw.length<=210_000)
            return JsonReader(StringReader(raw)).use { reader ->
                reader.beginArray()
                val result = when (val tag=reader.string()) {
                    "paused" -> {
                        require(action==DocumentAction.PAUSE)
                        val result = Pause(reader.count(),reader.count(),reader.count())
                        require(result.total in 0..64 && result.active in 0..result.total && result.paused in 0..result.active)
                        result
                    }
                    "article" -> {
                        require(action==DocumentAction.READER)
                        Reading(reader.article())
                    }
                    "missing","large","blocked","many","changed","unsupported" -> Note(tag)
                    else -> error("Unexpected result")
                }
                reader.endArray()
                require(reader.peek()==JsonToken.END_DOCUMENT)
                result
            }
        }
        private fun JsonReader.article(): Article {
            val title = ArticleText.clean(string(),512).trim()
            val language = ArticleText.lang(string())
            val body = mutableListOf<Passage>()
            var length = 0
            var linkCount = 0
            beginArray()
            while (hasNext()) {
                require(body.size<600)
                beginArray()
                val type = string()
                require(type in types)
                val text = ArticleText.clean(string(),6000)
                require(text.isNotBlank())
                length += text.length
                require(length<=80_000)
                val links = mutableListOf<PassageLink>()
                var previous = 0
                beginArray()
                while (hasNext()) {
                    require(++linkCount<=180)
                    beginArray()
                    val a = count()
                    val b = count()
                    require(a>=previous && a<b && ArticleText.boundary(text,a) && ArticleText.boundary(text,b))
                    previous = b
                    val url = ArticleText.link(string())
                    if (url!=null && text.substring(a,b).isNotBlank()) links += PassageLink(a,b,url)
                    endArray()
                }
                endArray()
                endArray()
                body += Passage(type,text,links)
            }
            endArray()
            require(length>=200)
            return Article(title,language,body)
        }
    }
}
