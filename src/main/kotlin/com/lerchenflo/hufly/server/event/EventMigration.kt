package com.lerchenflo.hufly.server.event

import org.bson.Document
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.mongodb.MongoDatabaseFactory
import org.springframework.stereotype.Component

/** Clears what the server kept for itself before events had their own reminder times (2026-12-18); idempotent. */
@Component
class EventMigration(
    private val databaseFactory: MongoDatabaseFactory,
    @Value("\${migration.events.enabled:true}") private val enabled: Boolean,
) : InitializingBean {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun afterPropertiesSet() {
        if (enabled) migrate()
    }

    fun migrate() {
        val database = databaseFactory.mongoDatabase
        // Places offered with an answer time of their own; the answer deadline replaced them.
        database.getCollection("lessonOffers").drop()
        val reminders = database.getCollection("sentEventReminders")
        // "event_start_user" allowed a single reminder per start; its records do not say which time they were for.
        if (reminders.listIndexes().any { it.getString("name") == "event_start_user" }) {
            reminders.dropIndex("event_start_user")
            val dropped = reminders.deleteMany(Document("minutes", Document("\$exists", false))).deletedCount
            log.info("Dropped the old event reminder index and {} records", dropped)
        }
    }
}
