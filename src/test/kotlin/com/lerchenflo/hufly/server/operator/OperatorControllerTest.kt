package com.lerchenflo.hufly.server.operator

import com.lerchenflo.hufly.server.authentication.model.RefreshToken
import com.lerchenflo.hufly.server.core.security.HashEncoder
import com.lerchenflo.hufly.server.core.security.JwtService
import com.lerchenflo.hufly.server.repository.FakeAccountRepository
import com.lerchenflo.hufly.server.repository.FakeRefreshTokenRepository
import com.lerchenflo.hufly.server.repository.FakeRepositoryConfig
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import com.lerchenflo.hufly.server.testdata.testAccount
import com.lerchenflo.hufly.server.testdata.testStable
import com.lerchenflo.hufly.server.testdata.testUser
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.ObjectMapper
import org.bson.types.ObjectId
import java.util.Base64
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Onboarding website: the operator creates a stable with its first admin (BIZ-1, BIZ-2). */
@SpringBootTest(properties = ["operator.path=/office-t3st", "operator.username=operator", "operator.password=operator-secret-123"])
@AutoConfigureMockMvc
@Import(FakeRepositoryConfig::class)
class OperatorControllerTest {

    @Autowired lateinit var mockMvc: MockMvc
    @Autowired lateinit var jwtService: JwtService
    @Autowired lateinit var objectMapper: ObjectMapper
    @Autowired lateinit var userRepository: FakeUserRepository
    @Autowired lateinit var stableRepository: FakeStableRepository
    @Autowired lateinit var accountRepository: FakeAccountRepository
    @Autowired lateinit var hashEncoder: HashEncoder
    @Autowired lateinit var refreshTokenRepository: FakeRefreshTokenRepository

    private val stableAdmin = testUser(email = "admin@hufly.test")

    @BeforeTest
    fun setUp() {
        userRepository.users.clear()
        stableRepository.stables.clear()
        userRepository.save(stableAdmin)
        stableRepository.save(testStable(adminUserId = stableAdmin.id, name = "Teststall"))
    }

    private fun basic(user: String = "operator", password: String = "operator-secret-123") =
        "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())

    private val createJson = """{"stableName":"Hof Lerchenfeld","adminEmail":"chef@hufly.test","adminDisplayName":"Chef"}"""

    @Test
    fun `without credentials the browser gets a login prompt`() {
        mockMvc.get("/office-t3st/api/stables").andExpect {
            status { isUnauthorized() }
            header { exists("WWW-Authenticate") }
        }
    }

    @Test
    fun `wrong password answers 401`() {
        mockMvc.get("/office-t3st/api/stables") { header("Authorization", basic(password = "wrong")) }
            .andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `an app token of a stable admin is not enough`() {
        mockMvc.get("/office-t3st/api/stables") { header("Authorization", "Bearer ${jwtService.generateAccessToken(stableAdmin.id)}") }
            .andExpect { status { is4xxClientError() } }
    }

    @Test
    fun `operator lists stables with their admin`() {
        mockMvc.get("/office-t3st/api/stables") { header("Authorization", basic()) }.andExpect {
            status { isOk() }
            jsonPath("$[0].name") { value("Teststall") }
            jsonPath("$[0].adminEmail") { value("admin@hufly.test") }
            jsonPath("$[0].subscriptionStatus") { value("TRIAL") }
        }
    }

    @Test
    fun `operator creates a stable and the admin can log in with the generated password`() {
        val body = mockMvc.post("/office-t3st/api/stables") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = createJson
        }.andExpect {
            status { isOk() }
            jsonPath("$.stableName") { value("Hof Lerchenfeld") }
            jsonPath("$.adminEmail") { value("chef@hufly.test") }
        }.andReturn().response.contentAsString
        val password = objectMapper.readTree(body)["generatedPassword"].asString()

        mockMvc.post("/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"chef@hufly.test","password":"$password"}"""
        }.andExpect { status { isOk() } }
    }

    @Test
    fun `a taken email answers 409`() {
        mockMvc.post("/office-t3st/api/stables") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = createJson.replace("chef@hufly.test", "admin@hufly.test")
        }.andExpect { status { isConflict() } }
    }

    @Test
    fun `form posts are rejected so other websites cannot use cached credentials`() {
        mockMvc.post("/office-t3st/api/stables") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            content = "stableName=X&adminEmail=x@hufly.test&adminDisplayName=X"
        }.andExpect { status { isUnsupportedMediaType() } }
    }

    @Test
    fun `invalid input answers 400`() {
        mockMvc.post("/office-t3st/api/stables") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = createJson.replace("chef@hufly.test", "not-an-email")
        }.andExpect { status { isBadRequest() } }
        mockMvc.post("/office-t3st/api/stables") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = createJson.replace("chef@hufly.test", "chef@localhost")
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `obvious admin paths do not exist`() {
        for (path in listOf("/operator", "/admin", "/operator/stables", "/office-t3st/../operator")) {
            mockMvc.get(path) { header("Authorization", basic()) }.andExpect { status { is4xxClientError() } }
        }
    }

    @Test
    fun `the page itself needs the operator login`() {
        mockMvc.get("/office-t3st").andExpect { status { isUnauthorized() } }
        mockMvc.get("/office-t3st") { header("Authorization", basic()) }.andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.TEXT_HTML) }
        }
    }

    @Test
    fun `operator deletes a stable after typing its name`() {
        mockMvc.delete("/office-t3st/api/stables/${STABLE_ID.toHexString()}") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = """{"confirmName":"Teststall"}"""
        }.andExpect { status { isNoContent() } }

        mockMvc.get("/office-t3st/api/stables") { header("Authorization", basic()) }
            .andExpect { jsonPath("$.length()") { value(0) } }
        kotlin.test.assertNull(userRepository.findById(stableAdmin.id))
    }

    @Test
    fun `deleting with the wrong name answers 400`() {
        mockMvc.delete("/office-t3st/api/stables/${STABLE_ID.toHexString()}") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = """{"confirmName":"Falsch"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `deleting needs operator credentials`() {
        mockMvc.delete("/office-t3st/api/stables/${STABLE_ID.toHexString()}") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"confirmName":"Teststall"}"""
        }.andExpect { status { isUnauthorized() } }
    }

    // Operator password reset: there is no email service yet, so the operator sets new passwords for forgotten ones.

    private fun saveLogin(email: String, password: String = "old-password-1", deleted: Boolean = false) =
        accountRepository.save(testAccount(email = email, hashedPassword = hashEncoder.encode(password), deleted = deleted))

    private fun search(query: String) = mockMvc.get("/office-t3st/api/accounts") {
        header("Authorization", basic())
        param("query", query)
    }

    private fun resetPassword(accountId: ObjectId, json: String = "{}") =
        mockMvc.post("/office-t3st/api/accounts/${accountId.toHexString()}/password") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = json
        }

    private fun loginWorks(email: String, password: String): Boolean = mockMvc.post("/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"email":"$email","password":"$password"}"""
    }.andReturn().response.status == 200

    @Test
    fun `operator finds a login by part of its email with its stables`() {
        val stableAdminLogin = accountRepository.findById(stableAdmin.accountId)!!

        search("ADMIN@huf").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(1) }
            jsonPath("$[0].id") { value(stableAdminLogin.id.toHexString()) }
            jsonPath("$[0].email") { value("admin@hufly.test") }
            jsonPath("$[0].displayName") { value(stableAdminLogin.displayName) }
            jsonPath("$[0].createdAt") { value(stableAdminLogin.createdAt) }
            jsonPath("$[0].mustChangePassword") { value(false) }
            jsonPath("$[0].stables[0].id") { value(STABLE_ID.toHexString()) }
            jsonPath("$[0].stables[0].name") { value("Teststall") }
            jsonPath("$[0].stables[0].admin") { value(true) }
            jsonPath("$[0].hashedPassword") { doesNotExist() }
        }
    }

    @Test
    fun `operator finds a login by part of its name, without stables when it has none`() {
        accountRepository.save(testAccount(email = "x@hufly.test").copy(displayName = "Anna Lerchenmüller"))

        search("lerchenm").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(1) }
            jsonPath("$[0].email") { value("x@hufly.test") }
            jsonPath("$[0].stables.length()") { value(0) }
        }
    }

    @Test
    fun `deleted logins are not found`() {
        saveLogin("gone@hufly.test", deleted = true)

        search("gone@").andExpect { jsonPath("$.length()") { value(0) } }
    }

    @Test
    fun `the search returns at most 50 logins`() {
        repeat(51) { saveLogin("many$it@hufly.test") }

        search("many").andExpect { jsonPath("$.length()") { value(50) } }
    }

    @Test
    fun `a too short or too long search answers 400`() {
        search(" a ").andExpect { status { isBadRequest() } }
        search("a".repeat(101)).andExpect { status { isBadRequest() } }
        mockMvc.get("/office-t3st/api/accounts") { header("Authorization", basic()) }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `searching needs operator credentials`() {
        mockMvc.get("/office-t3st/api/accounts") { param("query", "admin") }.andExpect { status { isUnauthorized() } }
        mockMvc.get("/office-t3st/api/accounts") {
            header("Authorization", "Bearer ${jwtService.generateAccessToken(stableAdmin.id)}")
            param("query", "admin")
        }.andExpect { status { is4xxClientError() } }
    }

    @Test
    fun `without a password the server generates one, shown once, and the user must change it`() {
        val login = saveLogin("forgot@hufly.test")

        val body = resetPassword(login.id).andExpect {
            status { isOk() }
            jsonPath("$.email") { value("forgot@hufly.test") }
            header { string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")) }
        }.andReturn().response.contentAsString
        val password = objectMapper.readTree(body)["password"].asString()

        assertTrue(password.length >= 12)
        assertTrue(loginWorks("forgot@hufly.test", password))
        assertTrue(!loginWorks("forgot@hufly.test", "old-password-1"))
        assertTrue(accountRepository.findById(login.id)!!.mustChangePassword)
    }

    @Test
    fun `a new password logs the login out everywhere, other logins stay`() {
        val login = saveLogin("stolen@hufly.test")
        val other = saveLogin("other@hufly.test")
        refreshTokenRepository.save(RefreshToken(userId = login.id, hashedToken = "phone-${login.id}", expiresAt = Long.MAX_VALUE, createdAt = 0L))
        refreshTokenRepository.save(RefreshToken(userId = login.id, hashedToken = "tablet-${login.id}", expiresAt = Long.MAX_VALUE, createdAt = 0L))
        refreshTokenRepository.save(RefreshToken(userId = other.id, hashedToken = "phone-${other.id}", expiresAt = Long.MAX_VALUE, createdAt = 0L))

        resetPassword(login.id).andExpect { status { isOk() } }

        assertEquals(emptyList(), refreshTokenRepository.findByUserId(login.id))
        assertEquals(1, refreshTokenRepository.findByUserId(other.id).size)
    }

    @Test
    fun `the operator can type the new password`() {
        val login = saveLogin("typed@hufly.test")

        resetPassword(login.id, """{"password":"Chosen-Wort-42"}""").andExpect {
            status { isOk() }
            jsonPath("$.password") { value("Chosen-Wort-42") }
        }

        assertTrue(loginWorks("typed@hufly.test", "Chosen-Wort-42"))
        assertTrue(accountRepository.findById(login.id)!!.mustChangePassword)
    }

    @Test
    fun `an empty typed password means generate one`() {
        val login = saveLogin("blank@hufly.test")

        val body = resetPassword(login.id, """{"password":"  "}""").andExpect { status { isOk() } }.andReturn().response.contentAsString

        assertTrue(loginWorks("blank@hufly.test", objectMapper.readTree(body)["password"].asString()))
    }

    @Test
    fun `a typed password breaking the rules answers 400 and changes nothing`() {
        val login = saveLogin("short@hufly.test")

        resetPassword(login.id, """{"password":"Short7!"}""").andExpect { status { isBadRequest() } }
        resetPassword(login.id, """{"password":"Aa1!${"ä".repeat(35)}"}""").andExpect { status { isBadRequest() } }
        resetPassword(login.id, """{"password":"chosen-wort-42"}""").andExpect { status { isBadRequest() } }

        assertTrue(loginWorks("short@hufly.test", "old-password-1"))
        assertTrue(!accountRepository.findById(login.id)!!.mustChangePassword)
    }

    @Test
    fun `unknown, deleted and malformed logins answer 404 or 400`() {
        resetPassword(ObjectId.get()).andExpect { status { isNotFound() } }
        resetPassword(saveLogin("deleted@hufly.test", deleted = true).id).andExpect { status { isNotFound() } }
        mockMvc.post("/office-t3st/api/accounts/not-an-id/password") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `resetting needs operator credentials and JSON`() {
        val login = saveLogin("guarded@hufly.test")

        mockMvc.post("/office-t3st/api/accounts/${login.id.toHexString()}/password") {
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isUnauthorized() } }
        mockMvc.post("/office-t3st/api/accounts/${login.id.toHexString()}/password") {
            header("Authorization", basic())
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            content = "password=Chosen-Wort-42"
        }.andExpect { status { isUnsupportedMediaType() } }

        assertTrue(loginWorks("guarded@hufly.test", "old-password-1"))
    }
}
