package com.lerchenflo.hufly.server.website

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.MILLIS_PER_MINUTE
import com.lerchenflo.hufly.server.repository.HorseRepository
import com.lerchenflo.hufly.server.repository.StableRepository
import com.lerchenflo.hufly.server.repository.UserRepository
import org.springframework.stereotype.Service

/** [members] counts memberships: someone in two stables counts twice. */
data class PublicStats(val horses: Long, val stables: Long, val members: Long)

/**
 * Usage totals over all stables for the sales website. The endpoint is public, so the totals are counted at most
 * once per [MAX_AGE] however often it is asked.
 */
@Service
class PublicStatsService(
    private val horseRepository: HorseRepository,
    private val stableRepository: StableRepository,
    private val userRepository: UserRepository,
    private val clock: Clock,
) {
    private class Counted(val stats: PublicStats, val at: Long)

    @Volatile private var cached: Counted? = null

    fun stats(): PublicStats {
        val now = clock.millis()
        cached?.takeIf { now - it.at < MAX_AGE }?.let { return it.stats }
        val stats = PublicStats(
            horses = horseRepository.countByDeletedFalse(),
            stables = stableRepository.findByDeletedFalse().size.toLong(),
            members = userRepository.countByDeletedFalse(),
        )
        cached = Counted(stats, now)
        return stats
    }

    companion object {
        const val MAX_AGE = 5 * MILLIS_PER_MINUTE
    }
}
