package com.lerchenflo.hufly.server.core.security

import com.lerchenflo.hufly.server.core.badRequest

/** BCrypt reads at most 72 bytes and refuses longer input, so new passwords are checked by bytes, not characters. */
const val MAX_PASSWORD_BYTES = 72

/** Parts that make a password easy to guess; the app checks the same list, so change both together. */
private val EASY_PASSWORD_PARTS = listOf(
    "123", "234", "345", "456", "567", "678", "789", "890", "987", "876", "765", "654", "543", "432", "321", "210",
    "geheim", "test", "1234", "password", "qwerty", "asdfgh", "zxcvbn", "letmein", "admin", "welcome", "111111",
    "abc123", "passwort", "fortnite",
)

/**
 * 400 unless a password typed by a person has 8 characters to [MAX_PASSWORD_BYTES] bytes, a digit, an uppercase and a
 * lowercase letter, a special character (neither letter nor digit) and none of [EASY_PASSWORD_PARTS] in any case.
 * Not for logins, old passwords or generated ones.
 * Keywords: password, validate, check, rules, strength, weak, register, change
 */
fun requireNewPassword(password: String) {
    if (password.length < 8 || password.toByteArray().size > MAX_PASSWORD_BYTES) {
        throw badRequest("Password must have 8 characters and at most $MAX_PASSWORD_BYTES bytes")
    }
    if (password.none { it.isDigit() } || password.none { it.isUpperCase() } || password.none { it.isLowerCase() } ||
        password.all { it.isLetterOrDigit() }
    ) {
        throw badRequest("Password must have a digit, an uppercase letter, a lowercase letter and a special character")
    }
    if (EASY_PASSWORD_PARTS.any { password.contains(it, ignoreCase = true) }) {
        throw badRequest("Password contains a part that is easy to guess")
    }
}
