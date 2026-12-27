package com.lerchenflo.hufly.server.usergroup.model

/** [updatedAt] is epoch milliseconds. */
data class UserGroupResponse(val id: String, val stableId: String, val name: String, val userIds: List<String>, val updatedAt: Long, val updatedBy: String)

fun UserGroup.toUserGroupResponse() = UserGroupResponse(
    id.toHexString(), stableId.toHexString(), name, userIds.map { it.toHexString() }, updatedAt, updatedBy.toHexString(),
)
