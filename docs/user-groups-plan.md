# User groups ("Gruppen") - Plan
Status: in progress · Date: 2026-12-27

## Goal
Named lists of members. Whoever creates events taps a group in the invite sheet and all its members are selected. Requested by the client session, which reported decisions 1-3; the user confirmed them with the plan.

## Scope / non-goals
- In: `/usergroups` create, edit, delete and sync; cleanup when a member or stable goes; change hint.
- Not: anything on events or invitations. They keep storing people; a later group change never touches existing events. No pushes, no client code.

## Decisions
| # | Question | Decision | Why | Date |
|---|---|---|---|---|
| 1 | Owner of a group | The stable, shared | user (via client session) | 2026-12-27 |
| 2 | Create, edit, delete | Admin and EVENT_EDIT, every group of the stable | user (via client session) | 2026-12-27 |
| 3 | Read | Only admin and EVENT_EDIT | user (via client session) | 2026-12-27 |
| 4 | Unknown, foreign or deleted `userIds` on write | Dropped silently (malformed ids: 400) | client contract; `/horsegroups` answers 400 for ids that never existed, so this differs on purpose | 2026-12-27 |
| 5 | Sync type | IdTimeStamp list (`deltaSync`) | few groups per stable; losing or gaining EVENT_EDIT then works without re-stamping rows | 2026-12-27 |
| 6 | Privacy page | Not changed | user | 2026-12-27 |
| 7 | Tests | New tests and the full suite in every step | user | 2026-12-27 |

## Reuse
- `core/sync/DeltaSync.kt` `deltaSync`, `requireValidSyncRequest`: with an empty server list it already answers every sent id in `deletedEntries`, exactly what a member without the right must get.
- `core/IdempotentCreate.kt`, `core/access/AccessService.kt` (`requirePermission`, `effectivePermissions`; the admin has every permission).
- `UserRepository.findByStableIdAndDeletedFalse` for the live members (one query).
- `UserService.eraseMembership` (`user/UserService.kt:196`): the one place for removal, leaving and account deletion.
- `StableDeletionService` list of `deleteByStableId`, `ChangeListener` mapping.
- Pattern: `PaddockService` groups. Not merged into one generic group: other rights, other id type, about 30 lines shared.

## Design
Package `usergroup/` (`UserGroupController`, `UserGroupService`, `model/{UserGroup,UserGroupResponse}`), `repository/UserGroupRepository`.

Document `userGroups`: `id, stableId (indexed), name, userIds: List<ObjectId>, updatedAt, updatedBy, deleted, clientId?`, unique partial index `(stableId, clientId)`.

| Route | Body | Answer |
|---|---|---|
| `POST /usergroups` | `{name, userIds, clientId?}` | 200 group |
| `PUT /usergroups/{id}` | `{name, userIds}` | 200 group |
| `DELETE /usergroups/{id}` | - | 200, empty body, soft delete |
| `POST /usergroups/sync?page=&page_size=` | `[{id, timeStamp}]` | `{updatedEntries, deletedEntries, moreEntries}` |

- Group: `{id, stableId, name, userIds, updatedAt, updatedBy}`.
- Differs from the proposal: sync entries carry `timeStamp`, not `updatedAt`, like every other sync.
- Limits: `name` not blank, max 100; `userIds` max 500 (counted as sent), empty allowed; `clientId` 1..64. Duplicate names allowed.
- Errors: 400 invalid input, 401 no token, 403 without EVENT_EDIT (checked before the group is looked up) or `NO_STABLE`, 404 unknown, deleted or foreign group.
- Member goes: taken out of the live groups of that stable, only changed groups get a new `updatedAt`; an emptied group stays.
- Hint `usergroups` to the whole stable, collection name only, no names or members.

## Compatibility + migration
Additive: new routes, new collection, nothing to migrate. Released apps ignore unknown hint collections (to be confirmed by the client session). Server goes live before the client.

## Security + privacy
- Every query filters by `requester.stableId`; the membership comes from the token only.
- Names and members reach only admin and EVENT_EDIT holders, in responses and sync. Members are not told which groups they are in.
- A change of someone's role reaches the client as a `users` or `tags` hint, not `usergroups`: the client must sync groups after those too.
- Known small race: a group saved in the same moment a member is removed can keep that member's id. The client should ignore ids it does not know; the next edit drops it.

## Steps
1. [x] Entity, repository, service - `UserGroup.kt`, `UserGroupRepository.kt`, `UserGroupService.kt`, `FakeUserGroupRepository.kt`, `UserGroupServiceTest.kt` - unit tests - low risk, nothing calls it yet
2. [x] Routes and sync - `UserGroupController.kt`, `UserGroupResponse.kt`, `FakeRepositoryConfig.kt`, `UserGroupControllerTest.kt`, `UserSyncControllerTest.kt` - MockMvc tests incl. sync without the right
3. [x] Member and stable removal - `UserService.kt`, `StableDeletionService.kt` and their two tests - risk: shared deletion path, whole suite must stay green
4. [x] Change hint - `ChangeListener.kt`, `RealtimeIntegrationTest.kt`
5. [ ] Endpoint security check, docs - `CLAUDE.md`, `docs/domain-model.html`, `SECURITY_AUDIT.md`; then send the built contract to the client session

Rollback of every step: revert its commit; no data changes.

## Done criteria + verification
`./gradlew test` green; security check of the four routes without findings; contract sent to the client session. Deploy is the user's.

## Open points
None.
