package com.lerchenflo.hufly.server.notification

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.MILLIS_PER_MINUTE
import com.lerchenflo.hufly.server.core.ServerMarks
import com.lerchenflo.hufly.server.event.MAX_REMINDER_MINUTES
import com.lerchenflo.hufly.server.event.UpcomingEvent
import com.lerchenflo.hufly.server.event.UpcomingEvents
import com.lerchenflo.hufly.server.event.model.Event
import com.lerchenflo.hufly.server.notification.model.NotificationPreferences
import com.lerchenflo.hufly.server.notification.model.SentEventReminder
import com.lerchenflo.hufly.server.repository.SentEventReminderRepository
import com.lerchenflo.hufly.server.user.model.User
import org.bson.types.ObjectId
import org.springframework.dao.DuplicateKeyException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

/**
 * Reminds the invitees who accepted an event or series date at each of the event's `reminderMinutes` before it starts,
 * at once also for digest users, skipping users absent that day. Of several times due after a downtime only the
 * shortest one reminds. A time that was over already when the user accepted, when the event or date was last saved or
 * when the server went live with these times stays silent. [SentEventReminder] keeps it to one push per time.
 */
@Service
class EventReminderService(
    private val upcomingEvents: UpcomingEvents,
    private val sentReminders: SentEventReminderRepository,
    private val reminders: Reminders,
    private val marks: ServerMarks,
    private val clock: Clock,
) {
    private data class Due(val event: Event, val date: UpcomingEvent.Date, val minutes: Int) {
        val remindAt = date.startAt - minutes * MILLIS_PER_MINUTE

        fun record(userId: ObjectId) = SentEventReminder(
            stableId = event.stableId, eventId = event.id, occurrenceAt = date.key, startAt = date.startAt, userId = userId, minutes = minutes,
        )
    }

    private data class ReminderKey(val eventId: ObjectId, val occurrenceAt: Long?, val startAt: Long, val userId: ObjectId, val minutes: Int)

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    fun sendDue() {
        val now = clock.millis()
        val liveSince = marks.since(ServerMarks.EVENT_TIMES)
        sentReminders.deleteByStartAtBefore(now - Reminders.KEEP_SENT_MILLIS)
        val sent = sentReminders.findByStartAtGreaterThan(now).mapTo(mutableSetOf()) { it.key() }
        val run = reminders.run()
        upcomingEvents.startingIn(now, now + MAX_REMINDER_MINUTES * MILLIS_PER_MINUTE) { it.reminderMinutes.isNotEmpty() }.forEach { upcoming ->
            upcoming.dates.mapNotNull { dueOn(upcoming.event, it, now, liveSince) }.forEach { due ->
                val userIds = upcoming.participation.acceptedOn(due.date.key ?: due.date.startAt)
                    .filter { (userId, acceptedAt) -> acceptedAt < due.remindAt && due.record(userId).key() !in sent }.keys.toList()
                reminders.recipients(run, userIds, due.event.stableId, TYPE).forEach { (user, preferences) -> remind(user, due, preferences) }
            }
        }
    }

    private fun dueOn(event: Event, date: UpcomingEvent.Date, now: Long, liveSince: Long): Due? {
        val savedAt = maxOf(event.updatedAt, date.change?.updatedAt ?: 0L)
        return event.reminderMinutes.sorted().map { Due(event, date, it) }.firstOrNull { it.remindAt <= now }
            ?.takeIf { it.remindAt > maxOf(savedAt, liveSince) }
    }

    private fun remind(user: User, due: Due, preferences: NotificationPreferences) {
        if (!preferences.eventReminders || reminders.isAbsent(user, due.date.startAt, preferences.zone)) return
        try {
            sentReminders.insert(due.record(user.id))
        } catch (e: DuplicateKeyException) {
            return
        }
        val data = buildMap {
            put("eventId", due.event.id.toHexString())
            if (due.date.key != null) put("occurrenceAt", due.date.key.toString())
        }
        val title = due.date.change?.title ?: due.event.title
        reminders.send(user, TYPE, "Erinnerung: $title", "Beginn ${formatPushTime(due.date.startAt, preferences.zone)}", data)
    }

    private fun SentEventReminder.key() = ReminderKey(eventId, occurrenceAt, startAt, userId, minutes)

    companion object {
        const val TYPE = "event_reminder"
    }
}
