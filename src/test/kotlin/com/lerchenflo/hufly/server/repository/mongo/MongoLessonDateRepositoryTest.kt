package com.lerchenflo.hufly.server.repository.mongo

import com.lerchenflo.hufly.server.event.model.LessonDate
import com.lerchenflo.hufly.server.repository.LessonDateRepository
import com.lerchenflo.hufly.server.testdata.OTHER_STABLE_ID
import com.lerchenflo.hufly.server.testdata.STABLE_ID
import org.bson.types.ObjectId
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.dao.DuplicateKeyException
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mongodb.MongoDBContainer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Runs the derived queries and the unique index against a real MongoDB; the in-memory fakes cannot catch them. */
@SpringBootTest(properties = ["spring.data.mongodb.auto-index-creation=true"])
@Testcontainers(disabledWithoutDocker = true)
class MongoLessonDateRepositoryTest {

    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mongo = MongoDBContainer("mongo:8")
    }

    @Autowired lateinit var repository: LessonDateRepository

    private val stableId = ObjectId.get()
    private val eventId = ObjectId.get()

    private fun date(key: Long?, startAt: Long = 100L) = LessonDate(stableId = stableId, eventId = eventId, occurrenceStartAt = key, startAt = startAt)

    @Test
    fun `keeps everything noted about a date, an unhandled deadline differs from nobody asked`() {
        val invitation = ObjectId.get()
        val noted = date(null).copy(movedUpAt = mapOf(invitation.toHexString() to 5L), warned = setOf(invitation), asked = emptySet(), toldAccepted = 3)
        repository.save(noted)
        repository.save(date(200L))

        assertEquals(setOf(noted, repository.findByEventId(eventId).single { it.occurrenceStartAt == 200L }), repository.findByEventId(eventId).toSet())
        assertEquals(null, repository.findByEventId(eventId).single { it.occurrenceStartAt == 200L }.asked)
        repository.deleteByStableId(stableId)
    }

    @Test
    fun `one row per date, past ones and a stable's ones can be deleted`() {
        repository.save(date(null))
        repository.save(date(200L, startAt = 200L))
        assertFailsWith<DuplicateKeyException> { repository.save(date(null)) }

        assertEquals(1L, repository.deleteByStartAtBefore(200L))
        assertEquals(listOf<Long?>(200L), repository.findByEventId(eventId).map { it.occurrenceStartAt })
        assertEquals(1L, repository.deleteByStableId(stableId))
    }
}
