package com.lerchenflo.hufly.server.event

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.MILLIS_PER_DAY
import com.lerchenflo.hufly.server.repository.LessonDateRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

/** Pushes what time alone brings to lessons: ending answers, opened places and the count at the deadline, see [LessonPushes]. */
@Service
class LessonDeadlines(
    private val upcomingEvents: UpcomingEvents,
    private val lessons: LessonService,
    private val dateRepository: LessonDateRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    fun pushDue() {
        val now = clock.millis()
        dateRepository.deleteByStartAtBefore(now - MILLIS_PER_DAY)
        upcomingEvents.startingIn(now, now + WINDOW_MILLIS) { it.maxParticipants != null }.forEach { lesson ->
            // One broken or busy lesson must not stop the others; the next minute tries again.
            try {
                lessons.pushDue(lesson)
            } catch (e: RuntimeException) {
                log.warn("Event {}: lesson pushes failed: {}", lesson.event.id, e.message)
            }
        }
    }

    private companion object {
        /** The longest answer deadline (14 days) and the warning a day before it. */
        const val WINDOW_MILLIS = 15 * MILLIS_PER_DAY
    }
}
