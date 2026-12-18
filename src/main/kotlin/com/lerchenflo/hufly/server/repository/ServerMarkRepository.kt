package com.lerchenflo.hufly.server.repository

import com.lerchenflo.hufly.server.core.ServerMark
import org.springframework.data.repository.Repository

interface ServerMarkRepository : Repository<ServerMark, String> {
    fun findById(id: String): ServerMark?

    /** Fails with a duplicate key error if the mark is set already. */
    fun insert(mark: ServerMark): ServerMark
}
