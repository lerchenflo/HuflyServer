package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.MILLIS_PER_DAY
import com.lerchenflo.hufly.server.core.MILLIS_PER_HOUR
import com.lerchenflo.hufly.server.core.ServerMarks
import com.lerchenflo.hufly.server.core.notification.LessonAnswersEnding
import com.lerchenflo.hufly.server.core.notification.LessonCounted
import com.lerchenflo.hufly.server.core.notification.LessonPlaceOffered
import com.lerchenflo.hufly.server.core.notification.NotificationEvent
import com.lerchenflo.hufly.server.event.model.InvitationStatus
import com.lerchenflo.hufly.server.event.model.LessonDate
import com.lerchenflo.hufly.server.repository.LessonDateRepository
import org.bson.types.ObjectId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/**
 * Who hears what about the places on a lesson's dates, noted in [LessonDate] so nobody hears it twice:
 * invitees without an answer are warned a day before the answer deadline, whoever is asked for a free place by moving
 * up or after the deadline is told, and the organiser gets the number of taken places instead of every answer.
 * [pushDue] covers what time alone brings, [pushChange] what a change does; both run under the lesson's lock.
 */
@Component
class LessonPushes(
    private val dateRepository: LessonDateRepository,
    private val marks: ServerMarks,
    private val clock: Clock,
    private val events: ApplicationEventPublisher,
) {
    private class Due(val noted: LessonDate, val pushes: List<NotificationEvent>)

    fun isDue(placement: LessonPlacement, keys: List<Long?>): Boolean = due(placement, keys).isNotEmpty()

    fun pushDue(placement: LessonPlacement, keys: List<Long?>) = due(placement, keys).forEach { due ->
        dateRepository.save(due.noted)
        due.pushes.forEach(events::publishEvent)
    }

    private fun due(placement: LessonPlacement, keys: List<Long?>): List<Due> {
        val near = liveDates(placement, keys).filter { clock.millis() >= warnAt(placement, it) }
        if (near.isEmpty()) return emptyList()
        val notes = notes(placement)
        return near.mapNotNull { key ->
            if (placement.isFixed(key)) opening(placement, key, notes(key)) else warning(placement, key, notes(key))
        }
    }

    private fun warning(placement: LessonPlacement, key: Long?, noted: LessonDate): Due? {
        val warnAt = warnAt(placement, key)
        if (clock.millis() > warnAt + LATEST_WARNING_MILLIS || warnAt <= liveSince()) return null
        val askedBy = warnAt - MILLIS_PER_DAY
        val seats = placement.seatsOn(key).orEmpty().filter { seat ->
            seat.isAsked && seat.id !in noted.warned && seat.invitation.invitedAt <= askedBy &&
                (noted.movedUpAt[seat.id.toHexString()] ?: 0L) <= askedBy
        }
        if (seats.isEmpty()) return null
        val event = placement.event
        return Due(
            noted.copy(warned = noted.warned + seats.map { it.id }),
            listOf(LessonAnswersEnding(event.stableId, event.id, seats.map { it.invitation.userId }, key, noted.startAt)),
        )
    }

    /** The first time after the deadline also notes who was asked before it and sends the count. */
    private fun opening(placement: LessonPlacement, key: Long?, noted: LessonDate): Due? {
        val event = placement.event
        val seats = placement.seatsOn(key).orEmpty()
        if (seats.isEmpty()) return null
        val deadline = placement.deadlineOf(key)
        val silent = deadline <= liveSince()
        val told = noted.asked ?: placement.seatsOn(key, at = if (silent) clock.millis() else deadline - 1).orEmpty().asked()
        val opened = seats.filter { it.isAsked && it.id !in told }
        if (noted.asked != null && opened.isEmpty()) return null
        val accepted = seats.accepted()
        val count = noted.asked == null && !silent && accepted < event.maxParticipants!! && accepted != noted.toldAccepted
        return Due(
            noted.copy(asked = told + seats.asked(), toldAccepted = if (noted.asked == null) accepted else noted.toldAccepted),
            listOfNotNull(
                opened.takeIf { it.isNotEmpty() }?.let { seat ->
                    LessonPlaceOffered(event.stableId, null, event.id, seat.map { it.invitation.userId }, key, noted.startAt, opened = true)
                },
                if (count) counted(placement, key, accepted, null) else null,
            ),
        )
    }

    /**
     * [before] and [after] a change by [actorUserId]: whoever waited and is asked now is told once, for their earliest
     * such date of [keys]; after the deadline not again, unless the lesson had been full.
     */
    fun pushChange(actorUserId: ObjectId, before: LessonPlacement, after: LessonPlacement, keys: List<Long?>) {
        val event = after.event
        val now = clock.millis()
        val notes = notes(after)
        val offered = mutableListOf<Pair<ObjectId, Long?>>()
        val counts = mutableListOf<LessonCounted>()
        liveDates(after, keys).forEach { key ->
            val seatsBefore = before.seatsOn(key).orEmpty()
            val seats = after.seatsOn(key).orEmpty()
            val noted = notes(key)
            val fixed = after.isFixed(key)
            val waited = seatsBefore.filter { it.isWaiting }.mapTo(mutableSetOf()) { it.id }
            val movedUp = seats.filter { it.isAsked && it.id in waited }
            val wasFull = seatsBefore.none { it.isAsked }
            offered += movedUp.filter { !fixed || wasFull || it.id !in noted.asked.orEmpty() }.map { it.invitation.userId to key }

            val accepted = seats.accepted()
            val byOrganiser = actorUserId == event.creatorUserId
            val count = !byOrganiser && organiserHears(seatsBefore, seats, event.maxParticipants!!, noted, fixed)
            if (count) counts += counted(after, key, accepted, actorUserId)
            val changed = noted.copy(
                movedUpAt = noted.movedUpAt + movedUp.associate { it.id.toHexString() to now },
                asked = if (fixed) noted.asked.orEmpty() + seats.asked() else noted.asked,
                toldAccepted = if (count || (byOrganiser && fixed)) accepted else noted.toldAccepted,
            )
            if (changed != noted) dateRepository.save(changed)
        }
        offered.groupBy({ it.first }, { it.second })
            .map { (userId, dates) -> userId to dates.minWith(nullsFirst(naturalOrder<Long>())) }
            .groupBy({ it.second }, { it.first })
            .forEach { (key, userIds) ->
                events.publishEvent(LessonPlaceOffered(event.stableId, actorUserId, event.id, userIds, key, after.startOf(key), opened = after.isFixed(key)))
            }
        counts.forEach(events::publishEvent)
    }

    /** The last place was accepted, nobody is left to ask, or after the deadline any place was taken or lost. */
    private fun organiserHears(before: List<LessonSeat>, after: List<LessonSeat>, places: Int, noted: LessonDate, fixed: Boolean): Boolean {
        val accepted = after.accepted()
        val nobodyLeft = before.any { it.status == InvitationStatus.PENDING } && after.none { it.status == InvitationStatus.PENDING }
        return when {
            accepted >= places -> accepted > before.accepted()
            fixed && accepted != before.accepted() -> true
            after.isEmpty() -> false
            nobodyLeft || (fixed && noted.asked == null) -> accepted != noted.toldAccepted
            else -> false
        }
    }

    private fun counted(placement: LessonPlacement, key: Long?, accepted: Int, actorUserId: ObjectId?) = placement.event.let {
        LessonCounted(it.stableId, actorUserId, it.id, key, placement.startOf(key), accepted, it.maxParticipants!!)
    }

    /** The dates of [keys] that still take place and did not start yet. */
    private fun liveDates(placement: LessonPlacement, keys: List<Long?>) =
        keys.filter { placement.isDate(it) && placement.startOf(it) > clock.millis() }

    /** What was noted about each date so far, for its current start. */
    private fun notes(placement: LessonPlacement): (Long?) -> LessonDate {
        val event = placement.event
        val noted = dateRepository.findByEventId(event.id).associateBy { it.occurrenceStartAt }
        return { key ->
            val startAt = placement.startOf(key)
            noted[key]?.at(startAt) ?: LessonDate(stableId = event.stableId, eventId = event.id, occurrenceStartAt = key, startAt = startAt)
        }
    }

    private fun warnAt(placement: LessonPlacement, key: Long?) = placement.deadlineOf(key) - MILLIS_PER_DAY

    private fun liveSince() = marks.since(ServerMarks.EVENT_TIMES)

    private val LessonSeat.id get() = invitation.id

    private fun List<LessonSeat>.asked(): Set<ObjectId> = filter { it.isAsked }.mapTo(mutableSetOf()) { it.id }

    private fun List<LessonSeat>.accepted(): Int = count { it.status == InvitationStatus.ACCEPTED }

    private companion object {
        /** "noch 24 Stunden" must stay true, so a warning missed by a longer downtime is skipped. */
        const val LATEST_WARNING_MILLIS = MILLIS_PER_HOUR
    }
}
