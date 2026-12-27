package com.lerchenflo.hufly.server.usergroup

import com.lerchenflo.hufly.server.core.security.JwtService
import com.lerchenflo.hufly.server.repository.FakeRepositoryConfig
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.repository.FakeTagRepository
import com.lerchenflo.hufly.server.repository.FakeUserGroupRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.tag.model.Permission
import com.lerchenflo.hufly.server.testdata.OTHER_STABLE_ID
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import com.lerchenflo.hufly.server.testdata.testStable
import com.lerchenflo.hufly.server.testdata.testTag
import com.lerchenflo.hufly.server.testdata.testUser
import com.lerchenflo.hufly.server.usergroup.model.UserGroup
import org.bson.types.ObjectId
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** User groups: HTTP mapping, validation and sync. Business rules live in UserGroupServiceTest. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FakeRepositoryConfig::class)
class UserGroupControllerTest {

    @Autowired lateinit var mockMvc: MockMvc
    @Autowired lateinit var jwtService: JwtService
    @Autowired lateinit var userRepository: FakeUserRepository
    @Autowired lateinit var stableRepository: FakeStableRepository
    @Autowired lateinit var tagRepository: FakeTagRepository
    @Autowired lateinit var groupRepository: FakeUserGroupRepository

    private val trainerTag = testTag(permissions = setOf(Permission.EVENT_EDIT))
    private val admin = testUser()
    private val trainer = testUser(roleTagIds = listOf(trainerTag.id))
    private val anna = testUser()

    @BeforeTest
    fun setUp() {
        userRepository.users.clear()
        stableRepository.stables.clear()
        tagRepository.tags.clear()
        groupRepository.groups.clear()
        listOf(admin, trainer, anna).forEach { userRepository.save(it) }
        tagRepository.save(trainerTag)
        stableRepository.save(testStable(adminUserId = admin.id))
    }

    private fun call(method: HttpMethod, path: String, body: String? = null, userId: ObjectId? = trainer.id) =
        mockMvc.request(method, path) {
            if (userId != null) header("Authorization", "Bearer ${jwtService.generateAccessToken(userId)}")
            if (body != null) {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }
        }

    private fun group(stableId: ObjectId = STABLE_ID, updatedAt: Long = 5L) = groupRepository.save(
        UserGroup(stableId = stableId, name = "Anfänger", userIds = listOf(anna.id), updatedAt = updatedAt, updatedBy = admin.id)
    )

    @Test
    fun `create answers the whole group`() {
        call(HttpMethod.POST, "/usergroups", """{"name":"Anfänger","userIds":["${anna.id.toHexString()}"],"clientId":"c1"}""").andExpect {
            status { isOk() }
            val stored = groupRepository.groups.single()
            assertEquals("c1", stored.clientId)
            jsonPath("$.id") { value(stored.id.toHexString()) }
            jsonPath("$.stableId") { value(STABLE_ID.toHexString()) }
            jsonPath("$.name") { value("Anfänger") }
            jsonPath("$.userIds[0]") { value(anna.id.toHexString()) }
            jsonPath("$.updatedAt") { value(stored.updatedAt) }
            jsonPath("$.updatedBy") { value(trainer.id.toHexString()) }
        }
    }

    @Test
    fun `edit answers the changed group`() {
        val group = group()

        call(HttpMethod.PUT, "/usergroups/${group.id.toHexString()}", """{"name":"Alle","userIds":[]}""").andExpect {
            status { isOk() }
            jsonPath("$.name") { value("Alle") }
            jsonPath("$.userIds.length()") { value(0) }
        }
    }

    @Test
    fun `delete is soft`() {
        val group = group()

        call(HttpMethod.DELETE, "/usergroups/${group.id.toHexString()}").andExpect { status { isOk() } }

        assertTrue(groupRepository.findById(group.id)!!.deleted)
    }

    @Test
    fun `invalid input answers 400`() {
        val tooMany = List(501) { "\"${anna.id.toHexString()}\"" }.joinToString(",")
        listOf(
            """{"name":" ","userIds":[]}""",
            """{"name":"${"x".repeat(101)}","userIds":[]}""",
            """{"name":"A","userIds":["nope"]}""",
            """{"name":"A","userIds":[$tooMany]}""",
            """{"name":"A","userIds":[],"clientId":""}""",
        ).forEach { body ->
            call(HttpMethod.POST, "/usergroups", body).andExpect { status { isBadRequest() } }
        }
        call(HttpMethod.PUT, "/usergroups/nope", """{"name":"A","userIds":[]}""").andExpect { status { isBadRequest() } }
        assertEquals(0, groupRepository.groups.size)
    }

    @Test
    fun `the largest group is accepted`() {
        val ids = List(500) { "\"${ObjectId.get().toHexString()}\"" }.joinToString(",")

        call(HttpMethod.POST, "/usergroups", """{"name":"${"x".repeat(100)}","userIds":[$ids]}""").andExpect { status { isOk() } }
    }

    @Test
    fun `every route needs a token`() {
        val id = group().id.toHexString()
        listOf(
            Triple(HttpMethod.POST, "/usergroups", """{"name":"A","userIds":[]}"""),
            Triple(HttpMethod.PUT, "/usergroups/$id", """{"name":"A","userIds":[]}"""),
            Triple(HttpMethod.DELETE, "/usergroups/$id", null),
            Triple(HttpMethod.POST, "/usergroups/sync", "[]"),
        ).forEach { (method, path, body) ->
            call(method, path, body, userId = null).andExpect { status { isUnauthorized() } }
        }
    }

    @Test
    fun `writes without the right answer 403`() {
        val id = group().id.toHexString()

        call(HttpMethod.POST, "/usergroups", """{"name":"A","userIds":[]}""", anna.id).andExpect { status { isForbidden() } }
        call(HttpMethod.PUT, "/usergroups/$id", """{"name":"A","userIds":[]}""", anna.id).andExpect { status { isForbidden() } }
        call(HttpMethod.DELETE, "/usergroups/$id", userId = anna.id).andExpect { status { isForbidden() } }
    }

    @Test
    fun `sync sends what the client lacks and names what is gone`() {
        val known = group()
        val changed = group(updatedAt = 9L)
        val foreign = group(stableId = OTHER_STABLE_ID)
        val sent = listOf(known, changed, foreign).joinToString(",", "[", "]") { """{"id":"${it.id.toHexString()}","timeStamp":5}""" }

        call(HttpMethod.POST, "/usergroups/sync", sent).andExpect {
            status { isOk() }
            jsonPath("$.updatedEntries.length()") { value(1) }
            jsonPath("$.updatedEntries[0].id") { value(changed.id.toHexString()) }
            jsonPath("$.deletedEntries.length()") { value(1) }
            jsonPath("$.deletedEntries[0]") { value(foreign.id.toHexString()) }
            jsonPath("$.moreEntries") { value(false) }
        }
    }

    @Test
    fun `sync without the right answers 200, no groups and every sent id as deleted`() {
        val known = group()
        group()

        call(HttpMethod.POST, "/usergroups/sync", """[{"id":"${known.id.toHexString()}","timeStamp":5}]""", anna.id).andExpect {
            status { isOk() }
            jsonPath("$.updatedEntries.length()") { value(0) }
            jsonPath("$.deletedEntries.length()") { value(1) }
            jsonPath("$.deletedEntries[0]") { value(known.id.toHexString()) }
        }
    }

    @Test
    fun `sync pages the groups`() {
        repeat(3) { group() }

        call(HttpMethod.POST, "/usergroups/sync?page=0&page_size=2", "[]").andExpect {
            jsonPath("$.updatedEntries.length()") { value(2) }
            jsonPath("$.moreEntries") { value(true) }
        }
        call(HttpMethod.POST, "/usergroups/sync?page=1&page_size=2", "[]").andExpect {
            jsonPath("$.updatedEntries.length()") { value(1) }
            jsonPath("$.moreEntries") { value(false) }
        }
    }
}
