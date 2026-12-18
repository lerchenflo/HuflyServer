package com.lerchenflo.hufly.server.core

import com.lerchenflo.hufly.server.repository.ServerMarkRepository
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/** When this server first did something, e.g. ran with new rules whose older times must stay silent. */
@Document("serverMarks")
data class ServerMark(@Id val id: String, val at: Long)

@Component
class ServerMarks(private val repository: ServerMarkRepository, private val clock: Clock) {
    private val known = ConcurrentHashMap<String, Long>()

    /** The time of the first call with [name] ever, kept across restarts. */
    fun since(name: String): Long = known.computeIfAbsent(name) {
        repository.findById(name)?.at ?: try {
            repository.insert(ServerMark(name, clock.millis())).at
        } catch (e: DuplicateKeyException) {
            repository.findById(name)!!.at
        }
    }

    companion object {
        /** Events with their own reminder times and answer deadlines (2026-12-18). */
        const val EVENT_TIMES = "eventTimes"
    }
}
