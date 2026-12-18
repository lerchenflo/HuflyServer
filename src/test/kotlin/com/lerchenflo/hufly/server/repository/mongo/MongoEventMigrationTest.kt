package com.lerchenflo.hufly.server.repository.mongo

import com.lerchenflo.hufly.server.event.EventMigration
import com.mongodb.client.model.IndexOptions
import org.bson.Document
import org.bson.types.ObjectId
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.data.mongodb.core.MongoTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mongodb.MongoDBContainer
import kotlin.test.Test
import kotlin.test.assertEquals

/** Leftovers from before reminder times per event: one reminder per start only, and records without their time. */
@SpringBootTest(properties = ["spring.data.mongodb.auto-index-creation=true"])
@Testcontainers(disabledWithoutDocker = true)
class MongoEventMigrationTest {

    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mongo = MongoDBContainer("mongo:8")
    }

    @Autowired lateinit var mongoTemplate: MongoTemplate
    @Autowired lateinit var migration: EventMigration

    @Test
    fun `drops the one-reminder-per-start index and its records, keeps newer records, and may run again`() {
        val reminders = mongoTemplate.getCollection("sentEventReminders")
        val record = Document("eventId", ObjectId.get()).append("startAt", 100L).append("userId", ObjectId.get())
        reminders.insertOne(Document(record))
        reminders.insertOne(Document(record).append("startAt", 200L).append("minutes", 30))
        reminders.createIndex(
            Document("eventId", 1).append("startAt", 1).append("userId", 1), IndexOptions().name("event_start_user").unique(true),
        )

        repeat(2) { migration.migrate() }

        assertEquals(emptyList(), reminders.listIndexes().map { it.getString("name") }.filter { it == "event_start_user" }.toList())
        assertEquals(listOf(200L), reminders.find().map { it.getLong("startAt") }.toList())
    }

    @Test
    fun `drops the offers from before the answer deadline`() {
        mongoTemplate.getCollection("lessonOffers").insertOne(Document("offeredAt", 1L))

        repeat(2) { migration.migrate() }

        assertEquals(false, "lessonOffers" in mongoTemplate.collectionNames)
    }
}
