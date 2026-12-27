package com.lerchenflo.hufly.server.usergroup

import com.lerchenflo.hufly.server.core.MAX_CLIENT_ID_LENGTH
import com.lerchenflo.hufly.server.core.access.AccessService
import com.lerchenflo.hufly.server.core.parseObjectId
import com.lerchenflo.hufly.server.core.security.requireAuth
import com.lerchenflo.hufly.server.core.sync.IdTimeStamp
import com.lerchenflo.hufly.server.core.sync.SyncResponse
import com.lerchenflo.hufly.server.core.sync.deltaSync
import com.lerchenflo.hufly.server.core.sync.requireValidSyncRequest
import com.lerchenflo.hufly.server.usergroup.model.UserGroupResponse
import com.lerchenflo.hufly.server.usergroup.model.toUserGroupResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/usergroups")
class UserGroupController(
    private val accessService: AccessService,
    private val userGroupService: UserGroupService,
) {

    data class UserGroupRequest(
        @field:NotBlank @field:Size(max = 100) val name: String,
        /** As many as an event takes invitees. */
        @field:Size(max = 500) val userIds: List<String> = emptyList(),
        /** Only read on create. */
        @field:Size(min = 1, max = MAX_CLIENT_ID_LENGTH) val clientId: String? = null,
    )

    @PostMapping
    fun createGroup(@Valid @RequestBody request: UserGroupRequest): UserGroupResponse {
        val requester = accessService.requester(requireAuth())
        return userGroupService.createGroup(requester, request.name, request.userIds.map(::parseObjectId), request.clientId).toUserGroupResponse()
    }

    @PutMapping("/{groupId}")
    fun updateGroup(@PathVariable groupId: String, @Valid @RequestBody request: UserGroupRequest): UserGroupResponse {
        val requester = accessService.requester(requireAuth())
        return userGroupService.updateGroup(requester, parseObjectId(groupId), request.name, request.userIds.map(::parseObjectId))
            .toUserGroupResponse()
    }

    @DeleteMapping("/{groupId}")
    fun deleteGroup(@PathVariable groupId: String) {
        val requester = accessService.requester(requireAuth())
        userGroupService.deleteGroup(requester, parseObjectId(groupId))
    }

    /** Open to every member, but only the admin and EVENT_EDIT holders get groups, see [UserGroupService.visibleGroups]. */
    @PostMapping("/sync")
    fun syncGroups(
        @RequestParam(value = "page", defaultValue = "0") page: Int,
        @RequestParam(value = "page_size", defaultValue = "400") pageSize: Int,
        @RequestBody clientEntries: List<IdTimeStamp>,
    ): SyncResponse<UserGroupResponse> {
        val requester = accessService.requester(requireAuth())
        requireValidSyncRequest(page, pageSize, clientEntries)
        return deltaSync(userGroupService.visibleGroups(requester), clientEntries, page, pageSize, toResponse = { it.toUserGroupResponse() })
    }
}
