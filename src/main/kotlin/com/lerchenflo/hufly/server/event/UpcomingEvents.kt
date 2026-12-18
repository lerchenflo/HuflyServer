package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.event.model.EventInvitation
import com.lerchenflo.hufly.server.event.model.EventOccurrence
import com.lerchenflo.hufly.server.event.model.EventOccurrenceAnswer
import com.lerchenflo.hufly.server.repository.EventInvitationRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceAnswerRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceRepository
import com.lerchenflo.hufly.server.repository.EventRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/** A live event with its live rows and its [dates] that start soon. */
class UpcomingEvent(
    val event: Event,
    val invitations: List<EventInvitation>,
    val changes: List<EventOccurrence>,
    val answers: List<EventOccurrenceAnswer>,
    val dates: List<Date>,
) {
    val participation by lazy { EventParticipation(event, invitations, changes, answers) }

    /** [key] is null for a single event, else the date's original start; [startAt] is the effective start. */
    data class Date(val key: Long?, val startAt: Long, val change: EventOccurrence?)
}

/** Finds the events and series dates of every stable that start soon, for the jobs that push ahead of them. */
@Component
class UpcomingEvents(
    private val eventRepository: EventRepository,
    private val invitationRepository: EventInvitationRepository,
    private val occurrenceRepository: EventOccurrenceRepository,
    private val answerRepository: EventOccurrenceAnswerRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Events that pass [filter] with their dates starting in ([from], [to]], moved ones at their new start, cancelled ones left out. */
    fun startingIn(from: Long, to: Long, filter: (Event) -> Boolean): List<UpcomingEvent> {
        val singles = eventRepository.findSingleStarting(from, to).filter(filter)
        val moved = occurrenceRepository.findMovedStarting(from, to)
        val series = (eventRepository.findSeriesStartingBy(to) + eventRepository.findByIdIn(moved.map { it.eventId }.toSet()))
            .filter { !it.deleted && it.recurrence != null && filter(it) }
            .distinctBy { it.id }
        val changes = occurrenceRepository.findByEventIdInAndDeletedFalse(series.map { it.id }).groupBy { it.eventId }
        val dates = singles.associateWith { listOf(UpcomingEvent.Date(null, it.startAt, null)) } +
            series.associateWith { seriesDates(it, changes[it.id].orEmpty().associateBy { change -> change.occurrenceStartAt }, from, to) }
        val events = dates.filterValues { it.isNotEmpty() }
        val invitations = invitationRepository.findByEventIdInAndDeletedFalse(events.keys.map { it.id }).groupBy { it.eventId }
        val answers = answerRepository.findByEventIdInAndDeletedFalse(events.keys.filter { it.recurrence != null }.map { it.id }).groupBy { it.eventId }
        return events.map { (event, eventDates) ->
            UpcomingEvent(event, invitations[event.id].orEmpty(), changes[event.id].orEmpty(), answers[event.id].orEmpty(), eventDates)
        }
    }

    private fun seriesDates(event: Event, changes: Map<Long, EventOccurrence>, from: Long, to: Long): List<UpcomingEvent.Date> = try {
        val recurrence = event.recurrence!!
        val keys = recurrence.starts(event.startAt).takeWhile { it <= to }.filter { it > from }.toSet() +
            changes.keys.filter { recurrence.isOccurrence(event.startAt, it) }
        keys.map { key -> UpcomingEvent.Date(key, changes[key]?.startAt ?: key, changes[key]) }
            .filter { it.startAt > from && it.startAt <= to && it.change?.cancelled != true }
    } catch (e: RuntimeException) {
        // One broken series must not stop every other event.
        log.warn("Event {}: dates of the series failed: {}", event.id, e.message)
        emptyList()
    }
}
