package com.lerchenflo.hufly.server.website

import com.lerchenflo.hufly.server.repository.FakeRepositoryConfig
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/** The public sales website needs no login; the API still does. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FakeRepositoryConfig::class)
class PublicWebsiteTest {

    @Autowired lateinit var mockMvc: MockMvc

    @Test
    fun `landing page is public`() {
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
    fun `legal pages and assets are public`() {
        mockMvc.get("/impressum.html").andExpect { status { isOk() } }
        mockMvc.get("/datenschutz.html").andExpect { status { isOk() } }
        mockMvc.get("/konto-loeschen.html").andExpect { status { isOk() } }
        mockMvc.get("/assets/site.css").andExpect { status { isOk() } }
    }

    @Test
    fun `the site uses the app icon and its colours`() {
        // Gold of the horseshoe in the client's app_icon.xml
        mockMvc.get("/favicon.svg").andExpect {
            status { isOk() }
            content { string(org.hamcrest.Matchers.containsString("#E8B04B")) }
        }
        mockMvc.get("/assets/apple-touch-icon.png").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.IMAGE_PNG) }
        }
        // Primary of the client's HuflyLightColors, generated from the icon
        mockMvc.get("/assets/site.css").andExpect {
            content { string(org.hamcrest.Matchers.containsString("--primary: #1F6392")) }
        }
    }

    @Test
    fun `in-page links scroll smoothly unless the visitor asks for reduced motion`() {
        mockMvc.get("/assets/site.css").andExpect {
            content { string(org.hamcrest.Matchers.containsString("scroll-behavior: smooth")) }
            content { string(org.hamcrest.Matchers.containsString("prefers-reduced-motion: no-preference")) }
        }
    }

    @Test
    fun `the API stays protected`() {
        mockMvc.get("/users/me").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `pages show the configured contact email instead of a placeholder`() {
        for (page in listOf("/", "/support.html", "/konto-loeschen.html", "/impressum.html", "/datenschutz.html")) {
            mockMvc.page(page).andExpect {
                status { isOk() }
                if (page != "/") content { string(containsString("mailto:test-contact@example.org")) }
                content { string(not(containsString("{{CONTACT_EMAIL}}"))) }
                content { string(not(containsString("kontakt@hufly.app"))) }
            }
        }
        mockMvc.get("/").andExpect { forwardedUrl("index.html") }
    }

    @Test
    fun `support page offers the contact in German and English and answers common questions`() {
        mockMvc.get("/support.html").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.TEXT_HTML) }
            content { string(containsString("""<a href="mailto:test-contact@example.org?subject=Hufly%20Support">test-contact@example.org</a>""")) }
            content { string(containsString("""<p lang="en">""")) }
            for (topic in listOf("Passwort vergessen", "Einladungscode", "Benachrichtigungen", "ohne Netz", "Stall verlassen", "/konto-loeschen.html")) {
                content { string(containsString(topic)) }
            }
        }
    }

    @Test
    fun `every page links to the support page`() {
        for (page in listOf("/", "/support.html", "/impressum.html", "/datenschutz.html", "/konto-loeschen.html")) {
            mockMvc.page(page).andExpect { content { string(containsString("""<a href="/support.html">Support</a>""")) } }
        }
    }

    @Test
    fun `pages lead to self-signup instead of a demo request`() {
        for (page in listOf("/", "/support.html", "/impressum.html", "/datenschutz.html", "/konto-loeschen.html")) {
            mockMvc.page(page).andExpect {
                content { string(not(containsString("Demo anfragen"))) }
                content { string(containsString("#loslegen\">Loslegen</a>")) }
            }
        }
        mockMvc.page("/").andExpect {
            content { string(containsString("id=\"loslegen\"")) }
            content { string(containsString("Konto erstellen")) }
        }
    }

    @Test
    fun `every page has the theme toggle`() {
        for (page in listOf("/", "/support.html", "/impressum.html", "/datenschutz.html", "/konto-loeschen.html")) {
            mockMvc.page(page).andExpect {
                content { string(containsString("""src="/assets/theme.js"""")) }
                content { string(containsString("""class="theme-toggle"""")) }
            }
        }
        mockMvc.get("/assets/theme.js").andExpect { status { isOk() } }
    }

    @Test
    fun `legal pages show the configured operator details, html-escaped`() {
        for (page in listOf("/impressum.html", "/datenschutz.html")) {
            mockMvc.get(page).andExpect {
                content { string(containsString("Anna &lt;Test&gt; &amp; Co")) }
                content { string(containsString("6900 Bregenz")) }
                content { string(not(containsString("{{IMPRINT_"))) }
                content { string(not(containsString("PLATZHALTER"))) }
            }
        }
        val impressum = mockMvc.get("/impressum.html").andReturn().response.getContentAsString(Charsets.UTF_8)
        assertContains(impressum, "Teststraße 1")
        assertFalse(impressum.contains("Gewerbe"))
    }
}
