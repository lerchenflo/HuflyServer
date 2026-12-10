package com.lerchenflo.hufly.server.website

import com.lerchenflo.hufly.server.core.security.MutableClock
import com.lerchenflo.hufly.server.repository.FakeHorseRepository
import com.lerchenflo.hufly.server.repository.FakeStableRepository
import com.lerchenflo.hufly.server.testdata.testHorse
import com.lerchenflo.hufly.server.testdata.testStable
import org.bson.types.ObjectId
import kotlin.test.Test
import kotlin.test.assertEquals

/** Usage numbers for the sales website: totals over all stables, deleted ones left out. */
class PublicStatsServiceTest {

    private val horses = FakeHorseRepository()
    private val stables = FakeStableRepository()
    private val clock = MutableClock()
    private val service = PublicStatsService(horses, stables, clock)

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
    fun `without any data everything is zero`() {
        assertEquals(PublicStats(horses = 0, stables = 0), service.stats())
    }
}
