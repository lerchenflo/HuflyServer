package com.lerchenflo.hufly.server.core

import com.lerchenflo.hufly.server.core.security.JwtService
import com.lerchenflo.hufly.server.repository.FakeRepositoryConfig
import org.bson.types.ObjectId
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Error bodies carry the server's own reasons, but never the text of an exception nobody handled. */
/** Production's `include-message` (src/main application.properties; the test one replaces it). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = ["spring.web.error.include-message=always"])
@Import(FakeRepositoryConfig::class, ErrorBodyTest.FailingController::class)
class ErrorBodyTest {

    @RestController
    class FailingController {
        @GetMapping("/test/unhandled")
        fun unhandled(): String = error("E11000 duplicate key error collection: hufly.accounts dup key: { email: \"x@y.at\" }")

        @GetMapping("/test/busy")
        fun busy(): String = throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Lesson: busy, try again")

        @GetMapping("/test/conflict")
        fun conflict(): String = throw ResponseStatusException(HttpStatus.CONFLICT, "Lesson: no free place")
    }

    @LocalServerPort var port: Int = 0
    @Autowired lateinit var jwtService: JwtService
    @Autowired lateinit var objectMapper: ObjectMapper

    private val http = HttpClient.newHttpClient()

    private fun get(path: String): Pair<Int, String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Authorization", "Bearer ${jwtService.generateAccessToken(ObjectId.get())}")
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return response.statusCode() to response.body()
    }

    @Test
    fun `an unhandled exception answers 500 without its message`() {
        val (status, body) = get("/test/unhandled")

        assertEquals(500, status)
        assertFalse("duplicate key" in body || "x@y.at" in body, body)
        assertEquals("Internal Server Error", objectMapper.readTree(body)["message"]?.asString(), body)
    }

    @Test
    fun `server-written reasons stay, also for 5xx`() {
        val (busyStatus, busyBody) = get("/test/busy")
        assertEquals(503, busyStatus)
        assertEquals("Lesson: busy, try again", objectMapper.readTree(busyBody)["message"]?.asString(), busyBody)

        val (conflictStatus, conflictBody) = get("/test/conflict")
        assertEquals(409, conflictStatus)
        assertEquals("Lesson: no free place", objectMapper.readTree(conflictBody)["message"]?.asString(), conflictBody)
    }
}
