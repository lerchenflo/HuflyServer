package com.lerchenflo.hufly.server.repository

import com.lerchenflo.hufly.server.event.model.LessonDate
import org.bson.types.ObjectId
import org.springframework.dao.DuplicateKeyException

class FakeLessonDateRepository : LessonDateRepository {
    val dates = mutableListOf<LessonDate>()

    override fun save(date: LessonDate): LessonDate {
        if (dates.any { it.id != date.id && it.eventId == date.eventId && it.occurrenceStartAt == date.occurrenceStartAt }) {
            throw DuplicateKeyException("eventId_occurrenceStartAt")
        }
        dates.removeIf { it.id == date.id }
        dates += date
        return date
    }

    override fun findByEventId(eventId: ObjectId): List<LessonDate> = dates.filter { it.eventId == eventId }

    override fun deleteByStartAtBefore(time: Long): Long = delete { it.startAt < time }

    override fun deleteByStableId(stableId: ObjectId): Long = delete { it.stableId == stableId }

    private fun delete(which: (LessonDate) -> Boolean): Long = dates.count(which).toLong().also { dates.removeIf(which) }
}
