package com.lerchenflo.hufly.server.usergroup.model

import com.lerchenflo.hufly.server.core.sync.TimestampSynced
import org.bson.types.ObjectId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document

/** A named list of members, a shortcut when inviting to events. Events store the invited people, never the group. */
@Document("userGroups")
@CompoundIndex(name = "stableId_clientId", def = "{'stableId': 1, 'clientId': 1}", unique = true, partialFilter = "{'clientId': {\$type: 'string'}}")
data class UserGroup(
    @Id override val id: ObjectId = ObjectId.get(),
    @Indexed val stableId: ObjectId,
    val name: String,
    val userIds: List<ObjectId>,
    override val updatedAt: Long,
    val updatedBy: ObjectId,
    val deleted: Boolean = false,
    /** The client's local id, see [com.lerchenflo.hufly.server.core.idempotentCreate]. */
    val clientId: String? = null,
) : TimestampSynced
