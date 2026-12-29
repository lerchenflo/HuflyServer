package com.lerchenflo.hufly.server.core.security

import org.junit.jupiter.api.assertDoesNotThrow
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The rules for new passwords, the same ones the app checks before sending (USR-5). */
class NewPasswordTest {

    private fun assertRefused(password: String) {
        val refusal = assertFailsWith<ResponseStatusException>("'$password' was accepted") { requireNewPassword(password) }
        assertEquals(HttpStatus.BAD_REQUEST, refusal.statusCode)
    }

    @Test
    fun `a password meeting every rule is accepted`() {
        listOf("Reiten!42x", "Stall 7b", "Äpfel-für-9-Pferde").forEach { assertDoesNotThrow { requireNewPassword(it) } }
    }

    @Test
    fun `fewer than 8 characters are refused`() = assertRefused("Stal!7b")

    @Test
    fun `a password without a digit is refused`() = assertRefused("Reiten!abx")

    @Test
    fun `a password without an uppercase letter is refused`() = assertRefused("reiten!42x")

    @Test
    fun `a password without a lowercase letter is refused`() = assertRefused("REITEN!42X")

    @Test
    fun `a password without a special character is refused`() = assertRefused("Reiten42x")

    @Test
    fun `every easy part is refused in any case`() {
        val easyParts = "123 234 345 456 567 678 789 890 987 876 765 654 543 432 321 210 geheim test 1234 password qwerty " +
            "asdfgh zxcvbn letmein admin welcome 111111 abc123 passwort fortnite"
        easyParts.split(" ").forEach { part ->
            assertRefused("Xy!7$part")
            assertRefused("Xy!7${part.uppercase()}z")
        }
    }

    @Test
    fun `72 bytes are accepted, more are refused`() {
        assertDoesNotThrow { requireNewPassword("Aa1!" + "ä".repeat(34)) }
        assertRefused("Aa1!" + "ä".repeat(34) + "a")
    }

    @Test
    fun `the refusal never repeats the password`() {
        val refusal = assertFailsWith<ResponseStatusException> { requireNewPassword("Reiten-geheim-7") }
        assertEquals(false, refusal.reason.orEmpty().contains("Reiten"))
    }
}
