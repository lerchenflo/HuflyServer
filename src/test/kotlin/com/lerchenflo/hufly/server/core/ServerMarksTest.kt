package com.lerchenflo.hufly.server.core

import com.lerchenflo.hufly.server.core.security.MutableClock
import com.lerchenflo.hufly.server.repository.FakeServerMarkRepository
import com.lerchenflo.hufly.server.repository.ServerMarkRepository
import org.springframework.dao.DuplicateKeyException
import kotlin.test.Test
import kotlin.test.assertEquals

class ServerMarksTest {
    private val clock = MutableClock(1_000L)
    private val repository = FakeServerMarkRepository()

    @Test
    fun `a mark keeps the time of its first use, also after a restart`() {
        assertEquals(1_000L, ServerMarks(repository, clock).since("lessons"))

        clock.advance(500L)
        val restarted = ServerMarks(repository, clock)
        assertEquals(1_000L, restarted.since("lessons"))
        assertEquals(1_500L, restarted.since("other"))
    }

    @Test
    fun `whoever sets a mark first wins`() {
        // Another thread stores the mark between the lookup and the insert.
        val racing = object : ServerMarkRepository {
            override fun findById(id: String): ServerMark? = repository.findById(id)
            override fun insert(mark: ServerMark): ServerMark {
                repository.insert(ServerMark(mark.id, 900L))
                throw DuplicateKeyException(mark.id)
            }
        }

        assertEquals(900L, ServerMarks(racing, clock).since("lessons"))
    }
}
