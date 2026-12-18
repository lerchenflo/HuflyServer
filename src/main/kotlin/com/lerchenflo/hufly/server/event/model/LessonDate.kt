package com.lerchenflo.hufly.server.event.model

import org.bson.types.ObjectId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document

/**
 * What the server pushed about one date of a lesson, server-internal (never synced) and only written under the
 * lesson's lock. People are named by their invitation. Who has a place is never stored, see `event/LessonPlacement`.
 */
@Document("lessonDates")
@CompoundIndex(name = "eventId_occurrenceStartAt", def = "{'eventId': 1, 'occurrenceStartAt': 1}", unique = true)
data class LessonDate(
    @Id val id: ObjectId = ObjectId.get(),
    @Indexed val stableId: ObjectId,
    val eventId: ObjectId,
    /** The date's key: null for a single event, else the date's original start. */
    val occurrenceStartAt: Long?,
    /** The effective start the fields after [movedUpAt] belong to. */
    @Indexed val startAt: Long,
    /** When someone last moved up from the waiting list, by invitation id. */
    val movedUpAt: Map<String, Long> = emptyMap(),
    /** Who was warned that the answers end. */
    val warned: Set<ObjectId> = emptySet(),
    /** Who was asked for a place by or after the answer deadline; null until the server handled the deadline. */
    val asked: Set<ObjectId>? = null,
    /** The number of taken places the organiser was last told. */
    val toldAccepted: Int? = null,
) {
    /** A date moved to another start begins anew. */
    fun at(startAt: Long): LessonDate =
        if (startAt == this.startAt) this else copy(startAt = startAt, warned = emptySet(), asked = null, toldAccepted = null)
}
