# Lesson answer deadline and event reminders (server) - Plan
Status: in progress · Date: 2026-12-18

Server side of `../hufly/docs/event-reminders-plan.md` (product decisions 1-19 live there). Contract handed over by the client session on 2026-12-18.

## Goal
Lessons (`maxParticipants` set) have one answer deadline per date. From it on answers are fixed and free places open to one more waiting person every 3 hours. Events carry their own reminder times. The trainer gets results instead of one push per answer.

## Scope / non-goals
- In: placement by time, 409 rules, `reminderMinutes`, pushes (warning, opening, reminders, trainer result), end of the automatic decline.
- Out: new endpoints, quiet hours, task reminders, reminder times per series date, client code.

## Decisions
| # | Question | Decision | Why | Date |
|---|----------|----------|-----|------|
| 1 | Rounds after the start | Placement uses `min(now, start - 1 ms)`; no opening push from the start on | Client clarification, both sides equal | 2026-12-18 |
| 2 | Someone cancels after the trainer was told a number | Count goes out again at the deadline if it differs from the last number told | Trainer knows the final number | 2026-12-18 |
| 3 | Accepted after the deadline, not full yet | Trainer gets the new count each time | Trainer knows who to expect | 2026-12-18 |
| 4 | Full more than once | "ist voll" every time the last place is accepted | Always the latest state | 2026-12-18 |
| 5 | Go-live | Nothing whose time was before the go-live is pushed: reminders, warnings, openings, counts | Deployed at night, apps still old | 2026-12-18 |
| 6 | Warning missed by a downtime | Skipped when more than 1 hour late | User decision | 2026-12-18 |
| 7 | Absent on the day of the date | No warning and no "Platz frei" push; the place in the order stays | Placement must equal the client's | 2026-12-18 |
| 8 | Second line of "Platz frei" | "Fr. 09.10. 17:00 · wer zuerst zusagt, bekommt den Platz" | Explains a later "kein Platz frei" | 2026-12-18 |

Details set by this plan (approved with it):
- a. A change that moves someone up on several dates sends one push, for the earliest date (as today). Its text is "Platz frei" when that date's deadline has passed, else "Einladung".
- b. Invited after the deadline with a place: normal "Einladung" push, not "Platz frei".
- c. After the deadline a place lost by someone else's action (admin removes a person, member leaves the stable) also sends the trainer the new count.
- d. No count for a date nobody is invited to, and none at the deadline when the lesson is full.
- e. An old app splits a series without sending `reminderMinutes`: the new series takes the old one's values instead of `[120]`.
- f. Changing one date of a series counts as "last saved" for that date's reminders.
- g. `reminderMinutes` is stored and returned in the order sent.

## Reuse
- `event/LessonPlacement.kt` `seatsOn` - gets `now`; still the only place with the rule.
- `event/LessonService.kt` `movingUp` + `LessonLocks` - every change already runs through them under the lesson's lock; openings and results hook in there, so the last place cannot go twice.
- `notification/Reminders.kt` `isAbsent`, `recipients`, `send` - also for warning and opening.
- `notification/EventReminderService.kt:65` `starts` - the scan for coming dates moves to a new `event/UpcomingEvents`, used by the reminder job and the new lesson job. No second copy.
- `account/AccountMigration.kt` - pattern for the startup migration.
- Goes away: `LessonOfferTimeouts`, `EventService.declineUnanswered`, `LessonOffer` with repository.

## Design
**Event:** `reminderMinutes: List<Int>`, default `[120]` (also for stored events without it). Request field nullable: missing = `[120]` on create, stored value on update. 0 to 5 values, each 5..20160, multiple of 5, no duplicates, else 400.

**Placement** (`LessonPlacement`): `deadlineOf(key)` = effective start - (`leaveLockHours`, null/0 = 24) h; rounds and asked people as in the contract. Refusals: `Lesson: no free place`, `Lesson: leaving is locked`, `Lesson: answers are fixed`.

**`lessonDates`** (new, server-internal, replaces `lessonOffers`): one row per lesson date, unique `(eventId, occurrenceStartAt)`, only written under the lesson's lock.

| Field | Use |
|---|---|
| `movedUpAt` (invitation -> time) | no warning within 24 h after moving up |
| `startAt` | the start the fields below belong to; a moved start resets them |
| `warned` | warning once per person |
| `asked` (null until the deadline was handled) | "Platz frei" once per person; people asked before the deadline are noted without a push |
| `toldAccepted` | last count the trainer was told |

Rows go a day after the start.

**Change flow** (`movingUp`, under the lock): handle openings already due -> run the change -> whoever went from waiting to asked is pushed and noted -> trainer result. So an answer right at the deadline cannot swallow someone's push.

**`LessonDeadlines` job** (every minute, replaces `LessonOfferTimeouts`): lesson dates starting within 15 days (14 days longest lock + 24 h). Warning at deadline - 24 h, openings from the deadline on, count at the deadline. Takes the lock only when something is due; one broken event does not stop the others.

**Reminders:** per value of `reminderMinutes`; only the shortest due one, if its time is later than acceptance, last save and go-live. `SentEventReminder` gets `minutes` and the date key, new unique index. `eventReminderMinutes` in the settings only means on/off (0 = off).

**Trainer result:** new `LessonCounted` event, type `invitation_answer`, replaces `InvitationAnswered` for lessons. Never when the trainer caused it.

**Go-live time:** `core/ServerMarks` stores a named timestamp once (insert if absent). Can be removed after the rollout (`TODO.md`).

## Compatibility + migration
- Same endpoints, one new response field. `answerHours` is still validated, stored and returned, without effect.
- Startup migration (idempotent, own switch, off in unit tests): drops the old unique index of `sentEventReminders` (would allow only one reminder per start) and the collection `lessonOffers` (internal, no longer read).
- Rollback to the old server: works; it recreates its index and `lessonOffers`. Rows with several reminders per start would block the old index, then empty `sentEventReminders` first.

## Security + privacy
- No new endpoint, rights unchanged: creator or admin edits, only the invitee answers.
- Deadline and rounds use the server clock, checked under the lock.
- Pushes to invitees never mention the waiting list; counts name nobody.
- `lessonDates` is added to `StableDeletionService`.

## Steps
Each: failing test first, max 5 files, full `./gradlew test`, review, commit.

1. [x] `reminderMinutes` on create, update, response - `Event.kt`, `EventResponses.kt`, `EventController.kt`, `EventService.kt`, `EventControllerTest.kt` - risk: old apps clearing it; tested.
2. [x] Reminder record per value + index migration - `SentEventReminder.kt`, its fake, `EventMigration.kt`, 2 Mongo tests - risk: old index left; tested on real Mongo.
3. [x] Go-live mark - `ServerMarks.kt`, repository, fake, `FakeRepositoryConfig.kt`, test.
4. [x] Reminders per event - `UpcomingEvents.kt`, `EventReminderService.kt`, `EventParticipation.kt`, `NotificationPreferences.kt`, `EventReminderServiceTest.kt`.
5. [x] End of the automatic decline - `LessonOfferTimeouts.kt` (deleted), `EventService.kt`, `EventLessonTest.kt`.
6. [x] Placement by time + 409 rules - `LessonPlacement.kt`, `LessonService.kt`, `LessonPlacementTest.kt` (shared cases), `EventLessonTest.kt` - risk: differs from the client.
7. [ ] `lessonDates` row - `LessonDate.kt`, repository, fake, `FakeRepositoryConfig.kt`, Mongo test.
8. [ ] `LessonService` uses it - `LessonService.kt` + 4 tests that build it.
9. [ ] Stable deletion + dropping `lessonOffers` - `StableDeletionService.kt`, `EventMigration.kt`, 2 tests.
10. [ ] Remove `LessonOffer` - 4 files deleted, `FakeRepositoryConfig.kt`.
11. [ ] Push texts: opening, warning, count, "zusagen bis" - `NotificationEvent.kt`, `NotificationService.kt`, `NotificationServiceTest.kt`.
12. [ ] Openings and results on changes - `LessonService.kt`, `EventService.kt`, `EventOccurrenceService.kt`, `EventLessonTest.kt`.
13. [ ] Job: warning, rounds, count at the deadline - `LessonDeadlines.kt`, `LessonDeadlinesTest.kt`, `LessonService.kt`.
14. [ ] Docs - `CLAUDE.md`, `docs/domain-model.html`, `TODO.md`, this status; contract reply to the client session.

Deploy only after step 13: in between, lessons have the new rule without its pushes. Rollback per step: revert its commit.

## Done criteria + verification
- Shared cases of the contract (section 6) pass in `LessonPlacementTest` with the same numbers as the client.
- Two people taking the last place at once after the deadline: one wins, one 409.
- Job tests: downtime, moved start, absent, muted, digest, go-live, full and reopened.
- `./gradlew test` green including Mongo tests (Docker is up).
- By hand with the client on the local server: a lesson starting in about 48 h with a 24 h lock shows the warning, a later one the opening and the count.

## Open points
None.
