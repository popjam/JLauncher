package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebsitesTest {

    @Test
    fun addressesGetHttps() {
        assertEquals("https://bbc.co.uk", Websites.addressFrom("bbc.co.uk"))
        assertEquals("https://bbc.co.uk/news?x=1", Websites.addressFrom("  bbc.co.uk/news?x=1 "))
        assertEquals("http://example.com", Websites.addressFrom("http://example.com"))
        assertEquals("https://www.goosepipe.com", Websites.addressFrom("www.goosepipe.com"))
        assertEquals("HTTPS://x.com", Websites.addressFrom("HTTPS://x.com"))
        assertEquals("https://localhost.dev:8080/a", Websites.addressFrom("localhost.dev:8080/a"))
    }

    @Test
    fun searchesAreNotAddresses() {
        assertNull(Websites.addressFrom("chrome"))
        assertNull(Websites.addressFrom("bbc news"))
        assertNull(Websites.addressFrom("v1.2"))
        assertNull(Websites.addressFrom("a..com"))
        assertNull(Websites.addressFrom(".com"))
        assertNull(Websites.addressFrom("ftp://example.com"))
        assertNull(Websites.addressFrom("!g.cn"))
        assertNull(Websites.addressFrom(""))
    }

    @Test
    fun namesComeFromTheSite() {
        assertEquals("BBC", Websites.nameFor("https://www.bbc.co.uk/news"))
        assertEquals("Wikipedia", Websites.nameFor("https://en.wikipedia.org"))
        assertEquals("X", Websites.nameFor("https://x.com"))
        assertEquals("Github", Websites.nameFor("https://github.com/popjam"))
        assertEquals("Ycombinator", Websites.nameFor("https://news.ycombinator.com"))
        assertEquals("Goosepipe", Websites.nameFor("https://goosepipe.com:443/updates"))
    }
}
