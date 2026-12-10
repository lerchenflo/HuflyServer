package com.lerchenflo.hufly.server.website

import com.lerchenflo.hufly.server.repository.FakeRepositoryConfig
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.ObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The homepage's usage band reads three totals without a login, and nothing else is public under /public. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FakeRepositoryConfig::class)
class PublicStatsControllerTest {

    @Autowired lateinit var mockMvc: MockMvc
    @Autowired lateinit var objectMapper: ObjectMapper

    @Test
    fun `the totals need no login and hold only three numbers`() {
        val body = mockMvc.get("/public/stats").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
        }.andReturn().response.contentAsString

        val json = objectMapper.readTree(body)
        assertEquals(setOf("horses", "stables", "members"), json.propertyNames().toSet())
        assertTrue(json.properties().all { (_, value) -> value.isIntegralNumber && value.asLong() >= 0 })
    }

    @Test
    fun `only reading is public`() {
        mockMvc.post("/public/stats").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `other paths under public stay closed`() {
        mockMvc.get("/public/users").andExpect { status { isUnauthorized() } }
    }
}
