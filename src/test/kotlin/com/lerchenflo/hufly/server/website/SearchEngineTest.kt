package com.lerchenflo.hufly.server.website

import com.lerchenflo.hufly.server.repository.FakeRepositoryConfig
import jakarta.servlet.DispatcherType
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import kotlin.test.Test

private const val SITE = "https://hufly.lerchenflo.eu"

/** The landing page "/" forwards to index.html, which MockMvc does not follow; this is the forwarded request. */
fun MockMvc.startPage(): ResultActionsDsl =
    get("/index.html") { with { it.apply { dispatcherType = DispatcherType.FORWARD } } }

/** A website page as a browser gets it. */
fun MockMvc.page(path: String): ResultActionsDsl = if (path == "/") startPage() else get(path)

/** Google can crawl and index the public website: robots.txt, sitemap, one address per page (peer report 2026-11-22). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FakeRepositoryConfig::class)
class SearchEngineTest {

    @Autowired lateinit var mockMvc: MockMvc

    private val indexedPages = mapOf(
        "/" to "$SITE/",
        "/support.html" to "$SITE/support.html",
        "/impressum.html" to "$SITE/impressum.html",
        "/datenschutz.html" to "$SITE/datenschutz.html",
    )

    @Test
    fun `robots txt is public and allows only the website and the sitemap`() {
        mockMvc.get("/robots.txt").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.TEXT_PLAIN) }
            content { string(containsString("User-agent: *")) }
            for (allowed in listOf("/$", "/support.html", "/impressum.html", "/datenschutz.html", "/konto-loeschen.html", "/assets/", "/favicon.svg", "/sitemap.xml")) {
                content { string(containsString("Allow: $allowed\n")) }
            }
            content { string(containsString("Disallow: /\n")) }
            content { string(containsString("Sitemap: $SITE/sitemap.xml")) }
        }
    }

    @Test
    fun `sitemap lists the indexed pages by their canonical address`() {
        mockMvc.get("/sitemap.xml").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.APPLICATION_XML) }
            content { string(containsString("""xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"""")) }
            for (canonical in indexedPages.values) content { string(containsString("<loc>$canonical</loc>")) }
            content { string(not(containsString("konto-loeschen"))) }
        }
    }

    @Test
    fun `every page names its one canonical address`() {
        val canonicals = indexedPages + ("/konto-loeschen.html" to "$SITE/konto-loeschen.html")
        for ((path, canonical) in canonicals) {
            mockMvc.page(path).andExpect {
                status { isOk() }
                content { string(containsString("""<link rel="canonical" href="$canonical">""")) }
            }
        }
    }

    @Test
    fun `the account deletion page stays out of the index`() {
        mockMvc.get("/konto-loeschen.html").andExpect {
            content { string(containsString("""<meta name="robots" content="noindex">""")) }
        }
        for (path in indexedPages.keys) mockMvc.page(path).andExpect { content { string(not(containsString("noindex"))) } }
    }

    @Test
    fun `index html redirects permanently to the start page`() {
        mockMvc.get("/index.html").andExpect {
            status { isEqualTo(301) }
            header { string("Location", "/") }
        }
        mockMvc.get("/").andExpect {
            status { isOk() }
            forwardedUrl("index.html")
        }
        mockMvc.startPage().andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.TEXT_HTML) }
        }
    }

    @Test
    fun `unknown website files answer 404 while the API keeps its 401`() {
        mockMvc.get("/missing.html").andExpect { status { isNotFound() } }
        mockMvc.get("/wp-login.php").andExpect { status { isNotFound() } }
        mockMvc.get("/users/me").andExpect { status { isUnauthorized() } }
        mockMvc.get("/horses/sync").andExpect { status { isUnauthorized() } }
    }
}
