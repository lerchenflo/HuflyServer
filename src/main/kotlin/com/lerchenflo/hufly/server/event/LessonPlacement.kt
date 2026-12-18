package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.MILLIS_PER_HOUR
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.event.model.EventInvitation
import com.lerchenflo.hufly.server.event.model.EventOccurrence
import com.lerchenflo.hufly.server.event.model.EventOccurrenceAnswer
import com.lerchenflo.hufly.server.event.model.InvitationStatus
import org.bson.types.ObjectId

/** An invitee's answer for one date of a lesson; [waitingPosition] counts from 1, null when asked, accepted or declined. */
data class LessonSeat(val invitation: EventInvitation, val status: InvitationStatus, val waitingPosition: Int?) {
    val isWaiting get() = waitingPosition != null
    val isAsked get() = status == InvitationStatus.PENDING && !isWaiting
    val hasPlace get() = status != InvitationStatus.DECLINED && !isWaiting
}

/**
 * Who has a place on which date of a lesson ([Event.maxParticipants] set), placed exactly like the client places them:
 * the participants of a date in [Event.participantOrder] (invitees missing from it last), accepted ones keep their
 * place, open ones are asked for the free places in order, the other open ones wait. The organiser taking part takes
 * no place. From the date's answer deadline on ([deadlineOf]) answers are fixed, and while a place is free one more
 * waiting person is asked at once and every [ROUND_MILLIS] until the start; the fastest gets the place.
 * A date is keyed like its answers: null for a single event, else its original start. Takes the live rows of the event.
 */
class LessonPlacement(
    val event: Event,
    private val invitations: List<EventInvitation>,
    occurrences: List<EventOccurrence>,
    answers: List<EventOccurrenceAnswer>,
    private val now: Long,
) {
    private val changes = occurrences.associateBy { it.occurrenceStartAt }
    private val answers = answers.associateBy { it.invitationId to it.occurrenceStartAt }

    /** Null for a plain event. [at]: who was asked at another time, with the answers of now. */
    fun seatsOn(key: Long?, at: Long = now): List<LessonSeat>? {
        val maxParticipants = event.maxParticipants ?: return null
        val rank = event.participantOrder.withIndex().associate { (index, userId) -> userId to index }
        val ordered = participants(key).filter { it.first.userId != event.creatorUserId }
            .sortedBy { rank[it.first.userId] ?: Int.MAX_VALUE }
        val free = maxParticipants - ordered.count { it.second == InvitationStatus.ACCEPTED }
        var toAsk = if (free > 0) free + roundsOn(key, at) else 0
        var waiting = 0
        return ordered.map { (invitation, status) ->
            val waitingPosition = when {
                status != InvitationStatus.PENDING -> null
                toAsk > 0 -> null.also { toAsk-- }
                else -> ++waiting
            }
            LessonSeat(invitation, status, waitingPosition)
        }
    }

    /** Places nobody holds or is asked for; null for a plain event. */
    fun freePlaces(key: Long?): Int? {
        val maxParticipants = event.maxParticipants ?: return null
        return (maxParticipants - seatsOn(key).orEmpty().count { it.hasPlace }).coerceAtLeast(0)
    }

    /** Until then accepted people may leave and decliners come back; later only the organiser changes who has a place. */
    fun deadlineOf(key: Long?): Long = event.answerDeadline(startOf(key))

    fun isFixed(key: Long?): Boolean = now >= deadlineOf(key)

    /** How many waiting people are asked on top of the free places; stays as it was right before the start. */
    private fun roundsOn(key: Long?, at: Long): Int {
        val sinceDeadline = minOf(at, startOf(key) - 1) - deadlineOf(key)
        return if (sinceDeadline < 0) 0 else (sinceDeadline / ROUND_MILLIS).toInt() + 1
    }

    /** The start of the date [key], moved or not. */
    fun startOf(key: Long?): Long = key?.let { changes[it]?.startAt ?: it } ?: event.startAt

    /** Whether [key] names a live date of the event: null for a single event, else a date of the series not cancelled. */
    fun isDate(key: Long?): Boolean {
        val recurrence = event.recurrence ?: return key == null
        return key != null && changes[key]?.cancelled != true && recurrence.isOccurrence(event.startAt, key)
    }

    /** The next [limit] dates that have not started at [now]. */
    fun upcomingDates(now: Long, limit: Int): List<Long?> {
        val recurrence = event.recurrence ?: return if (event.startAt > now) listOf(null) else emptyList()
        return recurrence.starts(event.startAt).filter { changes[it]?.cancelled != true && startOf(it) > now }.take(limit).toList()
    }

    private fun participants(key: Long?): List<Pair<EventInvitation, InvitationStatus>> {
        val inOrder = invitations.sortedWith(compareBy({ it.invitedAt }, { it.id }))
        if (event.recurrence == null || key == null) return inOrder.filter { it.occurrenceStartAt == null }.map { it to it.status }
        val removed = changes[key]?.removedUserIds.orEmpty().toSet()
        val series = inOrder.filter { it.occurrenceStartAt == null && it.userId !in removed }
        val seriesUsers: Set<ObjectId> = series.mapTo(mutableSetOf()) { it.userId }
        return series.map { it to (answers[it.id to key]?.status ?: InvitationStatus.PENDING) } +
            inOrder.filter { it.occurrenceStartAt == key && it.userId !in seriesUsers }.map { it to it.status }
    }

    companion object {
        const val ROUND_MILLIS = 3 * MILLIS_PER_HOUR
    }
}

/** The answer deadline of a lesson's date starting at [startAt]. */
fun Event.answerDeadline(startAt: Long): Long = startAt - (leaveLockHours?.takeIf { it > 0 } ?: DEFAULT_LOCK_HOURS) * MILLIS_PER_HOUR

private const val DEFAULT_LOCK_HOURS = 24
