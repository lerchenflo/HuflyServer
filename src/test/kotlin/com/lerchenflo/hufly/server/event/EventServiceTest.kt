package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.access.AccessService
import com.lerchenflo.hufly.server.core.notification.EventChange
import com.lerchenflo.hufly.server.core.notification.EventChanged
import com.lerchenflo.hufly.server.core.security.MutableClock
import com.lerchenflo.hufly.server.core.sync.FakeVersionCounterStore
import com.lerchenflo.hufly.server.core.sync.VersionCounterService
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.event.model.InvitationStatus
import com.lerchenflo.hufly.server.repository.FakeEventInvitationRepository
import com.lerchenflo.hufly.server.repository.FakeEventOccurrenceAnswerRepository
import com.lerchenflo.hufly.server.repository.FakeEventOccurrenceRepository
import com.lerchenflo.hufly.server.repository.FakeEventRepository
import com.lerchenflo.hufly.server.repository.FakeHorseRepository
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.repository.FakeTagRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.event.model.LessonFields
import com.lerchenflo.hufly.server.tag.model.Permission
import com.lerchenflo.hufly.server.tag.model.TagType
import com.lerchenflo.hufly.server.testdata.OTHER_STABLE_ID
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import com.lerchenflo.hufly.server.testdata.days
import com.lerchenflo.hufly.server.testdata.millis
import com.lerchenflo.hufly.server.testdata.minusSeconds
import com.lerchenflo.hufly.server.testdata.plusSeconds
import com.lerchenflo.hufly.server.testdata.testHorse
import com.lerchenflo.hufly.server.testdata.testStable
import com.lerchenflo.hufly.server.testdata.testTag
import com.lerchenflo.hufly.server.testdata.testUser
import com.lerchenflo.hufly.server.user.model.User
import org.bson.types.ObjectId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** EVT-1..EVT-8 */
class EventServiceTest {

    private val published = mutableListOf<Any>()
    private fun announced() = published.filterIsInstance<com.lerchenflo.hufly.server.core.notification.NotificationEvent>()

    private val clock = MutableClock()
    private val userRepository = FakeUserRepository()
    private val stableRepository = FakeStableRepository()
    private val tagRepository = FakeTagRepository()
    private val horseRepository = FakeHorseRepository()
    private val eventRepository = FakeEventRepository()
    private val invitationRepository = FakeEventInvitationRepository()
    private val accessService = AccessService(userRepository, userRepository.accounts, stableRepository, tagRepository)
    private val versionCounterService = VersionCounterService(FakeVersionCounterStore())
    private val service = EventService(
        eventRepository, invitationRepository, FakeEventOccurrenceRepository(), FakeEventOccurrenceAnswerRepository(),
        userRepository, horseRepository, tagRepository, accessService, versionCounterService, clock, ApplicationEventPublisher { published += it },
        com.lerchenflo.hufly.server.testdata.testLessonService(eventRepository, invitationRepository, FakeEventOccurrenceRepository(), FakeEventOccurrenceAnswerRepository(), clock, { published += it }),
    )

    private val admin = testUser()
    private val teacherTag = testTag(permissions = setOf(Permission.EVENT_EDIT))
    private val teacher = testUser(roleTagIds = listOf(teacherTag.id))
    private val otherTeacher = testUser(roleTagIds = listOf(teacherTag.id))
    private val viewerTag = testTag(permissions = setOf(Permission.EVENT_VIEW))
    private val viewer = testUser(roleTagIds = listOf(viewerTag.id))
    private val anna = testUser()
    private val ben = testUser()
    private val clara = testUser()
    private val foreigner = testUser(stableId = OTHER_STABLE_ID)
    private val blitz = testHorse()
    private val start = millis("2026-10-10T16:00:00Z")
    private val end = start.plusSeconds(3600)

    @BeforeTest
    fun setUp() {
        listOf(admin, teacher, otherTeacher, viewer, anna, ben, clara, foreigner).forEach { userRepository.save(it) }
        listOf(teacherTag, viewerTag).forEach { tagRepository.save(it) }
        horseRepository.save(blitz)
        stableRepository.save(testStable(adminUserId = admin.id))
        clock.advance(days(1))
    }

    private fun assertStatus(status: HttpStatus, block: () -> Unit) {
        assertEquals(status, assertFailsWith<ResponseStatusException> { block() }.statusCode)
    }

    private fun lesson(by: User = teacher, invitees: List<ObjectId> = listOf(anna.id, ben.id), horses: List<ObjectId> = listOf(blitz.id)) =
        service.createEvent(by, "Reitstunde", "Halle", start, end, horses, invitees)

    private fun invitationOf(event: Event, user: User) =
        invitationRepository.findByEventIdAndDeletedFalse(event.id).single { it.userId == user.id }

    // Create

    @Test
    fun `teacher creates a lesson with horses and pending invitations`() {
        val event = lesson()

        assertEquals(STABLE_ID, event.stableId)
        assertEquals(teacher.id, event.creatorUserId)
        assertEquals(listOf(blitz.id), event.horseIds)
        val invitations = invitationRepository.findByEventIdAndDeletedFalse(event.id)
        assertEquals(setOf(anna.id, ben.id), invitations.map { it.userId }.toSet())
        assertTrue(invitations.all { it.status == InvitationStatus.PENDING && it.invitedAt == clock.millis() })
    }

    @Test
    fun `creating needs EVENT_EDIT, EVENT_VIEW is not enough`() {
        assertStatus(HttpStatus.FORBIDDEN) { lesson(by = viewer) }
    }

    @Test
    fun `an event may have no horse, also after an edit`() {
        val without = lesson(horses = emptyList())
        val before = lesson()

        val edited = service.updateEvent(teacher, before.id, "Stallversammlung", "", start, end, emptyList())

        assertEquals(emptyList(), eventRepository.findById(without.id)!!.horseIds)
        assertEquals(emptyList(), edited.horseIds)
    }

    @Test
    fun `an event rejects deleted horses`() {
        val gone = horseRepository.save(testHorse().copy(deleted = true))

        assertStatus(HttpStatus.BAD_REQUEST) { lesson(horses = listOf(blitz.id, gone.id)) }
    }

    @Test
    fun `event takes only own horses and needs an end after the start`() {
        assertStatus(HttpStatus.BAD_REQUEST) { lesson(horses = listOf(testHorse(stableId = OTHER_STABLE_ID).also { horseRepository.save(it) }.id)) }
        assertStatus(HttpStatus.BAD_REQUEST) { service.createEvent(teacher, "X", "", start, start.minusSeconds(1), listOf(blitz.id), emptyList()) }
    }

    @Test
    fun `invitees must be live users of the own stable`() {
        assertStatus(HttpStatus.BAD_REQUEST) { lesson(invitees = listOf(foreigner.id)) }
    }

    // Edit, delete

    @Test
    fun `creator and admin edit, other teachers cannot`() {
        val event = lesson()

        service.updateEvent(teacher, event.id, "Springstunde", "", start, end, listOf(blitz.id))
        service.updateEvent(admin, event.id, "Dressur", "", start, end, listOf(blitz.id))
        assertEquals("Dressur", eventRepository.findById(event.id)!!.title)

        assertStatus(HttpStatus.FORBIDDEN) { service.updateEvent(otherTeacher, event.id, "X", "", start, end, listOf(blitz.id)) }
        assertStatus(HttpStatus.FORBIDDEN) { service.deleteEvent(otherTeacher, event.id) }
    }

    @Test
    fun `deleting an event soft deletes it and its invitations`() {
        val event = lesson()

        service.deleteEvent(teacher, event.id)

        assertTrue(eventRepository.findById(event.id)!!.deleted)
        assertTrue(invitationRepository.findByEventIdAndDeletedFalse(event.id).isEmpty())
    }

    // Invitations

    @Test
    fun `invitee accepts or declines only their own invitation`() {
        val event = lesson()

        service.respond(anna, invitationOf(event, anna).id, accepted = true)
        service.respond(ben, invitationOf(event, ben).id, accepted = false)

        assertEquals(InvitationStatus.ACCEPTED, invitationOf(event, anna).status)
        assertEquals(clock.millis(), invitationOf(event, anna).respondedAt)
        assertEquals(InvitationStatus.DECLINED, invitationOf(event, ben).status)
        assertStatus(HttpStatus.FORBIDDEN) { service.respond(anna, invitationOf(event, ben).id, accepted = true) }
        assertStatus(HttpStatus.FORBIDDEN) { service.respond(teacher, invitationOf(event, ben).id, accepted = true) }
    }

    @Test
    fun `creator replaces a declined invitee (EVT-4)`() {
        val event = lesson()
        service.respond(ben, invitationOf(event, ben).id, accepted = false)

        service.removeInvitation(teacher, invitationOf(event, ben).id)
        service.invite(teacher, event.id, listOf(clara.id))

        val invited = invitationRepository.findByEventIdAndDeletedFalse(event.id).map { it.userId }.toSet()
        assertEquals(setOf(anna.id, clara.id), invited)
    }

    @Test
    fun `inviting an already invited user changes nothing`() {
        val event = lesson()

        service.invite(teacher, event.id, listOf(anna.id))

        assertEquals(2, invitationRepository.findByEventIdAndDeletedFalse(event.id).size)
    }

    @Test
    fun `an event holds at most 500 live invitations`() {
        val event = lesson()
        val crowd = (1..498).map { userRepository.save(testUser()).id }

        service.invite(teacher, event.id, crowd)

        assertEquals(500, invitationRepository.findByEventIdAndDeletedFalse(event.id).size)
        assertStatus(HttpStatus.BAD_REQUEST) { service.invite(teacher, event.id, listOf(clara.id)) }
    }

    @Test
    fun `creating with more than 500 invitees is rejected`() {
        val crowd = (1..501).map { userRepository.save(testUser()).id }

        assertStatus(HttpStatus.BAD_REQUEST) { lesson(invitees = crowd) }
    }

    @Test
    fun `only creator and admin manage invitations`() {
        val event = lesson()

        assertStatus(HttpStatus.FORBIDDEN) { service.invite(otherTeacher, event.id, listOf(clara.id)) }
        assertStatus(HttpStatus.FORBIDDEN) { service.removeInvitation(anna, invitationOf(event, ben).id) }
        service.invite(admin, event.id, listOf(clara.id))
    }

    @Test
    fun `foreign or deleted events are not found`() {
        val event = lesson()
        service.deleteEvent(teacher, event.id)
        val foreign = eventRepository.save(event.copy(id = ObjectId.get(), stableId = OTHER_STABLE_ID, deleted = false))

        for (id in listOf(event.id, foreign.id)) {
            assertStatus(HttpStatus.NOT_FOUND) { service.updateEvent(admin, id, "X", "", start, end, listOf(blitz.id)) }
            assertStatus(HttpStatus.NOT_FOUND) { service.invite(admin, id, listOf(clara.id)) }
        }
    }

    // Sync

    private fun syncedEventIds(user: User, since: Long = 0) = service.syncEvents(user, since, 400).updatedEntries.map { it.id }.toSet()

    private fun syncedInvitationUsers(user: User, since: Long = 0) =
        service.syncInvitations(user, since, 400).updatedEntries.map { it.userId }.toSet()

    @Test
    fun `invitees see their events with the full invitation list, others see nothing`() {
        val event = lesson()

        assertEquals(setOf(event.id.toHexString()), syncedEventIds(anna))
        assertEquals(setOf(anna.id.toHexString(), ben.id.toHexString()), syncedInvitationUsers(anna))
        assertEquals(emptySet(), syncedEventIds(clara))
        assertEquals(emptySet(), syncedInvitationUsers(clara))
    }

    @Test
    fun `creator and EVENT_VIEW see the event and its invitations`() {
        val event = lesson()

        assertEquals(setOf(event.id.toHexString()), syncedEventIds(teacher))
        assertEquals(setOf(event.id.toHexString()), syncedEventIds(viewer))
        assertEquals(2, syncedInvitationUsers(viewer).size)
    }

    @Test
    fun `a newly invited user gets the older event and all its invitations on the next sync`() {
        val event = lesson()
        val claraEvents = service.syncEvents(clara, 0, 400).newVersion
        val claraInvitations = service.syncInvitations(clara, 0, 400).newVersion

        service.invite(teacher, event.id, listOf(clara.id))

        assertEquals(setOf(event.id.toHexString()), syncedEventIds(clara, claraEvents))
        assertEquals(setOf(anna.id, ben.id, clara.id).map { it.toHexString() }.toSet(), syncedInvitationUsers(clara, claraInvitations))
    }

    @Test
    fun `a removed invitee gets the event and its invitations as deleted`() {
        val event = lesson()
        val benEvents = service.syncEvents(ben, 0, 400).newVersion
        val benInvitations = service.syncInvitations(ben, 0, 400).newVersion

        service.removeInvitation(teacher, invitationOf(event, ben).id)

        assertEquals(listOf(event.id.toHexString()), service.syncEvents(ben, benEvents, 400).deletedEntries)
        assertEquals(2, service.syncInvitations(ben, benInvitations, 400).deletedEntries.size)
    }

    // Idempotent creates, creator never invited

    @Test
    fun `a retried event create answers the first event without new invitations`() {
        val first = service.createEvent(teacher, "Reitstunde", "", start, end, listOf(blitz.id), listOf(anna.id), clientId = "c1")

        val retry = service.createEvent(teacher, "Reitstunde", "", start, end, listOf(blitz.id), listOf(anna.id, ben.id), clientId = "c1")

        assertEquals(first, retry)
        assertEquals(1, eventRepository.events.size)
        assertEquals(1, invitationRepository.invitations.size)
    }

    @Test
    fun `the organiser takes part as an accepted invitee without a push to themselves`() {
        val event = lesson(invitees = listOf(anna.id))
        published.clear()

        val live = service.invite(teacher, event.id, listOf(teacher.id, ben.id))

        assertEquals(setOf(anna.id, ben.id, teacher.id), live.map { it.userId }.toSet())
        val own = invitationOf(event, teacher)
        assertEquals(InvitationStatus.ACCEPTED, own.status)
        assertEquals(clock.millis(), own.respondedAt)
        assertEquals(InvitationStatus.PENDING, invitationOf(event, ben).status)
        assertEquals(
            listOf(com.lerchenflo.hufly.server.core.notification.EventInvited(STABLE_ID, teacher.id, event.id, listOf(ben.id), null)),
            announced(),
        )
    }

    @Test
    fun `the organiser alone taking part announces nothing and a second switch changes nothing`() {
        val event = lesson(invitees = listOf(anna.id))
        published.clear()

        service.invite(teacher, event.id, listOf(teacher.id))
        service.invite(teacher, event.id, listOf(teacher.id))

        assertEquals(1, invitationRepository.findByEventIdAndDeletedFalse(event.id).count { it.userId == teacher.id })
        assertEquals(emptyList(), announced())
    }

    @Test
    fun `the admin may add the organiser too, still accepted and without a push`() {
        val event = lesson(invitees = listOf(anna.id))
        published.clear()

        service.invite(admin, event.id, listOf(teacher.id))

        assertEquals(InvitationStatus.ACCEPTED, invitationOf(event, teacher).status)
        assertEquals(emptyList(), announced())
    }

    @Test
    fun `the organiser or the admin turn the switch off again`() {
        val event = lesson(invitees = listOf(anna.id))
        service.invite(teacher, event.id, listOf(teacher.id))
        service.removeInvitation(teacher, invitationOf(event, teacher).id)
        assertTrue(invitationRepository.findByEventIdAndDeletedFalse(event.id).none { it.userId == teacher.id })

        service.invite(teacher, event.id, listOf(teacher.id))
        service.removeInvitation(admin, invitationOf(event, teacher).id)
        assertTrue(invitationRepository.findByEventIdAndDeletedFalse(event.id).none { it.userId == teacher.id })
    }

    @Test
    fun `invite answers all live invitations, also when nothing changed`() {
        val event = lesson(invitees = listOf(anna.id, ben.id))
        service.removeInvitation(teacher, invitationOf(event, ben).id)

        val live = service.invite(teacher, event.id, listOf(anna.id))

        assertEquals(listOf(anna.id), live.map { it.userId })
    }

    // Push notifications

    @Test
    fun `creating and inviting announce only new invitees, answers only changes`() {
        val event = lesson()
        service.invite(teacher, event.id, listOf(anna.id, clara.id))
        service.invite(teacher, event.id, listOf(anna.id))
        service.respond(anna, invitationOf(event, anna).id, accepted = true)
        service.respond(anna, invitationOf(event, anna).id, accepted = true)
        service.respond(anna, invitationOf(event, anna).id, accepted = false)

        assertEquals(
            listOf(
                com.lerchenflo.hufly.server.core.notification.EventInvited(STABLE_ID, teacher.id, event.id, listOf(anna.id, ben.id), null),
                com.lerchenflo.hufly.server.core.notification.EventInvited(STABLE_ID, teacher.id, event.id, listOf(clara.id), null),
                com.lerchenflo.hufly.server.core.notification.InvitationAnswered(STABLE_ID, anna.id, event.id, true, null),
                com.lerchenflo.hufly.server.core.notification.InvitationAnswered(STABLE_ID, anna.id, event.id, false, null),
            ),
            announced(),
        )
    }

    /** User ids sorted, since their order does not matter. */
    private fun changed(change: EventChange, event: Event, vararg users: User, by: User = teacher, occurrenceStartAt: Long? = null) =
        EventChanged(STABLE_ID, by.id, event.id, users.map { it.id }.sorted(), change, occurrenceStartAt)

    private fun announcedChanges() = announced().map { it as EventChanged }.map { it.copy(userIds = it.userIds.sorted()) }

    /** Anna accepted, Ben declined, Clara has not answered; the organiser takes part. */
    private fun answeredLesson(): Event {
        val event = lesson(invitees = listOf(anna.id, ben.id, clara.id))
        service.invite(teacher, event.id, listOf(teacher.id))
        service.respond(anna, invitationOf(event, anna).id, accepted = true)
        service.respond(ben, invitationOf(event, ben).id, accepted = false)
        published.clear()
        return event
    }

    @Test
    fun `moving an event tells the invitees who accepted, other edits tell nobody`() {
        val event = answeredLesson()

        service.updateEvent(teacher, event.id, "Dressur", "Platz", start, end, listOf(blitz.id))
        assertEquals(emptyList(), announced())

        service.updateEvent(teacher, event.id, "Dressur", "Platz", start, end.plusSeconds(1800), listOf(blitz.id))
        service.updateEvent(admin, event.id, "Dressur", "Platz", start.plusSeconds(3600), end.plusSeconds(3600), listOf(blitz.id))

        assertEquals(listOf(changed(EventChange.MOVED, event, anna), changed(EventChange.MOVED, event, anna, teacher, by = admin)), announcedChanges())
    }

    @Test
    fun `deleting an event tells the invitees who accepted`() {
        val event = answeredLesson()

        service.deleteEvent(teacher, event.id)

        assertEquals(listOf(changed(EventChange.DELETED, event, anna)), announced())
    }

    @Test
    fun `removing an accepted invitation tells its user, other removals nobody`() {
        val event = answeredLesson()

        listOf(anna, ben, clara, teacher).forEach { service.removeInvitation(teacher, invitationOf(event, it).id) }

        assertEquals(listOf(changed(EventChange.UNINVITED, event, anna)), announced())
    }

    @Test
    fun `changes to an event that is over tell nobody`() {
        val event = answeredLesson()
        clock.advance(end - clock.millis())

        service.updateEvent(teacher, event.id, "Reitstunde", "Halle", start.plusSeconds(60), end, listOf(blitz.id))
        service.removeInvitation(teacher, invitationOf(event, anna).id)
        service.deleteEvent(teacher, event.id)

        assertEquals(emptyList(), announced())
    }

    // Lesson fields (client schema 37; supersede EVT-7)

    private fun typedLesson(fields: LessonFields) =
        service.createEvent(teacher, "Springstunde", "", start, end, listOf(blitz.id), listOf(anna.id), lesson = fields)

    @Test
    fun `a lesson takes only a live EVENT_TYPE tag of the own stable`() {
        val type = tagRepository.save(testTag(type = TagType.EVENT_TYPE))
        assertEquals(type.id, typedLesson(LessonFields(eventTypeId = type.id, maxParticipants = 4)).eventTypeId)

        listOf(
            testTag(type = TagType.FOOD),
            testTag(type = TagType.EVENT_TYPE, stableId = OTHER_STABLE_ID),
            testTag(type = TagType.EVENT_TYPE, deleted = true),
        ).forEach { tag ->
            tagRepository.save(tag)
            assertStatus(HttpStatus.BAD_REQUEST) { typedLesson(LessonFields(eventTypeId = tag.id)) }
        }
        assertStatus(HttpStatus.BAD_REQUEST) { typedLesson(LessonFields(eventTypeId = ObjectId.get())) }
    }

    @Test
    fun `an edit keeps an event type deleted since, but cannot pick a deleted one`() {
        val type = tagRepository.save(testTag(type = TagType.EVENT_TYPE))
        val gone = tagRepository.save(testTag(type = TagType.EVENT_TYPE, deleted = true))
        val event = typedLesson(LessonFields(eventTypeId = type.id))
        tagRepository.save(type.copy(deleted = true))

        service.updateEvent(teacher, event.id, "Springstunde", "", start, end, listOf(blitz.id), lesson = LessonFields(eventTypeId = type.id))

        assertEquals(type.id, eventRepository.findById(event.id)!!.eventTypeId)
        assertStatus(HttpStatus.BAD_REQUEST) {
            service.updateEvent(teacher, event.id, "Springstunde", "", start, end, listOf(blitz.id), lesson = LessonFields(eventTypeId = gone.id))
        }
    }

    @Test
    fun `the participant order takes users of the own stable, also uninvited or removed ones, without duplicates`() {
        val left = testUser(deleted = true).also { userRepository.save(it) }

        val event = typedLesson(LessonFields(maxParticipants = 2, participantOrder = listOf(ben.id, anna.id, left.id, ben.id)))

        assertEquals(listOf(ben.id, anna.id, left.id), eventRepository.findById(event.id)!!.participantOrder)
        assertStatus(HttpStatus.BAD_REQUEST) { typedLesson(LessonFields(participantOrder = listOf(foreigner.id))) }
        assertStatus(HttpStatus.BAD_REQUEST) { typedLesson(LessonFields(participantOrder = listOf(ObjectId.get()))) }
    }
}
