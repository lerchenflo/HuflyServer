package com.lerchenflo.hufly.server.website

import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.repository.HorseRepository
import com.lerchenflo.hufly.server.repository.StableRepository
import org.springframework.stereotype.Service

data class PublicStats(val horses: Long, val stables: Long)

/** Usage totals over all stables for the sales website. */
@Service
class PublicStatsService(
    private val horseRepository: HorseRepository,
    private val stableRepository: StableRepository,
    private val clock: Clock,
) {
    fun stats(): PublicStats = PublicStats(
        horses = horseRepository.countByDeletedFalse(),
        stables = stableRepository.findByDeletedFalse().size.toLong(),
    )
}
