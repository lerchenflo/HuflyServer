package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.access.AccessService
import com.lerchenflo.hufly.server.core.notification.EventInvited
import com.lerchenflo.hufly.server.core.notification.InvitationAnswered
import com.lerchenflo.hufly.server.core.notification.LessonAnswersEnding
import com.lerchenflo.hufly.server.core.notification.LessonCounted
import com.lerchenflo.hufly.server.core.notification.LessonPlaceOffered
import com.lerchenflo.hufly.server.core.recurrence.Recurrence
import com.lerchenflo.hufly.server.core.recurrence.RecurrenceFrequency
import com.lerchenflo.hufly.server.core.security.MutableClock
import com.lerchenflo.hufly.server.core.sync.FakeVersionCounterStore
import com.lerchenflo.hufly.server.core.sync.VersionCounterService
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.event.model.EventInvitation
import com.lerchenflo.hufly.server.event.model.EventOccurrenceAnswer
import com.lerchenflo.hufly.server.event.model.InvitationStatus
import com.lerchenflo.hufly.server.event.model.LessonFields
import com.lerchenflo.hufly.server.repository.FakeEventInvitationRepository
import com.lerchenflo.hufly.server.repository.FakeEventOccurrenceAnswerRepository
import com.lerchenflo.hufly.server.repository.FakeEventOccurrenceRepository
import com.lerchenflo.hufly.server.repository.FakeEventRepository
import com.lerchenflo.hufly.server.repository.FakeHorseRepository
import com.lerchenflo.hufly.server.repository.FakeLessonDateRepository
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.repository.FakeTagRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.tag.model.Permission
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import com.lerchenflo.hufly.server.testdata.days
import com.lerchenflo.hufly.server.testdata.hours
import com.lerchenflo.hufly.server.testdata.millis
import com.lerchenflo.hufly.server.testdata.minutes
import com.lerchenflo.hufly.server.testdata.testHorse
import com.lerchenflo.hufly.server.testdata.testLessonService
import com.lerchenflo.hufly.server.testdata.testStable
import com.lerchenflo.hufly.server.testdata.testTag
import com.lerchenflo.hufly.server.testdata.testUser
import com.lerchenflo.hufly.server.user.model.User
import org.bson.types.ObjectId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Lessons with places and a waiting list (client schema 37; supersede EVT-7). */
class EventLessonTest {

    private val published = mutableListOf<Any>()

    private val clock = MutableClock()
    private val userRepository = FakeUserRepository()
    private val stableRepository = FakeStableRepository()
    private val tagRepository = FakeTagRepository()
    private val horseRepository = FakeHorseRepository()
    private val eventRepository = FakeEventRepository()
    private val invitationRepository = FakeEventInvitationRepository()
    private val occurrenceRepository = FakeEventOccurrenceRepository()
    private val answerRepository = FakeEventOccurrenceAnswerRepository()
    private val accessService = AccessService(userRepository, userRepository.accounts, stableRepository, tagRepository)
    private val versionCounterService = VersionCounterService(FakeVersionCounterStore())
    private val dateRepository = FakeLessonDateRepository()
    private val publisher = ApplicationEventPublisher { published += it }
    private val lessons = testLessonService(eventRepository, invitationRepository, occurrenceRepository, answerRepository, clock, publisher, dateRepository)
    private val upcoming = UpcomingEvents(eventRepository, invitationRepository, occurrenceRepository, answerRepository)
    private val deadlines = LessonDeadlines(upcoming, lessons, dateRepository, clock)
    private val eventService = EventService(
        eventRepository, invitationRepository, occurrenceRepository, answerRepository, userRepository, horseRepository, tagRepository,
        accessService, versionCounterService, clock, publisher, lessons,
    )
    private val occurrenceService = EventOccurrenceService(
        eventService, eventRepository, invitationRepository, occurrenceRepository, answerRepository, horseRepository,
        accessService, versionCounterService, clock, lessons,
    )

    private val admin = testUser()
    private val teacherTag = testTag(permissions = setOf(Permission.EVENT_EDIT))
    private val teacher = testUser(roleTagIds = listOf(teacherTag.id))
    private val anna = testUser()
    private val ben = testUser()
    private val clara = testUser()
    private val dora = testUser()
    private val blitz = testHorse()

    // Clock: 2026-10-03T10:00Z. Single lessons and the first date of a series start on 2026-10-13 16:00Z.
    private val start = millis("2026-10-13T16:00:00Z")
    private val second = start + days(7)
    private val third = second + days(7)
    private val fourth = third + days(7)
    private val weekly = Recurrence(RecurrenceFrequency.WEEKLY, 1, emptyList(), null, 4, "UTC")

    @BeforeTest
    fun setUp() {
        listOf(admin, teacher, anna, ben, clara, dora).forEach { userRepository.save(it) }
        tagRepository.save(teacherTag)
        horseRepository.save(blitz)
        stableRepository.save(testStable(adminUserId = admin.id))
        clock.advance(days(1))
    }

    private fun lesson(
        maxParticipants: Int = 2,
        leaveLockHours: Int? = null,
        recurrence: Recurrence? = null,
        invitees: List<User> = listOf(anna, ben, clara),
        answerHours: Int? = null,
    ) = eventService.createEvent(
        teacher, "Springstunde", "", start, start + hours(1), listOf(blitz.id), invitees.map { it.id }, recurrence = recurrence,
        lesson = fields(maxParticipants, leaveLockHours, answerHours, invitees),
    )

    private fun fields(maxParticipants: Int, leaveLockHours: Int? = null, answerHours: Int? = null, order: List<User> = listOf(anna, ben, clara, dora)) =
        LessonFields(maxParticipants = maxParticipants, leaveLockHours = leaveLockHours, answerHours = answerHours, participantOrder = order.map { it.id })

    private fun update(event: Event, lesson: LessonFields) =
        eventService.updateEvent(teacher, event.id, event.title, event.description, event.startAt, event.endAt, event.horseIds, event.recurrence, lesson)

    private fun offered() = published.filterIsInstance<LessonPlaceOffered>()

    private fun offer(event: Event, by: User, user: User, key: Long? = null) = LessonPlaceOffered(STABLE_ID, by.id, event.id, listOf(user.id), key, startAt = key ?: start)

    /** Who was noted to move up on which date. */
    private fun offers() = dateRepository.dates.flatMap { date ->
        date.movedUpAt.keys.map { id -> invitationRepository.findById(ObjectId(id))!!.userId to date.occurrenceStartAt }
    }

    private fun invitationOf(event: Event, user: User): EventInvitation =
        invitationRepository.findByEventIdAndDeletedFalse(event.id).single { it.userId == user.id }

    private fun respond(event: Event, user: User, accepted: Boolean) = eventService.respond(user, invitationOf(event, user).id, accepted)

    private fun answerDate(event: Event, user: User, key: Long, accepted: Boolean) =
        occurrenceService.answer(user, invitationOf(event, user).id, key, accepted)

    private fun assertRefused(reason: String, block: () -> Any?) {
        val e = assertFailsWith<ResponseStatusException> { block() }
        assertEquals(HttpStatus.CONFLICT to reason, e.statusCode to e.reason)
    }

    // Answers

    @Test
    fun `someone on the waiting list cannot accept, someone with a place can`() {
        val event = lesson()

        assertRefused("Lesson: no free place") { respond(event, clara, accepted = true) }
        assertEquals(InvitationStatus.ACCEPTED, respond(event, ben, accepted = true).status)
    }

    @Test
    fun `a decliner comes back only into a free place`() {
        val event = lesson()
        respond(event, anna, accepted = false)

        assertRefused("Lesson: no free place") { respond(event, anna, accepted = true) }

        respond(event, clara, accepted = false)
        assertEquals(InvitationStatus.ACCEPTED, respond(event, anna, accepted = true).status)
    }

    @Test
    fun `accepted participants cannot leave from leaveLockHours before the start, open ones always can`() {
        val event = lesson(maxParticipants = 3, leaveLockHours = 24)
        respond(event, anna, accepted = true)
        respond(event, ben, accepted = true)

        clock.advance(start - hours(24) - 1 - clock.millis())
        respond(event, anna, accepted = false)

        clock.advance(1)
        assertRefused("Lesson: leaving is locked") { respond(event, ben, accepted = false) }
        assertEquals(InvitationStatus.DECLINED, respond(event, clara, accepted = false).status)
    }

    @Test
    fun `without hours or with 0 the answers are fixed 24 hours before the start`() {
        listOf(null, 0).forEach { hours ->
            val event = lesson(maxParticipants = 3, leaveLockHours = hours)
            respond(event, anna, accepted = true)
            clock.advance(start - hours(24) - 1 - clock.millis())
            respond(event, anna, accepted = false)
            respond(event, anna, accepted = true)

            clock.advance(1)
            assertRefused("Lesson: leaving is locked") { respond(event, anna, accepted = false) }
            clock.advance(-days(2))
        }
    }

    @Test
    fun `a decliner cannot come back from the deadline on, not even into a free place`() {
        val event = lesson(maxParticipants = 3)
        respond(event, anna, accepted = false)
        clock.advance(start - hours(24) - 1 - clock.millis())
        respond(event, anna, accepted = true)
        respond(event, anna, accepted = false)

        clock.advance(1)
        assertRefused("Lesson: answers are fixed") { respond(event, anna, accepted = true) }
    }

    @Test
    fun `after the deadline the next ones waiting may take a free place until the lesson is full`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben, clara, dora))
        clock.advance(start - hours(24) - clock.millis())

        assertRefused("Lesson: no free place") { respond(event, clara, accepted = true) }
        clock.advance(hours(3))
        assertEquals(InvitationStatus.ACCEPTED, respond(event, clara, accepted = true).status)
        assertRefused("Lesson: no free place") { respond(event, anna, accepted = true) }
        assertEquals(InvitationStatus.DECLINED, respond(event, anna, accepted = false).status)
    }

    @Test
    fun `without places answers can always change`() {
        val event = eventService.createEvent(teacher, "Ausritt", "", start, start + hours(1), listOf(blitz.id), listOf(anna.id), lesson = LessonFields(leaveLockHours = 24))
        clock.advance(start - clock.millis())

        listOf(true, false, true).forEach { respond(event, anna, accepted = it) }

        assertEquals(InvitationStatus.ACCEPTED, invitationOf(event, anna).status)
    }

    @Test
    fun `the organiser removes an accepted participant inside the leave lock`() {
        val event = lesson(leaveLockHours = 24)
        respond(event, anna, accepted = true)
        clock.advance(start - clock.millis())

        eventService.removeInvitation(teacher, invitationOf(event, anna).id)

        assertEquals(listOf(ben.id, clara.id), invitationRepository.findByEventIdAndDeletedFalse(event.id).map { it.userId })
    }

    @Test
    fun `each date of a series has its own places and waiting list`() {
        val event = lesson(recurrence = weekly)
        answerDate(event, anna, start, accepted = false)

        assertEquals(InvitationStatus.ACCEPTED, answerDate(event, clara, start, accepted = true).status)
        assertRefused("Lesson: no free place") { answerDate(event, clara, second, accepted = true) }
    }

    @Test
    fun `the leave lock of a moved date counts from its own start`() {
        val event = lesson(leaveLockHours = 24, recurrence = weekly)
        answerDate(event, anna, second, accepted = true)
        occurrenceService.putOccurrence(teacher, event.id, second, EventOccurrenceChange(false, null, null, start + days(2), start + days(2) + hours(1), null))

        clock.advance(start + days(1) - clock.millis())
        assertRefused("Lesson: leaving is locked") { answerDate(event, anna, second, accepted = false) }
    }

    @Test
    fun `a date invitation of a lesson series follows the date's places`() {
        val event = lesson(maxParticipants = 1, recurrence = weekly, invitees = listOf(anna))
        eventService.invite(teacher, event.id, listOf(ben.id), occurrenceStartAt = second)
        val benOnSecond = invitationRepository.findByEventIdAndDeletedFalse(event.id).single { it.userId == ben.id }

        assertRefused("Lesson: no free place") { eventService.respond(ben, benOnSecond.id, accepted = true) }
        answerDate(event, anna, second, accepted = false)
        assertEquals(InvitationStatus.ACCEPTED, eventService.respond(ben, benOnSecond.id, accepted = true).status)
    }

    // Moving up

    @Test
    fun `a decline offers the place to the first one waiting`() {
        val event = lesson(invitees = listOf(anna, ben, clara, dora))
        published.clear()

        respond(event, anna, accepted = false)

        assertEquals(listOf(offer(event, anna, clara)), offered())
        assertEquals(mapOf(invitationOf(event, clara).id.toHexString() to clock.millis()), dateRepository.dates.single().movedUpAt)
        assertEquals(InvitationStatus.ACCEPTED, respond(event, clara, accepted = true).status)
    }

    @Test
    fun `inviting pushes only invitees with a place and offers nothing`() {
        val event = lesson()
        eventService.invite(teacher, event.id, listOf(dora.id))

        assertEquals(listOf(listOf(anna.id, ben.id)), published.filterIsInstance<EventInvited>().map { it.userIds })
        assertEquals(emptyList(), offers())
    }

    @Test
    fun `moving or deleting a lesson tells only who accepted, never who waits`() {
        val event = lesson()
        respond(event, anna, accepted = true)
        published.clear()

        update(event.copy(startAt = start + hours(1), endAt = start + hours(2)), fields(maxParticipants = 2, order = listOf(anna, ben, clara)))
        eventService.deleteEvent(teacher, event.id)

        assertEquals(listOf(listOf(anna.id), listOf(anna.id)), published.filterIsInstance<com.lerchenflo.hufly.server.core.notification.EventChanged>().map { it.userIds })
    }

    @Test
    fun `removing an invitation offers its place`() {
        val event = lesson()
        published.clear()

        eventService.removeInvitation(teacher, invitationOf(event, anna).id)

        assertEquals(listOf(offer(event, teacher, clara)), offered())
    }

    @Test
    fun `more places offer them to the ones waiting, in order`() {
        val event = lesson(invitees = listOf(anna, ben, clara, dora))
        published.clear()

        update(event, fields(maxParticipants = 3))

        assertEquals(listOf(offer(event, teacher, clara)), offered())
    }

    @Test
    fun `a new order offers places to who moves ahead, who falls back just waits`() {
        val event = lesson()
        published.clear()

        update(event, fields(maxParticipants = 2, order = listOf(clara, anna, ben)))

        assertEquals(listOf(offer(event, teacher, clara)), offered())
        assertRefused("Lesson: no free place") { respond(event, ben, accepted = true) }
    }

    @Test
    fun `a decline on one date of a series offers the place on that date only`() {
        val event = lesson(recurrence = weekly)
        published.clear()

        answerDate(event, anna, second, accepted = false)

        assertEquals(listOf(offer(event, anna, clara, second)), offered())
        assertEquals(listOf(clara.id to second), offers())
    }

    @Test
    fun `taking someone off a date offers their place on that date`() {
        val event = lesson(recurrence = weekly)
        published.clear()

        occurrenceService.putOccurrence(teacher, event.id, third, EventOccurrenceChange(false, null, null, null, null, null, removedUserIds = listOf(anna.id)))

        assertEquals(listOf(offer(event, teacher, clara, third)), offered())
    }

    @Test
    fun `more places on a series offer every upcoming date but push once, for the earliest`() {
        val event = lesson(recurrence = weekly)
        clock.advance(start - clock.millis())
        published.clear()

        update(event, fields(maxParticipants = 3))

        assertEquals(listOf(offer(event, teacher, clara, second)), offered())
        assertEquals(listOf(clara.id to second, clara.id to third, clara.id to fourth), offers())
    }

    @Test
    fun `a date that started is left alone`() {
        val event = lesson()
        clock.advance(start - clock.millis())
        published.clear()

        respond(event, anna, accepted = false)

        assertEquals(emptyList(), offered())
        assertEquals(emptyList(), offers())
    }

    // The answer deadline passes (24 hours before the start)

    private val deadline = start - hours(24)
    private val warnAt = deadline - hours(24)

    private fun goTo(time: Long) = clock.advance(time - clock.millis())

    /** What the minute job pushes at [time]. */
    private fun pushedAt(time: Long, job: LessonDeadlines = deadlines): List<Any> {
        goTo(time)
        published.clear()
        job.pushDue()
        return published.toList()
    }

    private fun opened(event: Event, vararg users: User, key: Long? = null, startAt: Long = key ?: start, by: User? = null) =
        LessonPlaceOffered(STABLE_ID, by?.id, event.id, users.map { it.id }, key, startAt, opened = true)

    private fun counted(event: Event, accepted: Int, by: User? = null, key: Long? = null, startAt: Long = key ?: start) =
        LessonCounted(STABLE_ID, by?.id, event.id, key, startAt, accepted, eventRepository.findById(event.id)!!.maxParticipants!!)

    private fun counts() = published.filterIsInstance<LessonCounted>()

    @Test
    fun `a day before the deadline whoever has a place but did not answer is warned, once`() {
        val event = lesson()
        respond(event, anna, accepted = true)

        assertEquals(emptyList(), pushedAt(warnAt - 1))
        assertEquals(listOf<Any>(LessonAnswersEnding(STABLE_ID, event.id, listOf(ben.id), null, start)), pushedAt(warnAt))
        assertEquals(emptyList(), pushedAt(warnAt + minutes(1)))
    }

    @Test
    fun `no warning for someone invited or moved up less than a day before it`() {
        val event = lesson(maxParticipants = 2, invitees = listOf(anna, ben))
        goTo(warnAt - hours(24))
        update(event, fields(maxParticipants = 4))
        eventService.invite(teacher, event.id, listOf(clara.id))
        clock.advance(1)
        eventService.invite(teacher, event.id, listOf(dora.id))
        val other = lesson(maxParticipants = 1, invitees = listOf(anna, ben))
        respond(other, anna, accepted = false)

        assertEquals(listOf<Any>(LessonAnswersEnding(STABLE_ID, event.id, listOf(anna.id, ben.id, clara.id), null, start)), pushedAt(warnAt))
    }

    @Test
    fun `a warning more than an hour late is skipped`() {
        val event = lesson()
        assertEquals(1, pushedAt(warnAt + hours(1)).size)

        eventRepository.save(event.copy(startAt = start + days(7), endAt = start + days(7) + hours(1)))
        assertEquals(emptyList(), pushedAt(warnAt + days(7) + hours(1) + 1))
    }

    @Test
    fun `at the deadline and every 3 hours the next one waiting hears of the free place, the organiser gets the count`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben, clara, dora))

        assertEquals(listOf(opened(event, ben), counted(event, 0)), pushedAt(deadline))
        assertEquals(emptyList(), pushedAt(deadline + hours(3) - 1))
        assertEquals(listOf<Any>(opened(event, clara)), pushedAt(deadline + hours(3)))
        assertEquals(emptyList(), pushedAt(deadline + hours(3) + minutes(1)))
        assertEquals(InvitationStatus.PENDING, invitationOf(event, anna).status)
    }

    @Test
    fun `after a downtime everyone asked by now hears of it, from the start on nobody`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben, clara, dora))
        assertEquals(opened(event, ben, clara), pushedAt(deadline + hours(5)).first())

        val missed = lesson(maxParticipants = 1, invitees = listOf(anna, ben))
        assertEquals(emptyList(), pushedAt(start))
        assertEquals(InvitationStatus.PENDING, invitationOf(missed, ben).status)
    }

    @Test
    fun `a full lesson opens nothing and needs no count at the deadline`() {
        val event = lesson(maxParticipants = 1)
        respond(event, anna, accepted = true)

        assertEquals(emptyList(), pushedAt(deadline))
        assertEquals(emptyList(), pushedAt(deadline + hours(3)))
    }

    @Test
    fun `each date of a series passes its own deadline, a moved one at its new time`() {
        val event = lesson(maxParticipants = 1, recurrence = weekly, invitees = listOf(anna, ben))
        val movedTo = second + hours(5)
        occurrenceService.putOccurrence(teacher, event.id, second, EventOccurrenceChange(false, null, null, movedTo, movedTo + hours(1), null))

        assertEquals(listOf(opened(event, ben, key = start), counted(event, 0, key = start)), pushedAt(deadline))
        assertEquals(emptyList(), pushedAt(deadline + days(7)).filterIsInstance<LessonPlaceOffered>())
        assertEquals(listOf(opened(event, ben, key = second, startAt = movedTo), counted(event, 0, key = second, startAt = movedTo)), pushedAt(deadline + days(7) + hours(5)))
    }

    @Test
    fun `a lesson moved to a later start opens its places again`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben))
        pushedAt(deadline)
        val later = start + days(7)
        update(event.copy(startAt = later, endAt = later + hours(1)), fields(maxParticipants = 1))

        assertEquals(listOf(opened(event, ben, startAt = later), counted(event, 0, startAt = later)), pushedAt(deadline + days(7)))
    }

    @Test
    fun `deadlines before the server went live with them stay silent, the next round pushes`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben, clara))
        val late = lesson(maxParticipants = 2, invitees = listOf(anna, ben)).let { eventRepository.save(it.copy(startAt = start + days(1), endAt = start + days(1) + hours(1))) }
        val live = testLessonService(
            eventRepository, invitationRepository, occurrenceRepository, answerRepository, clock, publisher, dateRepository, liveSince = deadline + 1,
        )
        val job = LessonDeadlines(upcoming, live, dateRepository, clock)

        assertEquals(emptyList(), pushedAt(deadline + minutes(1), job))
        assertEquals(listOf<Any>(opened(event, clara)), pushedAt(deadline + hours(3), job))
        assertEquals(listOf<Any>(counted(late, 0).copy(startAt = start + days(1))), pushedAt(deadline + days(1), job))
    }

    @Test
    fun `a lesson created after its deadline invites with a push, not with an opened place`() {
        goTo(deadline + hours(1))
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben, clara))

        assertEquals(listOf(listOf(anna.id, ben.id)), published.filterIsInstance<EventInvited>().map { it.userIds })
        assertEquals(emptyList(), pushedAt(deadline + hours(1) + minutes(1)))
        assertEquals(listOf<Any>(opened(event, clara)), pushedAt(deadline + hours(3)))
    }

    @Test
    fun `a decline after the deadline opens the place for the next one at once, also when the job did not run yet`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben, clara, dora))
        goTo(deadline)
        published.clear()

        respond(event, anna, accepted = false)

        assertEquals(listOf(opened(event, ben), counted(event, 0), opened(event, clara, by = anna)), published.toList())
        assertEquals(emptyList(), pushedAt(deadline + minutes(1)))
    }

    @Test
    fun `a full lesson given a place back asks everyone up to the current round again`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben, clara, dora))
        pushedAt(deadline)
        respond(event, ben, accepted = true)
        published.clear()

        eventService.removeInvitation(teacher, invitationOf(event, ben).id)

        assertEquals(listOf<Any>(opened(event, anna, clara, by = teacher)), published.filterIsInstance<LessonPlaceOffered>())
        assertEquals(emptyList(), counts())
    }

    @Test
    fun `nothing is noted longer than a day after the start`() {
        lesson(maxParticipants = 1)
        pushedAt(deadline)
        assertEquals(1, dateRepository.dates.size)

        pushedAt(start + days(1) + 1)
        assertEquals(emptyList(), dateRepository.dates)
    }

    // What the organiser hears (instead of every answer)

    @Test
    fun `the organiser hears each time the last place is taken, not of single answers`() {
        val event = lesson(maxParticipants = 2)
        published.clear()
        respond(event, anna, accepted = true)
        assertEquals(emptyList(), counts())

        respond(event, ben, accepted = true)
        respond(event, ben, accepted = false)
        respond(event, clara, accepted = true)

        assertEquals(listOf(counted(event, 2, by = ben), counted(event, 2, by = clara)), counts())
        assertEquals(emptyList(), published.filterIsInstance<InvitationAnswered>())
    }

    @Test
    fun `the organiser gets the count once nobody is left to ask, and at the deadline only if it changed`() {
        val unchanged = lesson(maxParticipants = 3, invitees = listOf(anna, ben))
        val changed = lesson(maxParticipants = 3, invitees = listOf(anna, ben))
        published.clear()
        listOf(unchanged, changed).forEach { respond(it, anna, accepted = true) }
        listOf(unchanged, changed).forEach { respond(it, ben, accepted = true) }
        assertEquals(listOf(counted(unchanged, 2, by = ben), counted(changed, 2, by = ben)), counts())

        respond(changed, ben, accepted = false)
        assertEquals(2, counts().size)
        assertEquals(listOf<Any>(counted(changed, 1)), pushedAt(deadline))
    }

    @Test
    fun `after the deadline the organiser hears of every place taken or lost, but not by their own hand`() {
        val event = lesson(maxParticipants = 3, invitees = listOf(anna, ben, clara, dora))
        pushedAt(deadline)
        published.clear()

        respond(event, anna, accepted = true)
        respond(event, ben, accepted = true)
        eventService.removeInvitation(admin, invitationOf(event, ben).id)
        eventService.removeInvitation(teacher, invitationOf(event, anna).id)

        assertEquals(listOf(counted(event, 1, by = anna), counted(event, 2, by = ben), counted(event, 1, by = admin)), counts())
    }

    @Test
    fun `a series tells the organiser per date, a plain event every answer`() {
        val series = lesson(maxParticipants = 1, recurrence = weekly)
        val plain = eventService.createEvent(teacher, "Ausritt", "", start, start + hours(1), listOf(blitz.id), listOf(anna.id))
        published.clear()

        answerDate(series, anna, second, accepted = true)
        respond(plain, anna, accepted = true)

        assertEquals(listOf(counted(series, 1, by = anna, key = second), InvitationAnswered(STABLE_ID, anna.id, plain.id, true, null)), published.toList())
    }

    // At the same moment

    /**
     * Runs [first] on its own thread and holds it at its first save, after its checks; runs [second] meanwhile and lets
     * [first] go once [second] is done, or after a moment if [second] waits for [first].
     */
    private fun race(first: () -> Any, second: () -> Any): Pair<Result<Any>, Result<Any>> {
        val firstSaving = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        val hold = {
            if (Thread.currentThread().name == "first" && firstSaving.count > 0) {
                firstSaving.countDown()
                secondDone.await(300, TimeUnit.MILLISECONDS)
            }
        }
        invitationRepository.beforeSave = hold
        answerRepository.beforeSave = hold
        var firstResult: Result<Any>? = null
        val firstThread = thread(name = "first") { firstResult = runCatching(first) }
        assertTrue(firstSaving.await(5, TimeUnit.SECONDS))
        val secondResult = runCatching(second)
        secondDone.countDown()
        firstThread.join()
        return firstResult!! to secondResult
    }

    @Test
    fun `two taking the last free place at the same moment, one gets it and the other is told no`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben))
        respond(event, anna, accepted = false)
        respond(event, ben, accepted = false)

        val (won, lost) = race({ respond(event, anna, accepted = true) }, { respond(event, ben, accepted = true) })

        assertEquals(InvitationStatus.ACCEPTED, (won.getOrThrow() as EventInvitation).status)
        assertRefused("Lesson: no free place") { lost.getOrThrow() }
        assertEquals(InvitationStatus.DECLINED, invitationOf(event, ben).status)
    }

    @Test
    fun `two taking the last free place on a series date at the same moment, one gets it and the other is told no`() {
        val event = lesson(maxParticipants = 1, recurrence = weekly, invitees = listOf(anna, ben))
        answerDate(event, anna, second, accepted = false)
        answerDate(event, ben, second, accepted = false)

        val (won, lost) = race({ answerDate(event, anna, second, accepted = true) }, { answerDate(event, ben, second, accepted = true) })

        assertEquals(InvitationStatus.ACCEPTED, (won.getOrThrow() as EventOccurrenceAnswer).status)
        assertRefused("Lesson: no free place") { lost.getOrThrow() }
        assertEquals(InvitationStatus.DECLINED, answerRepository.findByInvitationIdAndOccurrenceStartAt(invitationOf(event, ben).id, second)!!.status)
    }

    @Test
    fun `two asked for the same place after the deadline, the faster one gets it`() {
        val event = lesson(maxParticipants = 1, invitees = listOf(anna, ben))
        clock.advance(start - hours(24) - clock.millis())

        val (won, lost) = race({ respond(event, ben, accepted = true) }, { respond(event, anna, accepted = true) })

        assertEquals(InvitationStatus.ACCEPTED, (won.getOrThrow() as EventInvitation).status)
        assertRefused("Lesson: no free place") { lost.getOrThrow() }
        assertEquals(InvitationStatus.PENDING, invitationOf(event, anna).status)
    }

    // Members who leave

    @Test
    fun `a member who leaves loses every invitation and answer, and the next one waiting moves up`() {
        val single = lesson()
        respond(single, anna, accepted = true)
        val series = lesson(recurrence = weekly)
        answerDate(series, anna, second, accepted = true)
        published.clear()

        eventService.removeMember(anna.id, admin.id)

        assertEquals(emptyList(), invitationRepository.invitations.filter { it.userId == anna.id && !it.deleted })
        assertEquals(emptyList(), answerRepository.answers.filter { it.userId == anna.id && !it.deleted })
        assertEquals(listOf(single.id, series.id), offered().map { it.eventId })
        assertEquals(setOf(clara.id), offered().flatMap { it.userIds }.toSet())
        assertEquals(emptyList(), published.filterIsInstance<com.lerchenflo.hufly.server.core.notification.EventChanged>())
    }
}
