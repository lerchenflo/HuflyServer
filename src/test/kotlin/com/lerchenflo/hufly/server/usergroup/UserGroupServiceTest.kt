package com.lerchenflo.hufly.server.usergroup

import com.lerchenflo.hufly.server.core.access.AccessService
import com.lerchenflo.hufly.server.core.security.MutableClock
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.repository.FakeTagRepository
import com.lerchenflo.hufly.server.repository.FakeUserGroupRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.tag.model.Permission
import com.lerchenflo.hufly.server.testdata.OTHER_STABLE_ID
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import com.lerchenflo.hufly.server.testdata.days
import com.lerchenflo.hufly.server.testdata.testStable
import com.lerchenflo.hufly.server.testdata.testTag
import com.lerchenflo.hufly.server.testdata.testUser
import com.lerchenflo.hufly.server.usergroup.model.UserGroup
import org.bson.types.ObjectId
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** User groups (Gruppen): shared by the stable, only for the admin and EVENT_EDIT holders (EVT-8). */
class UserGroupServiceTest {

    private val clock = MutableClock()
    private val userRepository = FakeUserRepository()
    private val stableRepository = FakeStableRepository()
    private val tagRepository = FakeTagRepository()
    private val groupRepository = FakeUserGroupRepository()
    private val accessService = AccessService(userRepository, userRepository.accounts, stableRepository, tagRepository)
    private val service = UserGroupService(groupRepository, userRepository, accessService, clock)

    private val admin = testUser()
    private val trainerTag = testTag(permissions = setOf(Permission.EVENT_EDIT))
    private val viewerTag = testTag(permissions = setOf(Permission.EVENT_VIEW))
    private val trainer = testUser(roleTagIds = listOf(trainerTag.id))
    private val viewer = testUser(roleTagIds = listOf(viewerTag.id))
    private val anna = testUser()
    private val ben = testUser()
    private val gone = testUser(deleted = true)
    private val foreigner = testUser(stableId = OTHER_STABLE_ID)

    @BeforeTest
    fun setUp() {
        listOf(admin, trainer, viewer, anna, ben, gone, foreigner).forEach { userRepository.save(it) }
        listOf(trainerTag, viewerTag).forEach { tagRepository.save(it) }
        stableRepository.save(testStable(adminUserId = admin.id))
        clock.advance(days(1))
    }

    private fun assertStatus(status: HttpStatus, block: () -> Unit) {
        assertEquals(status, assertFailsWith<ResponseStatusException> { block() }.statusCode)
    }

    private fun group(vararg userIds: ObjectId, stableId: ObjectId = STABLE_ID, deleted: Boolean = false) =
        groupRepository.save(UserGroup(stableId = stableId, name = "Anfänger", userIds = userIds.toList(), updatedAt = 0L, updatedBy = admin.id, deleted = deleted))

    private fun stored(id: ObjectId) = groupRepository.findById(id)!!

    @Test
    fun `an EVENT_EDIT holder creates a group for the own stable`() {
        val group = service.createGroup(trainer, "Anfänger", listOf(anna.id, ben.id))

        val stored = stored(group.id)
        assertEquals(STABLE_ID, stored.stableId)
        assertEquals("Anfänger", stored.name)
        assertEquals(listOf(anna.id, ben.id), stored.userIds)
        assertEquals(clock.millis() to trainer.id, stored.updatedAt to stored.updatedBy)
    }

    @Test
    fun `duplicates and everyone who is no current member are dropped`() {
        val sent = listOf(anna.id, gone.id, foreigner.id, ObjectId.get(), anna.id, ben.id)

        val created = service.createGroup(admin, "Anfänger", sent)
        val updated = service.updateGroup(admin, group().id, "Anfänger", sent)

        assertEquals(listOf(anna.id, ben.id), created.userIds)
        assertEquals(listOf(anna.id, ben.id), updated.userIds)
    }

    @Test
    fun `a retried create answers the first group`() {
        val first = service.createGroup(trainer, "Anfänger", listOf(anna.id), clientId = "c1")

        val retry = service.createGroup(trainer, "Anfänger", listOf(anna.id), clientId = "c1")

        assertEquals(first.id, retry.id)
        assertEquals(1, groupRepository.groups.size)
    }

    @Test
    fun `two groups may have the same name`() {
        service.createGroup(trainer, "Anfänger", emptyList())
        service.createGroup(trainer, "Anfänger", emptyList())

        assertEquals(2, groupRepository.groups.size)
    }

    @Test
    fun `an EVENT_EDIT holder edits a group someone else created`() {
        val group = group(anna.id)

        service.updateGroup(trainer, group.id, "Fortgeschrittene", listOf(ben.id))

        val stored = stored(group.id)
        assertEquals("Fortgeschrittene" to listOf(ben.id), stored.name to stored.userIds)
        assertEquals(clock.millis() to trainer.id, stored.updatedAt to stored.updatedBy)
    }

    @Test
    fun `deleting keeps the row as deleted`() {
        val group = group(anna.id)

        service.deleteGroup(trainer, group.id)

        val stored = stored(group.id)
        assertTrue(stored.deleted)
        assertEquals(clock.millis() to trainer.id, stored.updatedAt to stored.updatedBy)
    }

    @Test
    fun `members without EVENT_EDIT cannot write`() {
        val group = group(anna.id)

        listOf(anna, viewer).forEach { member ->
            assertStatus(HttpStatus.FORBIDDEN) { service.createGroup(member, "Meine", emptyList()) }
            assertStatus(HttpStatus.FORBIDDEN) { service.updateGroup(member, group.id, "Meine", emptyList()) }
            assertStatus(HttpStatus.FORBIDDEN) { service.deleteGroup(member, group.id) }
        }
        assertEquals(listOf(group), groupRepository.groups)
    }

    @Test
    fun `unknown, deleted and foreign groups answer 404`() {
        listOf(ObjectId.get(), group(deleted = true).id, group(stableId = OTHER_STABLE_ID).id).forEach { id ->
            assertStatus(HttpStatus.NOT_FOUND) { service.updateGroup(admin, id, "Neu", emptyList()) }
            assertStatus(HttpStatus.NOT_FOUND) { service.deleteGroup(admin, id) }
        }
    }

    @Test
    fun `admin and EVENT_EDIT holders see the live groups of their stable`() {
        val group = group(anna.id)
        group(deleted = true)
        group(stableId = OTHER_STABLE_ID)

        assertEquals(listOf(group), service.visibleGroups(admin))
        assertEquals(listOf(group), service.visibleGroups(trainer))
    }

    @Test
    fun `other members see no groups, not even their own`() {
        group(anna.id, viewer.id)

        assertEquals(emptyList(), service.visibleGroups(anna))
        assertEquals(emptyList(), service.visibleGroups(viewer))
    }

    @Test
    fun `a member who goes leaves every group of the stable, an emptied one stays`() {
        val both = group(anna.id, ben.id)
        val only = group(anna.id)

        service.removeMember(anna, admin.id)

        assertEquals(listOf(ben.id), stored(both.id).userIds)
        assertEquals(emptyList(), stored(only.id).userIds)
        listOf(both, only).map { stored(it.id) }.forEach {
            assertEquals(false, it.deleted)
            assertEquals(clock.millis() to admin.id, it.updatedAt to it.updatedBy)
        }
    }

    @Test
    fun `groups without the member stay untouched`() {
        val group = group(ben.id)

        service.removeMember(anna, admin.id)

        assertEquals(group, stored(group.id))
    }
}
