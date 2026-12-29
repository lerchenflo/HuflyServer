package com.lerchenflo.hufly.server.authentication

import org.junit.jupiter.api.assertDoesNotThrow
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The rules for new login emails, the same ones the app checks before sending (USR-4). */
class NewEmailTest {

    private fun assertRefused(email: String) {
        val refusal = assertFailsWith<ResponseStatusException>("'$email' was accepted") { requireNewEmail(email) }
        assertEquals(HttpStatus.BAD_REQUEST, refusal.statusCode)
    }

    private val label = "d".repeat(63)

    @Test
    fun `usual addresses are accepted`() {
        listOf("anna@hufly.test", "Anna.Maier+stall_1-x@mail.reit-stall.co.at", "a@1.at", "${"a".repeat(64)}@$label.at", "a@b.$label")
            .forEach { assertDoesNotThrow(it) { requireNewEmail(it) } }
    }

    @Test
    fun `spaces around the address do not count`() {
        assertDoesNotThrow { requireNewEmail("  anna@hufly.test ") }
    }

    @Test
    fun `254 characters are accepted, more are refused`() {
        val longest = "${"a".repeat(59)}@$label.$label.$label.at"
        assertEquals(254, longest.length)
        assertDoesNotThrow { requireNewEmail(" $longest ") }
        assertRefused("a$longest")
    }

    @Test
    fun `a wrong part before the @ is refused`() {
        listOf("@hufly.test", "${"a".repeat(65)}@hufly.test", "jörg@hufly.test", "an na@hufly.test", "o'neil@hufly.test", "a@b@hufly.test")
            .forEach(::assertRefused)
    }

    @Test
    fun `a wrong domain is refused`() {
        listOf(
            "anna", "anna@", "anna@localhost", "anna@hufly..test", "anna@.test", "anna@hufly.test.", "anna@-hufly.test", "anna@hufly-.test",
            "anna@${label}d.test", "anna@hufly.t", "anna@hufly.t3st", "anna@hufly.${label}d", "anna@hüfly.test", "anna@huf_ly.test",
        ).forEach(::assertRefused)
    }
}
