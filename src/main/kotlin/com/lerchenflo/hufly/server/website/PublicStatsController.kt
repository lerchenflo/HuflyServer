package com.lerchenflo.hufly.server.website

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** Usage totals for the homepage band; public, see `SecurityConfig`. */
@RestController
class PublicStatsController(private val publicStatsService: PublicStatsService) {

    @GetMapping("/public/stats")
    fun stats(): PublicStats = publicStatsService.stats()
}
