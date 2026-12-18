package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.event.model.EventInvitation
import com.lerchenflo.hufly.server.event.model.InvitationStatus
import com.lerchenflo.hufly.server.repository.EventInvitationRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceAnswerRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceRepository
import com.lerchenflo.hufly.server.repository.EventRepository
import org.bson.types.ObjectId
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/**
 * The rules of lessons ([Event.maxParticipants] set): places, the waiting list and the answer deadline, see [LessonPlacement].
 * Every change that can free or take a place runs through [movingUp], under the lesson's lock ([LessonLocks]), so
 * checks inside the change see every other change of that lesson; [LessonPushes] tells who it concerns.
 */
@Service
class LessonService(
    private val eventRepository: EventRepository,
    private val invitationRepository: EventInvitationRepository,
    private val occurrenceRepository: EventOccurrenceRepository,
    private val answerRepository: EventOccurrenceAnswerRepository,
    private val locks: LessonLocks,
    private val pushes: LessonPushes,
    private val clock: Clock,
) {
    fun placement(event: Event) = LessonPlacement(
        event,
        invitationRepository.findByEventIdAndDeletedFalse(event.id),
        occurrenceRepository.findByEventIdAndDeletedFalse(event.id),
        answerRepository.findByEventIdAndDeletedFalse(event.id),
        clock.millis(),
    )

    /**
     * 409 unless [invitation] may answer so for the date [key] (null: a single event): people not asked (yet) cannot
     * accept, from the answer deadline on accepted ones cannot leave and decliners not come back, before it decliners
     * need a free place. Call it inside [movingUp] together with the answer's save.
     */
    fun requireAnswerAllowed(event: Event, invitation: EventInvitation, key: Long?, accepted: Boolean) {
        if (event.maxParticipants == null) return
        val placement = placement(event)
        val seat = placement.seatsOn(key)?.firstOrNull { it.invitation.id == invitation.id } ?: return
        when {
            accepted && seat.isWaiting -> throw conflict("Lesson: no free place")
            accepted && seat.status == InvitationStatus.DECLINED -> {
                if (placement.isFixed(key)) throw conflict("Lesson: answers are fixed")
                if (placement.freePlaces(key) == 0) throw conflict("Lesson: no free place")
            }
            !accepted && seat.status == InvitationStatus.ACCEPTED && placement.isFixed(key) -> throw conflict("Lesson: leaving is locked")
        }
    }

    /**
     * The dates a change touches: a single event, the date [occurrenceStartAt] of a series, or for a change to the
     * whole series its next [MOVE_UP_DATES] dates that have not started.
     */
    fun datesOf(event: Event, occurrenceStartAt: Long?): List<Long?> = when {
        event.recurrence == null -> listOf(null)
        occurrenceStartAt != null -> listOf(occurrenceStartAt)
        else -> placement(event).upcomingDates(clock.millis(), MOVE_UP_DATES)
    }

    /**
     * Runs [change] on [event] and pushes what it means for the places on [dates]; one change of a lesson at a time.
     * What time alone brought since the last minute is pushed before, so [change] cannot hide it.
     */
    fun <T> movingUp(actorUserId: ObjectId, event: Event, dates: List<Long?>, change: () -> T): T {
        if (event.maxParticipants == null) return change()
        return locks.holding(event.id, event.stableId) {
            val before = placement(event)
            pushes.pushDue(before, dates)
            change().also { liveLesson(event.id)?.let { pushes.pushChange(actorUserId, before, placement(it), dates) } }
        }
    }

    /** Pushes what time alone brought to the [lesson]'s dates; takes the lock only if there is something. */
    fun pushDue(lesson: UpcomingEvent) {
        val keys = lesson.dates.map { it.key }
        if (!pushes.isDue(LessonPlacement(lesson.event, lesson.invitations, lesson.changes, lesson.answers, clock.millis()), keys)) return
        locks.holding(lesson.event.id, lesson.event.stableId) {
            liveLesson(lesson.event.id)?.let { pushes.pushDue(placement(it), keys) }
        }
    }

    private fun liveLesson(eventId: ObjectId) = eventRepository.findById(eventId)?.takeIf { !it.deleted && it.maxParticipants != null }

    /** Who of [userIds] has a place on [dates]; an invitation push goes only to them, waiting people are not asked yet. */
    fun withPlace(event: Event, userIds: List<ObjectId>, dates: List<Long?>): List<ObjectId> {
        if (event.maxParticipants == null || dates.isEmpty()) return userIds
        val placement = placement(event)
        val placed = dates.flatMapTo(mutableSetOf()) { key -> placement.seatsOn(key).orEmpty().filter { it.hasPlace }.map { it.invitation.userId } }
        return userIds.filter { it in placed }
    }

    private fun conflict(reason: String) = ResponseStatusException(HttpStatus.CONFLICT, reason)

    companion object {
        /** Changes to a whole series move people up on this many upcoming dates; later ones see their place without a push. */
        const val MOVE_UP_DATES = 10
    }
}
