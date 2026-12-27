package com.lerchenflo.hufly.server.repository

import com.lerchenflo.hufly.server.usergroup.model.UserGroup
import org.bson.types.ObjectId
import org.springframework.data.repository.Repository

interface UserGroupRepository : Repository<UserGroup, ObjectId> {
    fun deleteByStableId(stableId: ObjectId): Long
    fun save(group: UserGroup): UserGroup
    fun findById(id: ObjectId): UserGroup?
    fun findByStableIdAndClientId(stableId: ObjectId, clientId: String): UserGroup?
    fun findByStableIdAndDeletedFalse(stableId: ObjectId): List<UserGroup>
}
