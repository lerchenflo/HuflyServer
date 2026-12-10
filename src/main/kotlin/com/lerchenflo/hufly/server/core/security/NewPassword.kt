package com.lerchenflo.hufly.server.core.security

import com.lerchenflo.hufly.server.core.badRequest

/** BCrypt reads at most 72 bytes and refuses longer input, so new passwords are checked by bytes, not characters. */
const val MAX_PASSWORD_BYTES = 72

/** 400 unless [password] has at least 8 characters and at most [MAX_PASSWORD_BYTES] bytes. */
fun requireNewPassword(password: String) {
    if (password.length < 8 || password.toByteArray().size > MAX_PASSWORD_BYTES) {
        throw badRequest("Password must have 8 characters and at most $MAX_PASSWORD_BYTES bytes")
    }
}
