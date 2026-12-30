package app.bruma.browser

import org.junit.Assert.*
import org.junit.Test

class UrlsTest {
    @Test fun defaultSearchAndDomains() {
        assertEquals("https://www.google.com/search?q=caf%C3%A9+en+Lima",Urls.resolve(" café en Lima "))
        assertEquals("https://example.org",Urls.resolve("EXAMPLE.org"))
        assertEquals("https://xn--maana-pta.es/hoy",Urls.resolve("mañana.es/hoy"))
        assertEquals("http://127.0.0.1:18766/start",Urls.resolve("http://127.0.0.1:18766/start"))
        assertEquals("https://localhost:8000/hola",Urls.resolve("localhost:8000/hola"))
        assertEquals("https://[::1]:9090/",Urls.resolve("[::1]:9090/"))
        assertEquals("https://duckduckgo.com/?q=tiempo",Urls.resolve("tiempo",SearchEngine.DUCK))
        assertEquals("https://example.com/q?key=a%20b",Urls.resolve("https://example.com/q?key=a b"))
    }
    @Test fun onlyNetworkNavigations() {
        listOf("","file:///local.html","javascript:void(0)","DATA:text/plain,Hola","intent://x","mailto:a@b.es",
            "http://usuario@destino.com/","https://test\\site","https://%67oogle.com","https://:80",
            "https://example.org:65536/","http://example.com:\n80","http:///relative","#\u202einvertido").forEach {
            assertNull(it,Urls.resolve(it))
            assertNull(it,Urls.http(it))
        }
    }
    @Test fun displayPortAndOriginWithoutPathOrQuery() {
        assertEquals("a.example.org:990",Urls.authority("https://A.Example.Org:990/path?x=1"))
        assertEquals("[::1]:8080",Urls.authority("http://[::1]:8080/"))
        assertEquals("example.org",Urls.authority("https://example.org?x=123#fragment"))
        assertEquals("",Urls.authority(null))
    }
    @Test fun resourceKindsAndSites() {
        assertEquals("a.example.org",Urls.host("https://A.Example.Org:990/path?x=1"))
        assertEquals("script",Urls.resourceType("https://cdn.example.org/p.js?z=1",emptyMap()))
        assertEquals("media",Urls.resourceType("https://stream.origin/player",mapOf("Sec-Fetch-Dest" to "video")))
        assertEquals("image",Urls.resourceType("https://banner.org/p",mapOf("accept" to "image/webp")))
        assertEquals("subdocument",Urls.resourceType("https://origin.com/page",mapOf("sec-fetch-dest" to "iframe")))
        assertEquals("stylesheet",Urls.resourceType("https://origin.com/page.css",emptyMap()))
    }
    @Test fun phrasesOperatorsAndAddressesWithPorts() {
        for (q in listOf("hora: Lima","receta: pan de casa","site:edu.pe becas","filetype:pdf historia de Lima",
            "génesis 1:1","música: piano","intitle:bruma","inurl:receta","12:30 Lima")) {
            assertEquals(q,SearchEngine.GOOGLE.search(q),Urls.resolve(q))
        }
        assertEquals("https://intranet:9090",Urls.resolve("intranet:9090"))
        assertNull(Urls.resolve("example.org:99999"))
        for (q in listOf("mailto: nombre", "file: foto","javascript: texto","https: sitio","data: texto","intent: mensaje"))
            assertNull(Urls.resolve(q))
    }
    @Test fun onlyAnEmptyRootPathIsNormalizedWhenRestoringLinks() {
        assertTrue(Urls.sameDestination("https://ejemplo.com","https://ejemplo.com/"))
        assertTrue(Urls.sameDestination("https://a.test?x=2","https://a.test/?x=2"))
        assertFalse(Urls.sameDestination("https://a.test/path","https://a.test/path/"))
        assertFalse(Urls.sameDestination("https://a.test/path","https://a.test/Path"))
        assertFalse(Urls.sameDestination("https://a.test/?v=2","https://a.test/?v=1"))
        assertFalse(Urls.sameDestination("https://a.test/#x","https://a.test/#y"))
        assertFalse(Urls.sameDestination("","https://a.test"))
    }

    @Test fun onlyCanonicalWebOriginsCanRunTheLocalCleanup() {
        assertEquals("https://example.org",LegacySiteCleanup.storageOrigin("HTTPS://EXAMPLE.ORG:443/"))
        assertEquals("http://localhost",LegacySiteCleanup.storageOrigin("http://localhost:80"))
        assertEquals("http://[::1]:18766",LegacySiteCleanup.storageOrigin("http://[::1]:18766/"))
        assertEquals("https://xn--maana-pta.es:8888",LegacySiteCleanup.storageOrigin("https://mañana.es:8888"))
        for (entry in listOf("file:///local","about:blank","javascript:void(0)","http://user@site.test",
            "https://example.org/login","https://example.org/?key=1","https://example.org/#fragment",
            "https://bad.test:99999","http://example.org/%2e","http://untrusted.test\\ok")) {
            assertNull(entry,LegacySiteCleanup.storageOrigin(entry))
        }
    }

    @Test fun addressLimitsNeverChangeDestinations() {
        assertNull(Urls.http("https://é.example/".padEnd(Urls.MAX_ADDRESS,'x')))
        val url="https://example.org/resultados?dato="+"a".repeat(8180)
        assertEquals(8216,url.length)
        assertEquals(url,Urls.resolve(url))
        assertNull(Urls.resolve(url+"a".repeat(25000)))
        assertNull(Urls.resolve("á".repeat(6000)))
    }
}
