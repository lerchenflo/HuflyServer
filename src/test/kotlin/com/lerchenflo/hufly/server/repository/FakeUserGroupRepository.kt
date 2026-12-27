package com.lerchenflo.hufly.server.repository

import com.lerchenflo.hufly.server.usergroup.model.UserGroup
import org.bson.types.ObjectId

class FakeUserGroupRepository : UserGroupRepository {
    val groups = mutableListOf<UserGroup>()

    override fun deleteByStableId(stableId: ObjectId): Long = groups.count { it.stableId == stableId }.toLong().also { groups.removeIf { it.stableId == stableId } }

    override fun save(group: UserGroup): UserGroup {
        groups.requireUniqueClientId(group, { it.id }, { it.stableId }, { it.clientId })
        groups.removeIf { it.id == group.id }
        groups += group
        return group
    }

    override fun findById(id: ObjectId): UserGroup? = groups.firstOrNull { it.id == id }

    override fun findByStableIdAndClientId(stableId: ObjectId, clientId: String): UserGroup? =
        groups.firstOrNull { it.stableId == stableId && it.clientId == clientId }

    override fun findByStableIdAndDeletedFalse(stableId: ObjectId): List<UserGroup> =
        groups.filter { it.stableId == stableId && !it.deleted }
}
