package app.bruma.browser

import org.junit.Assert.*
import org.junit.Test

class ArticleTest {
    private fun sample(text: String) = Article("El agua","es",listOf(Passage("p",text)))

    @Test fun literalSearchUsesTheOffsetsOfTheRenderedRows() {
        val source=sample("🌅 El agua. Agua y [agua]")
        val hits = source.find("AGUA")
        assertEquals(listOf(1,2,2,2),hits.map { it.row })
        for (hit in hits) assertEquals("agua",source.rows[hit.row].text.substring(hit.start,hit.end).lowercase())
        assertEquals(1,source.find("[agua]").size)
        assertTrue(source.find(" ").isEmpty())
        assertTrue(source.find(".*").isEmpty())
    }

    @Test fun searchIsBoundedEvenForOneRepeatedCharacter() {
        val data=sample("x".repeat(5000))
        assertEquals(Article.MAX_MATCHES+1,data.find("x").size)
        assertTrue(data.find("x".repeat(129)).isEmpty())
    }

    @Test fun languageAndTextAreLimitedWithoutBreakingLinkOffsets() {
        assertEquals("ar-EG",ArticleText.lang("ar-EG"))
        assertEquals("zh-Hant",ArticleText.lang("zh-Hant"))
        assertEquals("",ArticleText.lang("es<script>"))
        assertEquals("a b c",ArticleText.clean("a\u202eb\u0000c",5))
        assertTrue(runCatching { ArticleText.clean("abc",2) }.isFailure)
        assertFalse(ArticleText.boundary("🌅",1))
        assertTrue(ArticleText.boundary("🌅",2))
        assertFalse(ArticleText.boundary("🌅",3))
    }

    @Test fun onlyOrdinaryWebLinksAreEligibleForTheReader() {
        assertEquals("https://example.org/path",ArticleText.link("HTTPS://EXAMPLE.ORG/path"))
        for (value in listOf("file:///sdcard/a","javascript:void(0)","tel:555","intent://player",
            "data:text/plain,x","http://user@example.org/","https://ex\\ample.org","https://example.org/"+"a".repeat(3072)))
            assertNull(value,ArticleText.link(value))
    }

    @Test fun appearanceHasExplicitBoundsAndNoLinkToAudio() {
        var style=ReadingStyle(ReadingStyle.DEFAULT,true,false)
        repeat(25) { style=style.adjust(1) }
        assertEquals(ReadingStyle(ReadingStyle.MAX,true,false),style)
        repeat(25) { style=style.adjust(-1) }
        assertEquals(ReadingStyle(ReadingStyle.MIN,true,false),style)
    }
}
