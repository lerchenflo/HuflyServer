package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.badRequest
import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.access.AccessService
import com.lerchenflo.hufly.server.core.idempotentCreate
import com.lerchenflo.hufly.server.core.notification.EventChange
import com.lerchenflo.hufly.server.core.notification.EventChanged
import com.lerchenflo.hufly.server.core.notification.EventInvited
import com.lerchenflo.hufly.server.core.notification.InvitationAnswered
import com.lerchenflo.hufly.server.core.notification.NotificationEvent
import com.lerchenflo.hufly.server.core.recurrence.Recurrence
import com.lerchenflo.hufly.server.core.recurrence.requireOccurrence
import com.lerchenflo.hufly.server.core.sync.SyncCollection
import com.lerchenflo.hufly.server.core.sync.VersionCounterService
import com.lerchenflo.hufly.server.core.sync.VersionSyncResponse
import com.lerchenflo.hufly.server.core.sync.versionSync
import com.lerchenflo.hufly.server.event.model.DEFAULT_REMINDER_MINUTES
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.event.model.EventInvitation
import com.lerchenflo.hufly.server.event.model.EventInvitationResponse
import com.lerchenflo.hufly.server.event.model.EventOccurrence
import com.lerchenflo.hufly.server.event.model.EventOccurrenceAnswer
import com.lerchenflo.hufly.server.event.model.EventResponse
import com.lerchenflo.hufly.server.event.model.EventSplit
import com.lerchenflo.hufly.server.event.model.InvitationStatus
import com.lerchenflo.hufly.server.event.model.LessonFields
import com.lerchenflo.hufly.server.event.model.toEventInvitationResponse
import com.lerchenflo.hufly.server.event.model.toEventResponse
import com.lerchenflo.hufly.server.repository.EventInvitationRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceAnswerRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceRepository
import com.lerchenflo.hufly.server.repository.EventRepository
import com.lerchenflo.hufly.server.repository.HorseRepository
import com.lerchenflo.hufly.server.repository.TagRepository
import com.lerchenflo.hufly.server.repository.UserRepository
import com.lerchenflo.hufly.server.tag.model.Permission
import com.lerchenflo.hufly.server.tag.model.TagType
import com.lerchenflo.hufly.server.user.model.User
import org.bson.types.ObjectId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Limit
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/**
 * Creating needs EVENT_EDIT; changing an event or its invitations needs EVENT_EDIT and being its creator or the admin.
 * Invitees, the creator and EVENT_VIEW holders see an event with its whole invitation list.
 *
 * Visibility depends on invitations, so changing who is invited re-stamps the event and all its invitations, date changes and per-date answers:
 * a new invitee then syncs the older rows, and a removed one gets them as deleted.
 */
@Service
class EventService(
    private val eventRepository: EventRepository,
    private val invitationRepository: EventInvitationRepository,
    private val occurrenceRepository: EventOccurrenceRepository,
    private val answerRepository: EventOccurrenceAnswerRepository,
    private val userRepository: UserRepository,
    private val horseRepository: HorseRepository,
    private val tagRepository: TagRepository,
    private val accessService: AccessService,
    private val versionCounterService: VersionCounterService,
    private val clock: Clock,
    private val events: ApplicationEventPublisher,
    private val lessons: LessonService,
) {
    fun createEvent(
        requester: User,
        title: String,
        description: String,
        startAt: Long,
        endAt: Long,
        horseIds: List<ObjectId>,
        inviteeUserIds: List<ObjectId>,
        clientId: String? = null,
        recurrence: Recurrence? = null,
        splitFrom: EventSplit? = null,
        lesson: LessonFields = LessonFields(),
        participantsVisible: Boolean = true,
        reminderMinutes: List<Int>? = null,
    ): Event {
        accessService.requirePermission(requester, Permission.EVENT_EDIT)
        return idempotentCreate(clientId, { eventRepository.findByStableIdAndClientId(requester.stableId, it) }) {
            val invitees = inviteeUserIds.distinct() - requester.id
            validate(requester, startAt, endAt, horseIds)
            val lessonFields = validLesson(requester, lesson, keptTypeId = null)
            requireOwnUsers(requester, invitees)
            requireInvitationCap(invitees.size)
            val splitSource = splitFrom?.let { requireSplitSource(requester, it) }
            val now = clock.millis()
            val event = saveEvent(
                Event(
                    stableId = requester.stableId,
                    creatorUserId = requester.id,
                    title = title,
                    description = description,
                    startAt = startAt,
                    endAt = endAt,
                    horseIds = horseIds.distinct(),
                    recurrence = recurrence,
                    createdAt = now,
                    updatedAt = now,
                    updatedBy = requester.id,
                    clientId = clientId,
                    splitFromEventId = splitFrom?.eventId,
                    splitFromOccurrenceStartAt = splitFrom?.occurrenceStartAt,
                    participantsVisible = participantsVisible,
                    reminderMinutes = reminderMinutes ?: splitSource?.reminderMinutes ?: DEFAULT_REMINDER_MINUTES,
                ).withLesson(lessonFields)
            )
            invitees.forEach { addInvitation(requester, event, it, null) }
            val fresh = lessons.withPlace(event, invitees - invitedBeforeSplit(event), lessons.datesOf(event, null))
            if (fresh.isNotEmpty()) announce(EventInvited(event.stableId, requester.id, event.id, fresh, null))
            event
        }
    }

    fun updateEvent(
        requester: User,
        eventId: ObjectId,
        title: String,
        description: String,
        startAt: Long,
        endAt: Long,
        horseIds: List<ObjectId>,
        recurrence: Recurrence? = null,
        lesson: LessonFields = LessonFields(),
        participantsVisible: Boolean = true,
        reminderMinutes: List<Int>? = null,
    ): Event {
        val event = managedEvent(requester, eventId)
        validate(requester, startAt, endAt, horseIds)
        val lessonFields = validLesson(requester, lesson, keptTypeId = event.eventTypeId)
        val told = if (startAt != event.startAt || endAt != event.endAt) acceptedUpcoming(requester, event) else emptyList()
        return lessons.movingUp(requester.id, event, lessons.datesOf(event, null)) {
            saveEvent(
                event.copy(
                    title = title,
                    description = description,
                    startAt = startAt,
                    endAt = endAt,
                    horseIds = horseIds.distinct(),
                    recurrence = recurrence,
                    participantsVisible = participantsVisible,
                    reminderMinutes = reminderMinutes ?: event.reminderMinutes,
                    updatedAt = clock.millis(),
                    updatedBy = requester.id,
                ).withLesson(lessonFields)
            )
        }.also { announceChange(requester, it, told, EventChange.MOVED) }
    }

    fun deleteEvent(requester: User, eventId: ObjectId) {
        val event = managedEvent(requester, eventId)
        val told = acceptedUpcoming(requester, event)
        val now = clock.millis()
        invitationRepository.findByEventIdAndDeletedFalse(event.id).forEach {
            saveInvitation(it.copy(deleted = true, updatedAt = now, updatedBy = requester.id))
        }
        occurrenceRepository.findByEventIdAndDeletedFalse(event.id).forEach {
            saveOccurrence(it.copy(deleted = true, updatedAt = now, updatedBy = requester.id))
        }
        answerRepository.findByEventIdAndDeletedFalse(event.id).forEach {
            saveAnswer(it.copy(deleted = true, updatedAt = now, updatedBy = requester.id))
        }
        saveEvent(event.copy(deleted = true, updatedAt = now, updatedBy = requester.id))
        announceChange(requester, event, told, EventChange.DELETED)
    }

    /**
     * Already invited users are skipped. With [occurrenceStartAt] the users are invited to that one date of the series;
     * users invited to the whole series and the creator are skipped then. The creator takes part in the whole event
     * ("Ich nehme auch teil") as accepted, without a push. Answers the live invitations afterwards.
     */
    fun invite(requester: User, eventId: ObjectId, userIds: List<ObjectId>, occurrenceStartAt: Long? = null): List<EventInvitation> {
        val event = managedEvent(requester, eventId)
        if (occurrenceStartAt != null) event.recurrence.requireOccurrence(event.startAt, occurrenceStartAt)
        requireOwnUsers(requester, userIds)
        val live = invitationRepository.findByEventIdAndDeletedFalse(event.id)
        val skipped = live.filter { it.occurrenceStartAt == null || it.occurrenceStartAt == occurrenceStartAt }.map { it.userId }.toSet()
        val newUserIds = userIds.distinct().filter { it !in skipped && (it != event.creatorUserId || occurrenceStartAt == null) }
        if (newUserIds.isNotEmpty()) {
            requireInvitationCap(live.size + newUserIds.size)
            val dates = lessons.datesOf(event, occurrenceStartAt)
            lessons.movingUp(requester.id, event, dates) {
                newUserIds.forEach { addInvitation(requester, event, it, occurrenceStartAt) }
                restamp(event)
            }
            val invitees = lessons.withPlace(event, newUserIds - event.creatorUserId - invitedBeforeSplit(event), dates)
            if (invitees.isNotEmpty()) announce(EventInvited(event.stableId, requester.id, event.id, invitees, occurrenceStartAt))
        }
        return invitationRepository.findByEventIdAndDeletedFalse(event.id)
    }

    fun removeInvitation(requester: User, invitationId: ObjectId) {
        val invitation = liveInvitation(requester, invitationId)
        val event = managedEvent(requester, invitation.eventId)
        val now = clock.millis()
        val told = invitation.userId.takeIf { invitation.userId != requester.id && participation(event).acceptsUpcoming(invitation, now) }
        lessons.movingUp(requester.id, event, lessons.datesOf(event, invitation.occurrenceStartAt)) {
            saveInvitation(invitation.copy(deleted = true, updatedAt = now, updatedBy = requester.id))
            answerRepository.findByInvitationIdAndDeletedFalse(invitation.id).forEach {
                saveAnswer(it.copy(deleted = true, updatedAt = now, updatedBy = requester.id))
            }
            restamp(event)
        }
        announceChange(requester, event, listOfNotNull(told), EventChange.UNINVITED, invitation.occurrenceStartAt)
    }

    /**
     * A membership ended ([actorId] removed it, or the member left): their invitations and answers go without a push,
     * and in lessons the next ones waiting move up. Their own events stay.
     */
    fun removeMember(userId: ObjectId, actorId: ObjectId) {
        val now = clock.millis()
        invitationRepository.findByUserIdAndDeletedFalse(userId).forEach { invitation ->
            val event = eventRepository.findById(invitation.eventId)?.takeUnless { it.deleted }
            val remove = {
                saveInvitation(invitation.copy(deleted = true, updatedAt = now, updatedBy = actorId))
                answerRepository.findByInvitationIdAndDeletedFalse(invitation.id).forEach {
                    saveAnswer(it.copy(deleted = true, updatedAt = now, updatedBy = actorId))
                }
            }
            if (event == null) {
                remove()
            } else {
                lessons.movingUp(actorId, event, lessons.datesOf(event, invitation.occurrenceStartAt)) {
                    remove()
                    restamp(event)
                }
            }
        }
    }

    fun respond(requester: User, invitationId: ObjectId, accepted: Boolean): EventInvitation {
        val invitation = liveInvitation(requester, invitationId)
        if (invitation.userId != requester.id) throw ResponseStatusException(HttpStatus.FORBIDDEN, "Not your invitation")
        val event = eventRepository.findById(invitation.eventId)?.takeUnless { it.deleted }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found")
        if (invitation.occurrenceStartAt == null && event.recurrence != null) {
            throw badRequest("Answer the dates of a series one by one")
        }
        val status = if (accepted) InvitationStatus.ACCEPTED else InvitationStatus.DECLINED
        val now = clock.millis()
        val saved = lessons.movingUp(requester.id, event, listOf(invitation.occurrenceStartAt)) {
            if (status != invitation.status) lessons.requireAnswerAllowed(event, invitation, invitation.occurrenceStartAt, accepted)
            saveInvitation(invitation.copy(status = status, respondedAt = now, updatedAt = now, updatedBy = requester.id))
        }
        if (invitation.status != status) {
            announce(InvitationAnswered(invitation.stableId, requester.id, invitation.eventId, accepted, invitation.occurrenceStartAt))
        }
        return saved
    }

    /**
     * Ends an offer from the waiting list nobody answered in time: [invitation] declines the date [key] (null: a single
     * event) as if its user had, and the place goes to the next one waiting. Nothing happens once it is answered.
     */
    internal fun declineUnanswered(event: Event, invitation: EventInvitation, key: Long?) {
        lessons.movingUp(invitation.userId, event, listOf(key)) {
            val current = eventRepository.findById(event.id)?.takeUnless { it.deleted } ?: return@movingUp
            val seat = lessons.placement(current).seatsOn(key)?.firstOrNull { it.invitation.id == invitation.id }
            if (seat == null || seat.status != InvitationStatus.PENDING || seat.isWaiting) return@movingUp
            if (key != null && invitation.occurrenceStartAt == null) {
                upsertAnswer(seat.invitation, key, InvitationStatus.DECLINED, invitation.userId)
            } else {
                val now = clock.millis()
                saveInvitation(seat.invitation.copy(status = InvitationStatus.DECLINED, respondedAt = now, updatedAt = now, updatedBy = invitation.userId))
            }
        }
    }

    /** The answer of a series invitation for the date [key]; an upsert, so retries and races keep one row. */
    internal fun upsertAnswer(invitation: EventInvitation, key: Long, status: InvitationStatus, by: ObjectId): EventOccurrenceAnswer = retryOnDuplicate {
        val existing = answerRepository.findByInvitationIdAndOccurrenceStartAt(invitation.id, key)
        val now = clock.millis()
        saveAnswer(
            EventOccurrenceAnswer(
                id = existing?.id ?: ObjectId.get(),
                stableId = invitation.stableId,
                eventId = invitation.eventId,
                invitationId = invitation.id,
                userId = invitation.userId,
                occurrenceStartAt = key,
                status = status,
                respondedAt = now,
                updatedAt = now,
                updatedBy = by,
            )
        )
    }

    /** Hands the change to the push notifications, see [NotificationEvent]. */
    internal fun announce(event: NotificationEvent) = events.publishEvent(event)

    private fun announceChange(requester: User, event: Event, userIds: List<ObjectId>, change: EventChange, occurrenceStartAt: Long? = null) {
        if (userIds.isNotEmpty()) announce(EventChanged(event.stableId, requester.id, event.id, userIds, change, occurrenceStartAt))
    }

    /** Who hears about a change of [event]: everyone but [requester] who accepted a date that is not over yet. */
    private fun acceptedUpcoming(requester: User, event: Event) = participation(event).acceptedUpcoming(clock.millis()) - requester.id

    private fun participation(event: Event) = EventParticipation(
        event,
        invitationRepository.findByEventIdAndDeletedFalse(event.id),
        occurrenceRepository.findByEventIdAndDeletedFalse(event.id),
        answerRepository.findByEventIdAndDeletedFalse(event.id),
    )

    fun syncEvents(requester: User, since: Long, pageSize: Int): VersionSyncResponse<EventResponse> {
        val seesAll = seesAll(requester)
        val invitedEventIds = invitedEventIds(requester)
        val watermark = versionCounterService.safeWatermark(SyncCollection.EVENTS)
        val rows = eventRepository.findVersionPage(requester.stableId, since, watermark, Limit.of(pageSize + 1))
        return versionSync(
            rows, since, pageSize,
            visible = { seesAll || it.creatorUserId == requester.id || it.id in invitedEventIds },
            toResponse = { it.toEventResponse() },
        )
    }

    fun syncInvitations(requester: User, since: Long, pageSize: Int): VersionSyncResponse<EventInvitationResponse> {
        val seesAll = seesAll(requester)
        val visibleEventIds = invitedEventIds(requester) + eventRepository.findByCreatorUserIdAndDeletedFalse(requester.id).map { it.id }
        val watermark = versionCounterService.safeWatermark(SyncCollection.EVENT_INVITATIONS)
        val rows = invitationRepository.findVersionPage(requester.stableId, since, watermark, Limit.of(pageSize + 1))
        return versionSync(
            rows, since, pageSize,
            visible = { seesAll || it.eventId in visibleEventIds },
            toResponse = { it.toEventInvitationResponse() },
        )
    }

    private fun seesAll(requester: User) = Permission.EVENT_VIEW in accessService.effectivePermissions(requester)

    /** Like the invitation sync: EVENT_VIEW, the creator and every invitee (also to single dates) see an event's rows. */
    internal fun eventVisibility(requester: User): (ObjectId) -> Boolean {
        if (seesAll(requester)) return { true }
        val visible = invitedEventIds(requester) + eventRepository.findByCreatorUserIdAndDeletedFalse(requester.id).map { it.id }
        return { it in visible }
    }

    private fun invitedEventIds(requester: User) =
        invitationRepository.findByUserIdAndDeletedFalse(requester.id).mapTo(mutableSetOf()) { it.eventId }

    private fun restamp(event: Event) {
        saveEvent(event)
        invitationRepository.findByEventIdAndDeletedFalse(event.id).forEach { saveInvitation(it) }
        occurrenceRepository.findByEventIdAndDeletedFalse(event.id).forEach { saveOccurrence(it) }
        answerRepository.findByEventIdAndDeletedFalse(event.id).forEach { saveAnswer(it) }
    }

    /** Saves a new invitation; on a split series it takes over what the user answered on the old one from the split date on. */
    private fun addInvitation(requester: User, event: Event, userId: ObjectId, occurrenceStartAt: Long?) {
        val invitation = newInvitation(requester, event, userId, occurrenceStartAt)
        val splitFrom = event.splitFromEventId ?: return run { saveInvitation(invitation) }
        val splitAt = event.splitFromOccurrenceStartAt ?: return run { saveInvitation(invitation) }
        val old = invitationRepository.findByEventIdAndDeletedFalse(splitFrom)
            .firstOrNull { it.userId == userId && it.occurrenceStartAt == occurrenceStartAt }
        if (occurrenceStartAt != null) {
            val answered = old?.takeIf { it.status != InvitationStatus.PENDING }
            saveInvitation(answered?.let { invitation.copy(status = it.status, respondedAt = it.respondedAt) } ?: invitation)
            return
        }
        val saved = saveInvitation(invitation)
        if (old == null) return
        val now = clock.millis()
        answerRepository.findByInvitationIdAndDeletedFalse(old.id).filter { it.occurrenceStartAt >= splitAt }.forEach {
            saveAnswer(
                it.copy(
                    id = ObjectId.get(), eventId = event.id, invitationId = saved.id, updatedAt = now, updatedBy = requester.id,
                )
            )
        }
    }

    /** Users of the old series were invited before, so a split must not push them again. */
    private fun invitedBeforeSplit(event: Event): Set<ObjectId> =
        event.splitFromEventId?.let { id -> invitationRepository.findByEventIdAndDeletedFalse(id).mapTo(mutableSetOf()) { it.userId } }
            ?: emptySet()

    private fun requireSplitSource(requester: User, splitFrom: EventSplit): Event {
        val source = eventRepository.findById(splitFrom.eventId)
            ?.takeIf { it.stableId == requester.stableId && !it.deleted && it.recurrence != null }
            ?: throw badRequest("Unknown series to split")
        if (source.creatorUserId != requester.id && !accessService.isAdmin(requester)) throw badRequest("Not your series to split")
        return source
    }

    private fun newInvitation(requester: User, event: Event, userId: ObjectId, occurrenceStartAt: Long? = null): EventInvitation {
        val now = clock.millis()
        val organiser = userId == event.creatorUserId
        return EventInvitation(
            stableId = event.stableId,
            eventId = event.id,
            userId = userId,
            status = if (organiser) InvitationStatus.ACCEPTED else InvitationStatus.PENDING,
            invitedAt = now,
            respondedAt = if (organiser) now else null,
            occurrenceStartAt = occurrenceStartAt,
            updatedAt = now,
            updatedBy = requester.id,
        )
    }

    private fun saveEvent(event: Event): Event =
        versionCounterService.withVersion(SyncCollection.EVENTS) { version -> eventRepository.save(event.copy(version = version)) }

    private fun saveInvitation(invitation: EventInvitation): EventInvitation =
        versionCounterService.withVersion(SyncCollection.EVENT_INVITATIONS) { version ->
            invitationRepository.save(invitation.copy(version = version))
        }

    internal fun saveOccurrence(occurrence: EventOccurrence): EventOccurrence =
        versionCounterService.withVersion(SyncCollection.EVENT_OCCURRENCES) { version ->
            occurrenceRepository.save(occurrence.copy(version = version))
        }

    internal fun saveAnswer(answer: EventOccurrenceAnswer): EventOccurrenceAnswer =
        versionCounterService.withVersion(SyncCollection.EVENT_OCCURRENCE_ANSWERS) { version ->
            answerRepository.save(answer.copy(version = version))
        }

    /** EVENT_EDIT plus being the creator or the admin (who has every permission anyway). */
    internal fun managedEvent(requester: User, eventId: ObjectId): Event {
        accessService.requirePermission(requester, Permission.EVENT_EDIT)
        val event = eventRepository.findById(eventId)?.takeIf { it.stableId == requester.stableId && !it.deleted }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found")
        if (event.creatorUserId != requester.id && !accessService.isAdmin(requester)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the creator or the admin can change this event")
        }
        return event
    }

    internal fun liveInvitation(requester: User, invitationId: ObjectId): EventInvitation =
        invitationRepository.findById(invitationId)?.takeIf { it.stableId == requester.stableId && !it.deleted }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Invitation not found")

    private fun validate(requester: User, startAt: Long, endAt: Long, horseIds: List<ObjectId>) {
        if (endAt < startAt) throw badRequest("End before start")
        val horsesOk = horseIds.isNotEmpty() &&
            horseIds.all { id -> horseRepository.findById(id)?.let { it.stableId == requester.stableId && !it.deleted } == true }
        if (!horsesOk) throw badRequest("An event needs at least one horse of the stable (EVT-5)")
    }

    /** An event keeps its Terminart when the tag was deleted since; a newly picked one must be live. */
    private fun validLesson(requester: User, lesson: LessonFields, keptTypeId: ObjectId?): LessonFields {
        lesson.eventTypeId?.takeIf { it != keptTypeId }?.let { typeId ->
            val valid = tagRepository.findById(typeId)?.let { it.stableId == requester.stableId && !it.deleted && it.type == TagType.EVENT_TYPE } == true
            if (!valid) throw badRequest("Unknown event type")
        }
        val order = lesson.participantOrder.distinct()
        if (!order.all { id -> userRepository.findById(id)?.stableId == requester.stableId }) throw badRequest("Unknown user in participantOrder")
        return lesson.copy(participantOrder = order)
    }

    private fun Event.withLesson(lesson: LessonFields) = copy(
        eventTypeId = lesson.eventTypeId,
        maxParticipants = lesson.maxParticipants,
        leaveLockHours = lesson.leaveLockHours,
        answerHours = lesson.answerHours,
        participantOrder = lesson.participantOrder,
    )

    private fun requireOwnUsers(requester: User, userIds: List<ObjectId>) {
        val valid = userIds.all { id -> userRepository.findById(id)?.let { it.stableId == requester.stableId && !it.deleted } == true }
        if (!valid) throw badRequest("Unknown user")
    }

    /** EVT-7 sets no participant limit; this technical cap only bounds the work of re-stamping. */
    private fun requireInvitationCap(liveInvitations: Int) {
        if (liveInvitations > MAX_INVITATIONS_PER_EVENT) throw badRequest("At most $MAX_INVITATIONS_PER_EVENT invitations per event")
    }

}

const val MAX_INVITATIONS_PER_EVENT = 500
