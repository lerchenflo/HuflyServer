package com.lerchenflo.hufly.server.notification.model

import org.bson.types.ObjectId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document

/** A reminder time of an event date a member was reminded at, so each one reminds once. */
@Document("sentEventReminders")
@CompoundIndex(
    name = "event_date_start_user_minutes",
    def = "{'eventId': 1, 'occurrenceAt': 1, 'startAt': 1, 'userId': 1, 'minutes': 1}",
    unique = true,
)
data class SentEventReminder(
    @Id val id: ObjectId = ObjectId.get(),
    @Indexed val stableId: ObjectId,
    val eventId: ObjectId,
    /** The date's original start, null for a single event. */
    val occurrenceAt: Long? = null,
    /** The effective start; a moved date reminds again. */
    @Indexed val startAt: Long,
    /** The membership. */
    val userId: ObjectId,
    /** Which of the event's reminder times it was. */
    val minutes: Int,
)
