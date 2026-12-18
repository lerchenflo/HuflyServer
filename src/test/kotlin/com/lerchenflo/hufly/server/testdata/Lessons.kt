package com.lerchenflo.hufly.server.testdata

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.ServerMark
import com.lerchenflo.hufly.server.core.ServerMarks
import com.lerchenflo.hufly.server.event.LessonLocks
import com.lerchenflo.hufly.server.event.LessonPushes
import com.lerchenflo.hufly.server.event.LessonService
import com.lerchenflo.hufly.server.repository.EventInvitationRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceAnswerRepository
import com.lerchenflo.hufly.server.repository.EventOccurrenceRepository
import com.lerchenflo.hufly.server.repository.EventRepository
import com.lerchenflo.hufly.server.repository.FakeLessonDateRepository
import com.lerchenflo.hufly.server.repository.FakeLessonLockRepository
import com.lerchenflo.hufly.server.repository.FakeServerMarkRepository
import org.springframework.context.ApplicationEventPublisher

/** [LessonService] on fakes, live with its deadlines since [liveSince]. */
fun testLessonService(
    events: EventRepository,
    invitations: EventInvitationRepository,
    occurrences: EventOccurrenceRepository,
    answers: EventOccurrenceAnswerRepository,
    clock: Clock,
    publisher: ApplicationEventPublisher,
    dates: FakeLessonDateRepository = FakeLessonDateRepository(),
    liveSince: Long = 0L,
): LessonService {
    val marks = FakeServerMarkRepository().apply { insert(ServerMark(ServerMarks.EVENT_TIMES, liveSince)) }
    return LessonService(
        events, invitations, occurrences, answers, LessonLocks(FakeLessonLockRepository(), clock),
        LessonPushes(dates, ServerMarks(marks, clock), clock, publisher), clock,
    )
}
