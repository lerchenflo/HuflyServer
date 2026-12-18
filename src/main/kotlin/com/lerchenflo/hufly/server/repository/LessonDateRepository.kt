package com.lerchenflo.hufly.server.repository

import com.lerchenflo.hufly.server.event.model.LessonDate
import org.bson.types.ObjectId
import org.springframework.data.repository.Repository

interface LessonDateRepository : Repository<LessonDate, ObjectId> {
    fun save(date: LessonDate): LessonDate
    fun findByEventId(eventId: ObjectId): List<LessonDate>
    fun deleteByStartAtBefore(time: Long): Long
    fun deleteByStableId(stableId: ObjectId): Long
}
