package com.lerchenflo.hufly.server.usergroup

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.access.AccessService
import com.lerchenflo.hufly.server.core.idempotentCreate
import com.lerchenflo.hufly.server.repository.UserGroupRepository
import com.lerchenflo.hufly.server.repository.UserRepository
import com.lerchenflo.hufly.server.tag.model.Permission
import com.lerchenflo.hufly.server.user.model.User
import com.lerchenflo.hufly.server.usergroup.model.UserGroup
import org.bson.types.ObjectId
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/** User groups (Gruppen) belong to the stable. Only the admin and EVENT_EDIT holders read and write them. */
@Service
class UserGroupService(
    private val groupRepository: UserGroupRepository,
    private val userRepository: UserRepository,
    private val accessService: AccessService,
    private val clock: Clock,
) {
    fun createGroup(requester: User, name: String, userIds: List<ObjectId>, clientId: String? = null): UserGroup {
        accessService.requirePermission(requester, Permission.EVENT_EDIT)
        return idempotentCreate(clientId, { groupRepository.findByStableIdAndClientId(requester.stableId, it) }) {
            groupRepository.save(
                UserGroup(
                    stableId = requester.stableId, name = name, userIds = currentMembers(requester, userIds), updatedAt = clock.millis(),
                    updatedBy = requester.id, clientId = clientId,
                )
            )
        }
    }

    fun updateGroup(requester: User, groupId: ObjectId, name: String, userIds: List<ObjectId>): UserGroup {
        accessService.requirePermission(requester, Permission.EVENT_EDIT)
        val group = ownGroup(requester, groupId)
        return groupRepository.save(
            group.copy(name = name, userIds = currentMembers(requester, userIds), updatedAt = clock.millis(), updatedBy = requester.id)
        )
    }

    fun deleteGroup(requester: User, groupId: ObjectId) {
        accessService.requirePermission(requester, Permission.EVENT_EDIT)
        val group = ownGroup(requester, groupId)
        groupRepository.save(group.copy(deleted = true, updatedAt = clock.millis(), updatedBy = requester.id))
    }

    /** Empty without EVENT_EDIT, so the sync of someone who lost the right removes their local copies. */
    fun visibleGroups(requester: User): List<UserGroup> =
        if (Permission.EVENT_EDIT in accessService.effectivePermissions(requester)) {
            groupRepository.findByStableIdAndDeletedFalse(requester.stableId)
        } else {
            emptyList()
        }

    /** A membership ended ([actorId] removed it, or the member left). An emptied group stays. */
    fun removeMember(member: User, actorId: ObjectId) {
        val now = clock.millis()
        groupRepository.findByStableIdAndDeletedFalse(member.stableId).filter { member.id in it.userIds }.forEach {
            groupRepository.save(it.copy(userIds = it.userIds - member.id, updatedAt = now, updatedBy = actorId))
        }
    }

    /** Ids of former members, other stables or nobody are dropped, not rejected: offline clients may not know yet. */
    private fun currentMembers(requester: User, userIds: List<ObjectId>): List<ObjectId> {
        val memberIds = userRepository.findByStableIdAndDeletedFalse(requester.stableId).mapTo(mutableSetOf()) { it.id }
        return userIds.distinct().filter { it in memberIds }
    }

    private fun ownGroup(requester: User, id: ObjectId): UserGroup =
        groupRepository.findById(id)?.takeIf { it.stableId == requester.stableId && !it.deleted }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found")
}
