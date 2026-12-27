# Security audit

Latest full scan: 2026-12-10, all endpoints, the socket and the auth setup (checklist: `spring-endpoint-security-check`). `/usergroups` checked separately on 2026-12-27. Rerun after bigger changes and update this file.

Identity column found by script (first statements of each handler); target checks verified per service by reading the loaders and validators, sampled, not line by line per route.

## Route table

| Route | Caller identity from | Target ids checked against caller | Verdict |
|---|---|---|---|
| POST /absences | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /absences/{absenceId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /absences/{absenceId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /absences/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /accounts/me | requireAuth() -> account | own account only | secure |
| PUT /accounts/me/joinrequest | requireAuth() -> account | own account only | secure |
| DELETE /accounts/me/joinrequest | requireAuth() -> account | own account only | secure |
| POST /accounts/me/stable | requireAuth() -> account | own account only | secure |
| GET /stables/me/joinrequests | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /stables/me/joinrequests/{requestId}/accept | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /stables/me/joinrequests/{requestId}/decline | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /auth/login | none (public by function) | - | secure |
| POST /auth/register | none (public by function) | - | secure (F1 fixed) |
| POST /auth/refresh | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /auth/logout | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /auth/logout-all | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /users/me/sessions | requireAuth() -> account | own account only | secure |
| DELETE /users/me/sessions/{sessionId} | requireAuth() -> account | own account only | secure |
| POST /events | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /events/{eventId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /events/{eventId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /events/{eventId}/invitations | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /events/{eventId}/occurrences/{occurrenceStartAt} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /eventinvitations/{invitationId}/occurrences/{occurrenceStartAt}/answer | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /eventinvitations/{invitationId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /eventinvitations/{invitationId}/answer | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /events/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /eventinvitations/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /eventoccurrences/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /eventoccurrenceanswers/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /foodplans | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /foodplans/{planId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /foodplans/{planId}/copy | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /foodplans/{planId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /foodplans/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /horses | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horses/{horseId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horses/{horseId}/medications | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horses/{horseId}/notes | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horses/{horseId}/paddockrules | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horses/{horseId}/foodplan | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horses/{horseId}/picture | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /horses/{horseId}/picture | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /horses/{horseId}/picture | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /horses/{horseId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /horses/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /horselogs | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horselogs/{entryId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /horselogs/{entryId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /horselogs/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /notes | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /notes/{noteId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /notes/{noteId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /notes/{noteId}/read | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /notes/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /users/me/pushtoken | requireAuth() -> account | own account only | secure |
| DELETE /users/me/pushtoken | requireAuth() -> account | own account only | secure |
| GET \{OPERATOR_PATH} | HTTP Basic, role OPERATOR | operator sees all (by design) | secure |
| GET \{OPERATOR_PATH}/api/stables | HTTP Basic, role OPERATOR | operator sees all (by design) | secure |
| POST \{OPERATOR_PATH}/api/stables | HTTP Basic, role OPERATOR | operator sees all (by design) | secure |
| DELETE \{OPERATOR_PATH}/api/stables/{id} | HTTP Basic, role OPERATOR | operator sees all (by design) | secure |
| GET \{OPERATOR_PATH}/api/accounts | HTTP Basic, role OPERATOR | operator sees all (by design) | secure |
| POST \{OPERATOR_PATH}/api/accounts/{id}/password | HTTP Basic, role OPERATOR | operator sees all (by design) | secure |
| POST /paddocks | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /paddocks/{paddockId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /paddocks/{paddockId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /paddocks/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /horsegroups | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horsegroups/{groupId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /horsegroups/{groupId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /horsegroups/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /usergroups | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + EVENT_EDIT check in UserGroupService | secure |
| PUT /usergroups/{groupId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + EVENT_EDIT check in UserGroupService | secure |
| DELETE /usergroups/{groupId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + EVENT_EDIT check in UserGroupService | secure |
| POST /usergroups/sync | requireAuth() -> membership (X-Stable-Id) | own stable only, empty without EVENT_EDIT | secure |
| POST /horseconflicts | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /horseconflicts/{conflictId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /horseconflicts/{conflictId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /horseconflicts/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /paddockassignments | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /paddockassignments/{assignmentId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /paddockassignments/{assignmentId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /paddockassignments/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /stables/me/mealtimes | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /stables/me/mealtimes | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /stables/me | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /stables/me/invitecode | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /stables/me/invitecode | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /tags/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /tags | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /tags/{tagId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /tags/{tagId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /tasks | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /tasks/{taskId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /tasks/{taskId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /tasks/{taskId}/done | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /tasks/{taskId}/occurrences/{occurrenceDueAt} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /tasks/{taskId}/occurrences/{occurrenceDueAt}/done | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /tasks/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /tasks/taskoccurrences/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /users/me | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /users/sync | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /users/me | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /users/me/picture | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /users/me/picture | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /users/{userId}/picture | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /users/{userId}/picture | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /users/{userId}/picture | requireAuth() -> account | own account only | secure |
| POST /users/me/password | requireAuth() -> account | own account only | secure (F1 fixed) |
| DELETE /users/me | requireAuth() -> account | own account only | secure |
| DELETE /users/me/membership | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /users | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| PUT /users/{userId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| DELETE /users/{userId} | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| POST /users/{userId}/password-reset | requireAuth() -> membership (X-Stable-Id) | stable-scoped loaders + role/permission checks | secure |
| GET /users/me/settings | requireAuth() -> account | own account only | secure |
| PUT /users/me/settings | requireAuth() -> account | own account only | secure |
| GET /public/stats | none (public by function) | - | secure |
| WS /ws (STOMP) | JWT on handshake | subscribe only /user/queue/changes, no SEND | secure |
| ports (docker-compose.yml) | - | - | not checked (left out by the owner, 2026-12-09) |

## Findings

| # | Severity | Location | Issue | Suggested fix |
|---|---|---|---|---|
| F1 | LOW, fixed 2026-12-10 | AuthController.kt:44 (register `password` max 200), UserController.kt:67 (`newPassword` max 200) | BCrypt (Spring Security 7.1.1) throws IllegalArgumentException above 72 bytes: register/change password answer 500 instead of 400 (verified in jshell and by test) | Fixed: `requireNewPassword` (8 chars to 72 bytes, else 400) on register, password change and operator reset |
| F2 | LOW, fixed 2026-12-10 | application.properties:12 `spring.web.error.include-message=always` | Unhandled exceptions (500) put their raw message into the response body (library/Mongo texts such as duplicate-key details, confirmed by `ErrorBodyTest`); handled 4xx use server-written reasons | Fixed: `core/SafeErrorAttributes` answers 5xx from unhandled exceptions with "Internal Server Error"; `ResponseStatusException` reasons stay |
| F3 | MEDIUM (known, TODO.md) | SecurityConfig / edge | No general rate limit for unauthenticated requests or per user API calls (only logins, registrations, invite codes, picture uploads) | Per-IP limiter ahead of the auth filter or at the reverse proxy |
| F4 | LOW (known, TODO.md) | client-enforced `mustChangePassword` | Admin/operator know a generated password until the user changes it | Server-side enforcement if needed |
| F5 | LOW | UserGroupService.kt `updateGroup` / `removeMember` | A group saved in the same moment a member is removed can keep that member's id (check, then save). Only the id of an anonymised row, seen by EVENT_EDIT holders; the next edit drops it | Accept, or an atomic `$pull` after the membership is erased |
| F6 | NOTE | ChangeListener.kt `usergroups` | The change hint goes to every member, so members without EVENT_EDIT can tell that some group changed, not which or what | Accept (decided with the contract), or a hint target by permission |

Checked and fine: every non-public route starts with requireAuth()/requireOperator(); JWT signature, expiry and `type` claim verified, refresh tokens never accepted as access tokens; all version and IdTimeStamp syncs filter by the requester's stableId; id loaders check stableId (horses, notes, invitations, join requests (atomic resolvePending with stableId), absences, tasks); ids in bodies (assignees, horses, owner, co-riders, food plans, tags, role tags) checked against the stable; responses never carry password hashes or tokens; picture files named by enum + ObjectId; settings capped at 100 entries, 100/5000 chars; operator API JSON only (CSRF), XSS-safe page; STOMP receive-only; public /public/stats answers three totals, cached 5 min.
