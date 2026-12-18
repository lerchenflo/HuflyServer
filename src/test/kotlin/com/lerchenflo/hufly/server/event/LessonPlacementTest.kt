package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.recurrence.Recurrence
import com.lerchenflo.hufly.server.core.recurrence.RecurrenceFrequency
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.event.model.EventInvitation
import com.lerchenflo.hufly.server.event.model.EventOccurrence
import com.lerchenflo.hufly.server.event.model.EventOccurrenceAnswer
import com.lerchenflo.hufly.server.event.model.InvitationStatus
import com.lerchenflo.hufly.server.event.model.InvitationStatus.ACCEPTED
import com.lerchenflo.hufly.server.event.model.InvitationStatus.DECLINED
import com.lerchenflo.hufly.server.event.model.InvitationStatus.PENDING
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import com.lerchenflo.hufly.server.testdata.days
import com.lerchenflo.hufly.server.testdata.hours
import com.lerchenflo.hufly.server.testdata.millis
import com.lerchenflo.hufly.server.testdata.minutes
import org.bson.types.ObjectId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Lessons (client schema 37): who has a place and who waits, exactly like the client's `placed`. */
class LessonPlacementTest {

    private val organiser = ObjectId.get()
    private val anna = ObjectId.get()
    private val ben = ObjectId.get()
    private val clara = ObjectId.get()
    private val dora = ObjectId.get()
    private val start = millis("2026-11-02T16:00:00Z")
    private val week = 7 * 24 * 3600_000L

    private fun lesson(maxParticipants: Int? = 2, order: List<ObjectId> = emptyList(), weekly: Boolean = false) = Event(
        stableId = STABLE_ID, creatorUserId = organiser, title = "Springstunde", description = "", startAt = start,
        endAt = start + 3600_000, horseIds = listOf(ObjectId.get()), createdAt = 0, updatedAt = 0, updatedBy = organiser,
        recurrence = if (weekly) Recurrence(RecurrenceFrequency.WEEKLY, 1, emptyList(), null, null, "Europe/Vienna") else null,
        maxParticipants = maxParticipants, participantOrder = order,
    )

    private var invitedAt = 0L

    private fun invitation(event: Event, userId: ObjectId, status: InvitationStatus = PENDING, occurrenceStartAt: Long? = null) = EventInvitation(
        stableId = STABLE_ID, eventId = event.id, userId = userId, status = status, invitedAt = ++invitedAt, respondedAt = null,
        occurrenceStartAt = occurrenceStartAt, updatedAt = 0, updatedBy = organiser,
    )

    private fun answer(invitation: EventInvitation, key: Long, status: InvitationStatus) = EventOccurrenceAnswer(
        stableId = STABLE_ID, eventId = invitation.eventId, invitationId = invitation.id, userId = invitation.userId,
        occurrenceStartAt = key, status = status, respondedAt = 0, updatedAt = 0, updatedBy = invitation.userId,
    )

    private fun removed(event: Event, key: Long, vararg userIds: ObjectId) = EventOccurrence(
        stableId = STABLE_ID, eventId = event.id, occurrenceStartAt = key, cancelled = false, title = null, description = null,
        startAt = null, endAt = null, horseIds = null, updatedAt = 0, updatedBy = organiser, removedUserIds = userIds.toList(),
    )

    /** user to waiting position, 0 for a place, null for declined. */
    private fun seats(placement: LessonPlacement, key: Long?) =
        placement.seatsOn(key)!!.associate { it.invitation.userId to if (it.status == DECLINED) null else it.waitingPosition ?: 0 }

    @Test
    fun `accepted keep their places, open ones fill the rest in invitation order, the others wait`() {
        val event = lesson(maxParticipants = 2)
        val invitations = listOf(invitation(event, anna), invitation(event, ben, ACCEPTED), invitation(event, clara), invitation(event, dora))

        val placement = LessonPlacement(event, invitations, emptyList(), emptyList(), now = 0)

        assertEquals(mapOf(anna to 0, ben to 0, clara to 1, dora to 2), seats(placement, null))
        assertEquals(0, placement.freePlaces(null))
    }

    @Test
    fun `accepted keep places over the limit and nobody pending gets one then`() {
        val event = lesson(maxParticipants = 1)
        val invitations = listOf(invitation(event, anna, ACCEPTED), invitation(event, ben, ACCEPTED), invitation(event, clara))

        assertEquals(mapOf(anna to 0, ben to 0, clara to 1), seats(LessonPlacement(event, invitations, emptyList(), emptyList(), now = 0), null))
    }

    @Test
    fun `the participant order comes first, invitees missing from it follow in invitation order`() {
        val event = lesson(maxParticipants = 2, order = listOf(dora, ObjectId.get(), clara))
        val invitations = listOf(invitation(event, anna), invitation(event, ben), invitation(event, clara), invitation(event, dora))

        assertEquals(mapOf(dora to 0, clara to 0, anna to 1, ben to 2), seats(LessonPlacement(event, invitations, emptyList(), emptyList(), now = 0), null))
    }

    @Test
    fun `the organiser taking part and decliners take no place and do not wait`() {
        val event = lesson(maxParticipants = 1)
        val invitations = listOf(invitation(event, organiser, ACCEPTED), invitation(event, anna, DECLINED), invitation(event, ben), invitation(event, clara))

        val placement = LessonPlacement(event, invitations, emptyList(), emptyList(), now = 0)

        assertEquals(mapOf(anna to null, ben to 0, clara to 1), seats(placement, null))
        assertEquals(0, placement.freePlaces(null))
    }

    @Test
    fun `free places count accepted and placed open invitees`() {
        val event = lesson(maxParticipants = 3)
        val invitations = listOf(invitation(event, anna, ACCEPTED), invitation(event, ben), invitation(event, clara, DECLINED))

        assertEquals(1, LessonPlacement(event, invitations, emptyList(), emptyList(), now = 0).freePlaces(null))
    }

    @Test
    fun `a plain event has no placement`() {
        val event = lesson(maxParticipants = null)

        assertNull(LessonPlacement(event, listOf(invitation(event, anna)), emptyList(), emptyList(), now = 0).seatsOn(null))
    }

    @Test
    fun `each date of a series is placed on its own answers, removals and date invitations`() {
        val event = lesson(maxParticipants = 2, weekly = true)
        val second = start + week
        val annaSeries = invitation(event, anna)
        val benSeries = invitation(event, ben)
        val claraSeries = invitation(event, clara)
        val doraOnSecond = invitation(event, dora, occurrenceStartAt = second)
        val benOnSecond = invitation(event, ben, ACCEPTED, occurrenceStartAt = second)
        val placement = LessonPlacement(
            event,
            listOf(annaSeries, benSeries, claraSeries, doraOnSecond, benOnSecond),
            listOf(removed(event, second, anna)),
            listOf(answer(annaSeries, start, DECLINED), answer(claraSeries, second, ACCEPTED)),
            now = 0,
        )

        assertEquals(mapOf(anna to null, ben to 0, clara to 0), seats(placement, start))
        // Anna is taken off the second date; Ben's date invitation is ignored since he is invited to the series.
        assertEquals(mapOf(ben to 0, clara to 0, dora to 1), seats(placement, second))
        assertEquals(listOf(benSeries.id, claraSeries.id, doraOnSecond.id), placement.seatsOn(second)!!.map { it.invitation.id })
    }

    @Test
    fun `a series invitation without an answer for the date is open there`() {
        val event = lesson(maxParticipants = 1, weekly = true)
        val anna = invitation(event, anna, ACCEPTED)

        assertEquals(PENDING, LessonPlacement(event, listOf(anna), emptyList(), emptyList(), now = 0).seatsOn(start)!!.single().status)
    }

    // The answer deadline. The same cases run on the client: 4 places, order A to H, A to C accepted, D silent.

    private val people = ('A'..'H').associateWith { ObjectId.get() }
    private val deadline = start - hours(24)

    private fun lessonOfEight(leaveLockHours: Int? = 24) =
        lesson(maxParticipants = 4, order = people.values.toList()).copy(leaveLockHours = leaveLockHours)

    /** The open people asked at [now], as letters; [changed] answers differ from the start, null removes the person. */
    private fun askedAt(now: Long, event: Event = lessonOfEight(), key: Long? = null, changes: List<EventOccurrence> = emptyList(), vararg changed: Pair<Char, InvitationStatus?>): String {
        val statuses = people.keys.associateWith { if (it <= 'C') ACCEPTED else PENDING } + changed
        val invitations = statuses.mapNotNull { (who, status) -> status?.let { invitation(event, people.getValue(who), if (key == null) it else PENDING) to it } }
        val answers = if (key == null) emptyList() else invitations.filter { it.second != PENDING }.map { answer(it.first, key, it.second) }
        val seats = LessonPlacement(event, invitations.map { it.first }, changes, answers, now).seatsOn(key)!!
        val asked = seats.filter { it.status == PENDING && it.hasPlace }.map { it.invitation.userId }
        return people.filterValues { it in asked }.keys.joinToString("")
    }

    @Test
    fun `from the deadline on one more waiting person is asked every 3 hours`() {
        val expected = listOf(
            deadline - minutes(1) to "D", deadline - 1 to "D", deadline to "DE", deadline + hours(3) - minutes(1) to "DE",
            deadline + hours(3) to "DEF", deadline + hours(6) to "DEFG", deadline + hours(12) to "DEFGH",
        )

        assertEquals(expected, expected.map { (now, _) -> now to askedAt(now) })
    }

    @Test
    fun `a full lesson asks nobody, a place given back asks everyone up to the current round`() {
        val later = deadline + hours(4)

        assertEquals("", askedAt(later, changed = arrayOf('E' to ACCEPTED)))
        assertEquals("DFG", askedAt(later, changed = arrayOf('E' to null)))
        assertEquals("DEFG", askedAt(later, changed = arrayOf('A' to null)))
    }

    @Test
    fun `after the deadline a decliner makes room for the next one at once`() {
        assertEquals("EF", askedAt(deadline, changed = arrayOf('D' to DECLINED)))
    }

    @Test
    fun `no leave lock or 0 hours count as 24, another one moves the deadline`() {
        listOf(null, 0, 24).forEach { hours ->
            assertEquals(listOf("D", "DE"), listOf(deadline - 1, deadline).map { askedAt(it, lessonOfEight(hours)) }, "$hours")
        }
        val earlier = start - hours(48)
        assertEquals(listOf("D", "DE"), listOf(earlier - 1, earlier).map { askedAt(it, lessonOfEight(48)) })
    }

    @Test
    fun `a moved date counts from its new start`() {
        val series = lessonOfEight().copy(recurrence = lesson(weekly = true).recurrence)
        val moved = removed(series, start).copy(startAt = start + hours(5), endAt = start + hours(6), removedUserIds = null)

        assertEquals(listOf("D", "DE"), listOf(deadline, deadline + hours(5)).map { askedAt(it, series, start, listOf(moved)) })
    }

    @Test
    fun `rounds stop at the start, a past date keeps its last state`() {
        val lateLock = lessonOfEight(1)

        assertEquals(listOf("DE", "DE", "DE"), listOf(start - 1, start, start + days(30)).map { askedAt(it, lateLock) })
        val threeHours = lessonOfEight(3)
        assertEquals(listOf("DE", "DE"), listOf(start - 1, start).map { askedAt(it, threeHours) })
    }
}
