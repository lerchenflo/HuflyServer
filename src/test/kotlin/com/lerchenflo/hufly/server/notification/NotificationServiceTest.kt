package com.lerchenflo.hufly.server.notification

import com.lerchenflo.hufly.server.absence.model.Absence
import com.lerchenflo.hufly.server.authentication.model.RefreshToken
import com.lerchenflo.hufly.server.core.logging.LogUser
import com.lerchenflo.hufly.server.core.notification.EventChange
import com.lerchenflo.hufly.server.core.notification.EventChanged
import com.lerchenflo.hufly.server.core.notification.EventInvited
import com.lerchenflo.hufly.server.core.notification.InvitationAnswered
import com.lerchenflo.hufly.server.core.notification.LessonAnswersEnding
import com.lerchenflo.hufly.server.core.notification.LessonCounted
import com.lerchenflo.hufly.server.core.notification.LessonPlaceOffered
import com.lerchenflo.hufly.server.core.notification.NotePosted
import com.lerchenflo.hufly.server.core.notification.TaskAssigned
import com.lerchenflo.hufly.server.core.recurrence.Recurrence
import com.lerchenflo.hufly.server.core.recurrence.RecurrenceFrequency
import com.lerchenflo.hufly.server.core.security.MutableClock
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.note.model.StableNote
import com.lerchenflo.hufly.server.notification.model.PushMessage
import com.lerchenflo.hufly.server.notification.model.PushPlatform
import com.lerchenflo.hufly.server.repository.FakeAbsenceRepository
import com.lerchenflo.hufly.server.repository.FakeDigestItemRepository
import com.lerchenflo.hufly.server.repository.FakeEventRepository
import com.lerchenflo.hufly.server.repository.FakeNoteRepository
import com.lerchenflo.hufly.server.repository.FakeRefreshTokenRepository
import com.lerchenflo.hufly.server.repository.FakeTaskRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.repository.FakeUserSettingsRepository
import com.lerchenflo.hufly.server.task.model.StableTask
import com.lerchenflo.hufly.server.testdata.OTHER_STABLE_ID
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import com.lerchenflo.hufly.server.testdata.days
import com.lerchenflo.hufly.server.testdata.epochDay
import com.lerchenflo.hufly.server.testdata.hours
import com.lerchenflo.hufly.server.testdata.millis
import com.lerchenflo.hufly.server.testdata.minutes
import com.lerchenflo.hufly.server.testdata.testUser
import com.lerchenflo.hufly.server.user.model.User
import com.lerchenflo.hufly.server.user.model.UserSettings
import org.bson.types.ObjectId
import java.util.concurrent.Executor
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Push notifications (user 2026-10-05): sent always, socket or not, with German text from the server. */
class NotificationServiceTest {

    private val clock = MutableClock(millis("2026-10-05T08:00:00Z"))
    private val userRepository = FakeUserRepository()
    private val settingsRepository = FakeUserSettingsRepository()
    private val sessions = FakeRefreshTokenRepository()
    private val noteRepository = FakeNoteRepository()
    private val eventRepository = FakeEventRepository()
    private val taskRepository = FakeTaskRepository()
    private val digestRepository = FakeDigestItemRepository()
    private val sentReminders = com.lerchenflo.hufly.server.repository.FakeSentReminderRepository()
    private val stableRepository = com.lerchenflo.hufly.server.repository.FakeStableRepository()
    private val android = FakePushSender(PushPlatform.ANDROID)
    private val pushService = PushService(sessions, listOf(android), Executor { it.run() }, clock)
    private val absenceRepository = FakeAbsenceRepository()
    private val pushTitles = PushTitles(userRepository, stableRepository)
    private val service = NotificationService(
        userRepository, userRepository.accounts, stableRepository, settingsRepository, noteRepository, eventRepository, taskRepository, pushService, digestRepository, sentReminders, pushTitles,
        Reminders(userRepository, settingsRepository, absenceRepository, pushService, pushTitles), clock,
    )

    private val anna = testUser(email = "anna@hufly.test")
    private val ben = testUser(email = "ben@hufly.test")
    private val clara = testUser(email = "clara@hufly.test")
    private val gone = testUser(email = "gone@hufly.test", deleted = true)
    private val foreigner = testUser(email = "foreign@hufly.test", stableId = OTHER_STABLE_ID)

    // Friday 9 October 2026, 17:00 in Vienna (CEST).
    private val lesson = millis("2026-10-09T15:00:00Z")

    @BeforeTest
    fun setUp() {
        listOf(anna, ben, clara, gone, foreigner).forEach {
            userRepository.save(it)
            val session = sessions.save(
                RefreshToken(userId = it.id, hashedToken = ObjectId.get().toHexString(), expiresAt = clock.millis() + days(30), createdAt = clock.millis())
            )
            pushService.register(it.id, session.id, PushPlatform.ANDROID, "token-${it.displayName}")
        }
    }

    private fun sentTo(user: User): List<PushMessage> = android.sent.filter { it.first == "token-${user.displayName}" }.map { it.second }

    private fun note() = noteRepository.save(
        StableNote(stableId = STABLE_ID, title = "Hufschmied kommt", body = "", pinned = false, visibleUntil = null,
            createdByUserId = anna.id, createdAt = clock.millis(), updatedAt = clock.millis(), updatedBy = anna.id)
    )

    private fun event(recurrence: Recurrence? = null) = eventRepository.save(
        Event(stableId = STABLE_ID, creatorUserId = anna.id, title = "Springstunde", description = "", startAt = lesson,
            endAt = lesson + hours(1), horseIds = emptyList(), recurrence = recurrence, createdAt = clock.millis(),
            updatedAt = clock.millis(), updatedBy = anna.id)
    )

    private fun task(dueAt: Long? = lesson) = taskRepository.save(
        StableTask(stableId = STABLE_ID, title = "Misten", comment = "", dueAt = dueAt, assigneeUserIds = listOf(ben.id),
            horseIds = emptyList(), createdByUserId = anna.id, doneByUserId = null, doneAt = null, updatedAt = clock.millis(), updatedBy = anna.id)
    )

    @Test
    fun `a join request tells the stable admin who asks`() {
        stableRepository.save(com.lerchenflo.hufly.server.testdata.testStable(adminUserId = anna.id))
        val login = userRepository.accounts.save(com.lerchenflo.hufly.server.testdata.testAccount(email = "neu@hufly.test"))
        val requestId = ObjectId.get()

        service.on(com.lerchenflo.hufly.server.core.notification.JoinRequested(STABLE_ID, login.id, requestId))

        val expected = PushMessage(
            "Beitrittsanfrage", "neu möchte Hof Lerchenfeld beitreten",
            mapOf("type" to "join_request", "joinRequestId" to requestId.toHexString(), "stableId" to STABLE_ID.toHexString()),
        )
        assertEquals(listOf(expected), sentTo(anna))
        assertTrue(sentTo(ben).isEmpty() && sentTo(clara).isEmpty())
    }

    @Test
    fun `an accepted request welcomes the new member on the devices of their login`() {
        stableRepository.save(com.lerchenflo.hufly.server.testdata.testStable(adminUserId = anna.id))
        val login = ObjectId.get()
        val session = sessions.save(
            RefreshToken(userId = login, hashedToken = ObjectId.get().toHexString(), expiresAt = clock.millis() + days(30), createdAt = clock.millis())
        )
        pushService.register(login, session.id, PushPlatform.ANDROID, "token-neu")
        val member = userRepository.save(testUser(email = "neu@hufly.test").copy(accountId = login))

        service.on(com.lerchenflo.hufly.server.core.notification.JoinAccepted(STABLE_ID, anna.id, member.id))

        val expected = PushMessage(
            "Willkommen im Stall", "Deine Anfrage für Hof Lerchenfeld wurde angenommen",
            mapOf("type" to "join_accepted", "stableId" to STABLE_ID.toHexString()),
        )
        assertEquals(listOf(expected), android.sent.filter { it.first == "token-neu" }.map { it.second })
    }

    @Test
    fun `a new note goes to every live member of the stable but its author`() {
        val note = note()

        service.on(NotePosted(STABLE_ID, anna.id, note.id))

        val expected = PushMessage("Neuer Aushang", "Hufschmied kommt", mapOf("type" to "note", "noteId" to note.id.toHexString(), "stableId" to STABLE_ID.toHexString()))
        assertEquals(listOf(expected), sentTo(ben))
        assertEquals(listOf(expected), sentTo(clara))
        assertTrue(sentTo(anna).isEmpty() && sentTo(gone).isEmpty() && sentTo(foreigner).isEmpty())
    }

    @Test
    fun `an invitation tells the invitees when and from whom`() {
        val event = event()

        service.on(EventInvited(STABLE_ID, anna.id, event.id, listOf(ben.id, anna.id, foreigner.id), occurrenceStartAt = null))

        assertEquals(
            listOf(PushMessage("Einladung: Springstunde", "Fr. 09.10. 17:00 · von anna", mapOf("type" to "event_invitation", "eventId" to event.id.toHexString(), "stableId" to STABLE_ID.toHexString()))),
            sentTo(ben),
        )
        assertTrue(sentTo(anna).isEmpty() && sentTo(foreigner).isEmpty() && sentTo(clara).isEmpty())
    }

    @Test
    fun `an invitation to one date of a series names that date`() {
        val event = event(Recurrence(RecurrenceFrequency.WEEKLY, 1, emptyList(), null, null, "Europe/Vienna"))
        val nextWeek = lesson + days(7)

        service.on(EventInvited(STABLE_ID, anna.id, event.id, listOf(ben.id), occurrenceStartAt = nextWeek))

        assertEquals(
            PushMessage("Einladung: Springstunde", "Fr. 16.10. 17:00 · von anna",
                mapOf("type" to "event_invitation", "eventId" to event.id.toHexString(), "occurrenceAt" to nextWeek.toString(), "stableId" to STABLE_ID.toHexString())),
            sentTo(ben).single(),
        )
    }

    // Lessons (client schema 37)

    private fun offerData(event: Event, occurrenceAt: Long? = null) = buildMap {
        put("type", "event_invitation")
        put("eventId", event.id.toHexString())
        if (occurrenceAt != null) put("occurrenceAt", occurrenceAt.toString())
        put("stableId", STABLE_ID.toHexString())
    }

    private fun lessonEvent(recurrence: Recurrence? = null) = eventRepository.save(event(recurrence).copy(maxParticipants = 4))

    private val weekly = Recurrence(RecurrenceFrequency.WEEKLY, 1, emptyList(), null, null, "Europe/Vienna")

    private fun absent(user: User, day: String) = absenceRepository.save(
        Absence(stableId = STABLE_ID, userId = user.id, from = epochDay(day), until = epochDay(day), note = "",
            createdByUserId = user.id, updatedAt = clock.millis(), updatedBy = user.id)
    )

    @Test
    fun `an invitation to a lesson names its answer deadline, unless that is over`() {
        val event = lessonEvent()
        val earlyLock = eventRepository.save(event().copy(maxParticipants = 4, leaveLockHours = 336))

        listOf(event, earlyLock).forEach { service.on(EventInvited(STABLE_ID, anna.id, it.id, listOf(ben.id), occurrenceStartAt = null)) }

        assertEquals(listOf("Fr. 09.10. 17:00 · von anna · zusagen bis Do. 08.10. 17:00", "Fr. 09.10. 17:00 · von anna"), sentTo(ben).map { it.body })
    }

    @Test
    fun `moving up before the deadline reads like the organiser's invitation, at the date's own start`() {
        val event = lessonEvent(weekly)
        val key = lesson + days(7)

        service.on(LessonPlaceOffered(STABLE_ID, clara.id, event.id, listOf(ben.id), key, startAt = key + hours(1)))

        assertEquals(
            listOf(PushMessage("Einladung: Springstunde", "Fr. 16.10. 18:00 · von anna · zusagen bis Do. 15.10. 18:00", offerData(event, key))),
            sentTo(ben),
        )
    }

    @Test
    fun `a place opened after the deadline goes to the fastest`() {
        val event = lessonEvent()

        service.on(LessonPlaceOffered(STABLE_ID, null, event.id, listOf(ben.id), null, startAt = lesson, opened = true))

        assertEquals(listOf(PushMessage("Platz frei: Springstunde", "Fr. 09.10. 17:00 · wer zuerst zusagt, bekommt den Platz", offerData(event))), sentTo(ben))
    }

    @Test
    fun `a warning tells how long answers are open`() {
        val event = lessonEvent()

        service.on(LessonAnswersEnding(STABLE_ID, event.id, listOf(ben.id), null, startAt = lesson))

        assertEquals(listOf(PushMessage("Springstunde: noch 24 Stunden zum Zusagen", "Fr. 09.10. 17:00 · zusagen bis Do. 08.10. 17:00", offerData(event))), sentTo(ben))
    }

    @Test
    fun `lesson pushes reach digest users at once, muted invitations mute them`() {
        settingsRepository.save(UserSettings(ben.id, mapOf("notificationDigest" to "true"), clock.millis()))
        settingsRepository.save(UserSettings(clara.id, mapOf("notificationMutedTypes" to "event_invitation"), clock.millis()))
        val event = lessonEvent()
        val users = listOf(ben.id, clara.id)

        service.on(LessonPlaceOffered(STABLE_ID, anna.id, event.id, users, null, startAt = lesson))
        service.on(LessonPlaceOffered(STABLE_ID, null, event.id, users, null, startAt = lesson, opened = true))
        service.on(LessonAnswersEnding(STABLE_ID, event.id, users, null, startAt = lesson))

        assertEquals(3, sentTo(ben).size)
        assertTrue(sentTo(clara).isEmpty() && digestRepository.items.isEmpty())
    }

    @Test
    fun `someone absent on the day gets neither the warning nor an opened place, moving up still reaches them`() {
        absent(ben, "2026-10-09")
        absent(clara, "2026-10-08")
        val event = lessonEvent()
        val users = listOf(ben.id, clara.id)

        service.on(LessonPlaceOffered(STABLE_ID, null, event.id, users, null, startAt = lesson, opened = true))
        service.on(LessonAnswersEnding(STABLE_ID, event.id, users, null, startAt = lesson))
        assertEquals(listOf(0, 2), listOf(ben, clara).map { sentTo(it).size })

        service.on(LessonPlaceOffered(STABLE_ID, anna.id, event.id, listOf(ben.id), null, startAt = lesson))
        assertEquals(1, sentTo(ben).size)
    }

    @Test
    fun `the organiser hears how many places of a lesson are taken`() {
        val event = lessonEvent(weekly)
        val key = lesson + days(7)

        service.on(LessonCounted(STABLE_ID, ben.id, event.id, key, startAt = key, accepted = 3, places = 4))
        service.on(LessonCounted(STABLE_ID, null, event.id, key, startAt = key, accepted = 4, places = 4))

        val data = offerData(event, key) + ("type" to "invitation_answer")
        assertEquals(
            listOf(
                PushMessage("Springstunde: 3 von 4 Plätzen besetzt", "Fr. 16.10. 17:00", data),
                PushMessage("Springstunde ist voll: 4 von 4", "Fr. 16.10. 17:00", data),
            ),
            sentTo(anna),
        )
    }

    private fun eventUpdate(event: Event, change: String, occurrenceAt: Long? = null) = buildMap {
        put("type", "event_update")
        put("eventId", event.id.toHexString())
        if (occurrenceAt != null) put("occurrenceAt", occurrenceAt.toString())
        put("change", change)
        put("stableId", STABLE_ID.toHexString())
    }

    @Test
    fun `a moved event tells the given users its new time and who moved it`() {
        val event = event()

        service.on(EventChanged(STABLE_ID, anna.id, event.id, listOf(ben.id, anna.id, foreigner.id), EventChange.MOVED))

        assertEquals(listOf(PushMessage("Verschoben: Springstunde", "Neu: Fr. 09.10. 17:00 · von anna", eventUpdate(event, "moved"))), sentTo(ben))
        assertTrue(sentTo(anna).isEmpty() && sentTo(foreigner).isEmpty() && sentTo(clara).isEmpty())
    }

    @Test
    fun `a moved series names its new first date`() {
        val event = event(Recurrence(RecurrenceFrequency.WEEKLY, 1, emptyList(), null, null, "Europe/Vienna"))

        service.on(EventChanged(STABLE_ID, anna.id, event.id, listOf(ben.id), EventChange.MOVED))

        assertEquals("Neu: wiederkehrend ab Fr. 09.10. 17:00 · von anna", sentTo(ben).single().body)
    }

    @Test
    fun `a deleted event or series is called off, although the event is gone`() {
        val single = eventRepository.save(event().copy(deleted = true))
        val series = eventRepository.save(event(Recurrence(RecurrenceFrequency.WEEKLY, 1, emptyList(), null, null, "Europe/Vienna")).copy(deleted = true))

        service.on(EventChanged(STABLE_ID, anna.id, single.id, listOf(ben.id), EventChange.DELETED))
        service.on(EventChanged(STABLE_ID, anna.id, series.id, listOf(ben.id), EventChange.DELETED))

        assertEquals(
            listOf(
                PushMessage("Abgesagt: Springstunde", "Fr. 09.10. 17:00 · von anna", eventUpdate(single, "deleted")),
                PushMessage("Abgesagt: Springstunde", "Alle Termine · von anna", eventUpdate(series, "deleted")),
            ),
            sentTo(ben),
        )
    }

    @Test
    fun `a removed invitation tells its user, naming the date of a date invitation`() {
        val event = event(Recurrence(RecurrenceFrequency.WEEKLY, 1, emptyList(), null, null, "Europe/Vienna"))
        val nextWeek = lesson + days(7)

        service.on(EventChanged(STABLE_ID, anna.id, event.id, listOf(ben.id), EventChange.UNINVITED))
        service.on(EventChanged(STABLE_ID, anna.id, event.id, listOf(ben.id), EventChange.UNINVITED, occurrenceStartAt = nextWeek))

        assertEquals(
            listOf(
                PushMessage("Ausgeladen: Springstunde", "Alle Termine · von anna", eventUpdate(event, "uninvited")),
                PushMessage("Ausgeladen: Springstunde", "Fr. 16.10. 17:00 · von anna", eventUpdate(event, "uninvited", nextWeek)),
            ),
            sentTo(ben),
        )
    }

    @Test
    fun `only a deletion speaks about a deleted event`() {
        val event = eventRepository.save(event().copy(deleted = true))

        service.on(EventChanged(STABLE_ID, anna.id, event.id, listOf(ben.id), EventChange.MOVED))
        service.on(EventChanged(STABLE_ID, anna.id, event.id, listOf(ben.id), EventChange.UNINVITED))

        assertTrue(android.sent.isEmpty())
    }

    @Test
    fun `an answer goes to the organiser`() {
        val event = event()

        service.on(InvitationAnswered(STABLE_ID, ben.id, event.id, accepted = true, occurrenceStartAt = null))
        service.on(InvitationAnswered(STABLE_ID, clara.id, event.id, accepted = false, occurrenceStartAt = null))

        assertEquals(listOf("ben hat zugesagt", "clara hat abgesagt"), sentTo(anna).map { it.title })
        assertEquals("Springstunde, Fr. 09.10. 17:00", sentTo(anna).first().body)
    }

    @Test
    fun `a task goes to its new assignees, with its date, none or the series`() {
        val single = task()
        val undated = task(dueAt = null)

        service.on(TaskAssigned(STABLE_ID, anna.id, single.id, listOf(ben.id, anna.id), occurrenceDueAt = null))
        service.on(TaskAssigned(STABLE_ID, anna.id, undated.id, listOf(ben.id), occurrenceDueAt = null))
        service.on(TaskAssigned(STABLE_ID, anna.id, single.id, listOf(clara.id), occurrenceDueAt = lesson))

        assertEquals(listOf("Neue Aufgabe: Misten" to "Fällig Fr. 09.10. 17:00", "Neue Aufgabe: Misten" to "Ohne Termin"), sentTo(ben).map { it.title to it.body })
        assertEquals("Vertretung: Misten" to "Am Fr. 09.10. 17:00", sentTo(clara).single().let { it.title to it.body })
        assertTrue(sentTo(anna).isEmpty())
    }

    @Test
    fun `deleted notes, events and tasks send nothing`() {
        val note = noteRepository.save(note().copy(deleted = true))
        val event = eventRepository.save(event().copy(deleted = true))

        service.on(NotePosted(STABLE_ID, anna.id, note.id))
        service.on(EventInvited(STABLE_ID, anna.id, event.id, listOf(ben.id), null))
        service.on(TaskAssigned(STABLE_ID, anna.id, ObjectId.get(), listOf(ben.id), null))

        assertTrue(android.sent.isEmpty())
    }

    @Test
    fun `muted users get nothing, digest users get it later in their own time zone`() {
        settingsRepository.save(UserSettings(ben.id, mapOf("notificationsEnabled" to "false"), clock.millis()))
        settingsRepository.save(UserSettings(clara.id, mapOf("notificationDigest" to "true", "notificationTimeZone" to "Europe/London"), clock.millis()))
        val event = event()

        service.on(EventInvited(STABLE_ID, anna.id, event.id, listOf(ben.id, clara.id), null))

        assertTrue(sentTo(ben).isEmpty() && sentTo(clara).isEmpty())
        val item = digestRepository.items.single()
        assertEquals(clara.id, item.userId)
        assertEquals(STABLE_ID, item.stableId)
        assertEquals("Einladung: Springstunde" to "Fr. 09.10. 16:00 · von anna", item.title to item.body)
    }

    @Test
    fun `a muted push type is dropped, also for digest users, other types still arrive`() {
        settingsRepository.save(UserSettings(ben.id, mapOf("notificationMutedTypes" to "note, event_invitation"), clock.millis()))
        settingsRepository.save(UserSettings(clara.id, mapOf("notificationMutedTypes" to "event_invitation,unknown", "notificationDigest" to "true"), clock.millis()))

        service.on(EventInvited(STABLE_ID, anna.id, event().id, listOf(ben.id, clara.id), null))
        service.on(TaskAssigned(STABLE_ID, anna.id, task().id, listOf(ben.id), null))

        assertEquals(listOf("task_assigned"), sentTo(ben).map { it.data["type"] })
        assertTrue(digestRepository.items.isEmpty())
    }

    @Test
    fun `an accepted join request arrives even when join_accepted is listed as muted`() {
        stableRepository.save(com.lerchenflo.hufly.server.testdata.testStable(adminUserId = anna.id))
        settingsRepository.save(UserSettings(ben.id, mapOf("notificationMutedTypes" to "join_accepted"), clock.millis()))

        service.on(com.lerchenflo.hufly.server.core.notification.JoinAccepted(STABLE_ID, anna.id, ben.id))

        assertEquals(listOf("join_accepted"), sentTo(ben).map { it.data["type"] })
    }

    @Test
    fun `an assignment push naming a time inside the reminder window counts as the reminder`() {
        settingsRepository.save(UserSettings(clara.id, mapOf("notificationDigest" to "true"), clock.millis()))
        val dueAt = clock.millis() + minutes(30)
        val task = taskRepository.save(task(dueAt).copy(assigneeUserIds = listOf(ben.id, clara.id)))

        service.on(TaskAssigned(STABLE_ID, anna.id, task.id, listOf(ben.id, clara.id), null))

        assertEquals(listOf(ben.id to dueAt), sentReminders.reminders.map { it.userId to it.dueAt })
    }

    @Test
    fun `a stand-in push inside the window counts for that date`() {
        val task = task(clock.millis() - days(1))
        val date = clock.millis() + minutes(30)

        service.on(TaskAssigned(STABLE_ID, anna.id, task.id, listOf(clara.id), date))

        assertEquals(listOf(clara.id to date), sentReminders.reminders.map { it.userId to it.dueAt })
    }

    @Test
    fun `an assignment push for a later time leaves the reminder to come`() {
        service.on(TaskAssigned(STABLE_ID, anna.id, task().id, listOf(ben.id), null))

        assertEquals(1, sentTo(ben).size)
        assertTrue(sentReminders.reminders.isEmpty())
    }

    // Accounts with several stables

    private fun alsoInAnotherStable(user: User) =
        userRepository.save(testUser(email = user.email, stableId = OTHER_STABLE_ID).copy(accountId = user.accountId))

    @Test
    fun `titles name the stable for accounts with several stables, others stay unchanged`() {
        stableRepository.save(com.lerchenflo.hufly.server.testdata.testStable(adminUserId = anna.id))
        alsoInAnotherStable(ben)

        service.on(NotePosted(STABLE_ID, anna.id, note().id))

        assertEquals(listOf("Hof Lerchenfeld: Neuer Aushang"), sentTo(ben).map { it.title })
        assertEquals(listOf("Neuer Aushang"), sentTo(clara).map { it.title })
    }

    @Test
    fun `digest lines carry the stable prefix under the same rule`() {
        stableRepository.save(com.lerchenflo.hufly.server.testdata.testStable(adminUserId = anna.id))
        alsoInAnotherStable(ben)
        settingsRepository.save(UserSettings(ben.id, mapOf("notificationDigest" to "true"), clock.millis()))

        service.on(NotePosted(STABLE_ID, anna.id, note().id))

        assertEquals(listOf("Hof Lerchenfeld: Neuer Aushang"), digestRepository.items.map { it.title })
    }

    @Test
    fun `the welcome push keeps its title, it names the stable already`() {
        stableRepository.save(com.lerchenflo.hufly.server.testdata.testStable(adminUserId = anna.id))
        alsoInAnotherStable(ben)

        service.on(com.lerchenflo.hufly.server.core.notification.JoinAccepted(STABLE_ID, anna.id, ben.id))

        assertEquals(listOf("Willkommen im Stall"), sentTo(ben).map { it.title })
    }

    @Test
    fun `muted and digest recipients are logged`() {
        val logs = com.lerchenflo.hufly.server.testdata.LogCapture(NotificationService::class.java)
        settingsRepository.save(UserSettings(ben.id, mapOf("notificationsEnabled" to "false"), clock.millis()))
        settingsRepository.save(UserSettings(clara.id, mapOf("notificationDigest" to "true"), clock.millis()))

        service.on(EventInvited(STABLE_ID, anna.id, event().id, listOf(ben.id, clara.id), null))
        logs.close()

        assertEquals(
            listOf(
                "INFO Notification event_invitation for ${LogUser(ben.id)}: muted",
                "INFO Notification event_invitation for ${LogUser(clara.id)}: held for the digest",
            ),
            logs.lines,
        )
    }
}
