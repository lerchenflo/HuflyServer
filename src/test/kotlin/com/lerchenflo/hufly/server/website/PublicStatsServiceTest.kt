package com.lerchenflo.hufly.server.website

import com.lerchenflo.hufly.server.core.security.MutableClock
import com.lerchenflo.hufly.server.repository.FakeHorseRepository
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.repository.FakeUserRepository
import com.lerchenflo.hufly.server.testdata.testHorse
import com.lerchenflo.hufly.server.testdata.testStable
import com.lerchenflo.hufly.server.testdata.testUser
import org.bson.types.ObjectId
import kotlin.test.Test
import kotlin.test.assertEquals

/** Usage numbers for the sales website: totals over all stables, deleted ones left out. */
class PublicStatsServiceTest {

    private val horses = FakeHorseRepository()
    private val stables = FakeStableRepository()
    private val users = FakeUserRepository()
    private val clock = MutableClock()
    private val service = PublicStatsService(horses, stables, users, clock)

    @Test
    fun `counts live horses and stables of every stable`() {
        val first = stables.save(testStable(id = ObjectId.get(), adminUserId = ObjectId.get()))
        val second = stables.save(testStable(id = ObjectId.get(), adminUserId = ObjectId.get()))
        stables.save(testStable(id = ObjectId.get(), adminUserId = ObjectId.get()).copy(deleted = true))
        horses.save(testHorse(stableId = first.id))
        horses.save(testHorse(stableId = first.id))
        horses.save(testHorse(stableId = second.id))
        horses.save(testHorse(stableId = second.id, deleted = true))

        val stats = service.stats()

        assertEquals(3, stats.horses)
        assertEquals(2, stats.stables)
    }

    @Test
    fun `counts live memberships, someone in two stables twice, removed ones not`() {
        val accountId = ObjectId.get()
        users.save(testUser(stableId = ObjectId.get()).copy(accountId = accountId))
        users.save(testUser(stableId = ObjectId.get()).copy(accountId = accountId))
        users.save(testUser())
        users.save(testUser(deleted = true))

        assertEquals(3, service.stats().members)
    }

    @Test
    fun `without any data everything is zero`() {
        assertEquals(PublicStats(horses = 0, stables = 0, members = 0), service.stats())
    }

    @Test
    fun `numbers are kept for 5 minutes, then counted again`() {
        horses.save(testHorse())
        assertEquals(1, service.stats().horses)

        horses.save(testHorse())
        clock.advance(5 * 60_000L - 1)
        assertEquals(1, service.stats().horses)

        clock.advance(1)
        assertEquals(2, service.stats().horses)
    }
}
