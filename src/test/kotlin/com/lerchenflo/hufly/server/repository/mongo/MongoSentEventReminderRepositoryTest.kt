package com.lerchenflo.hufly.server.repository.mongo

import com.lerchenflo.hufly.server.notification.model.SentEventReminder
import com.lerchenflo.hufly.server.repository.SentEventReminderRepository
import com.lerchenflo.hufly.server.testdata.OTHER_STABLE_ID
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import org.bson.types.ObjectId
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mongodb.MongoDBContainer
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Runs the derived queries and the unique index against a real MongoDB; the in-memory fakes cannot catch them. */
@SpringBootTest(properties = ["spring.data.mongodb.auto-index-creation=true"])
@Testcontainers(disabledWithoutDocker = true)
class MongoSentEventReminderRepositoryTest {

    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mongo = MongoDBContainer("mongo:8")
    }

    @Autowired lateinit var repository: SentEventReminderRepository
    @Autowired lateinit var mongoTemplate: MongoTemplate

    private val eventId = ObjectId.get()
    private val userId = ObjectId.get()

    private fun reminder(startAt: Long = 100L, minutes: Int = 120, occurrenceAt: Long? = null, stableId: ObjectId = STABLE_ID) =
        SentEventReminder(stableId = stableId, eventId = eventId, occurrenceAt = occurrenceAt, startAt = startAt, userId = userId, minutes = minutes)

    @BeforeTest
    fun setUp() {
        mongoTemplate.remove(Query(), SentEventReminder::class.java)
    }

    @Test
    fun `one reminder per date, start, user and reminder time`() {
        repository.insert(reminder())

        assertFailsWith<DuplicateKeyException> { repository.insert(reminder()) }
        listOf(reminder(minutes = 30), reminder(startAt = 200L), reminder(occurrenceAt = 50L)).forEach { repository.insert(it) }
        assertFailsWith<DuplicateKeyException> { repository.insert(reminder(occurrenceAt = 50L)) }
    }

    @Test
    fun `old reminders and those of a stable can be deleted`() {
        listOf(reminder(), reminder(startAt = 200L), reminder(startAt = 300L, stableId = OTHER_STABLE_ID)).forEach { repository.insert(it) }

        assertEquals(listOf(300L), repository.findByStartAtGreaterThan(200L).map { it.startAt })
        assertEquals(1L, repository.deleteByStartAtBefore(200L))
        assertEquals(1L, repository.deleteByStableId(OTHER_STABLE_ID))
        assertEquals(1L, mongoTemplate.getCollection("sentEventReminders").countDocuments())
    }
}
