package com.lerchenflo.hufly.server.core.security

import com.lerchenflo.hufly.server.repository.FakeRepositoryConfig
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.testdata.testStable
import com.lerchenflo.hufly.server.testdata.testUser
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** BCrypt reads at most 72 bytes, so longer new passwords are refused with 400 instead of failing with 500 (USR-5). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FakeRepositoryConfig::class)
class NewPasswordLengthTest {

    @Autowired lateinit var mockMvc: MockMvc
    @Autowired lateinit var jwtService: JwtService
    @Autowired lateinit var hashEncoder: HashEncoder
    @Autowired lateinit var userRepository: FakeUserRepository
    @Autowired lateinit var stableRepository: FakeStableRepository

    private val member = testUser(email = "member@hufly.test")
    /** 37 umlauts: 37 characters, 74 bytes. */
    private val tooLong = "ä".repeat(37)

    @BeforeTest
    fun setUp() {
        userRepository.users.clear()
        stableRepository.stables.clear()
        userRepository.saveWithLogin(member, hashEncoder.encode("OldSecret1"))
        stableRepository.save(testStable(adminUserId = member.id))
    }

    private fun changePassword(newPassword: String) = mockMvc.post("/users/me/password") {
        header("Authorization", "Bearer ${jwtService.generateAccessToken(member.accountId)}")
        contentType = MediaType.APPLICATION_JSON
        content = """{"oldPassword":"OldSecret1","newPassword":"$newPassword"}"""
    }

    @Test
    fun `registering with more than 72 bytes answers 400`() {
        mockMvc.post("/auth/register") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"long@hufly.test","password":"$tooLong","displayName":"Lang"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `changing to more than 72 bytes answers 400 and keeps the old password`() {
        changePassword(tooLong).andExpect { status { isBadRequest() } }

        assertTrue(hashEncoder.matches("OldSecret1", userRepository.accounts.findById(member.accountId)!!.hashedPassword))
    }

    @Test
    fun `exactly 72 bytes is fine`() {
        changePassword("ä".repeat(36)).andExpect { status { isOk() } }
    }
}
