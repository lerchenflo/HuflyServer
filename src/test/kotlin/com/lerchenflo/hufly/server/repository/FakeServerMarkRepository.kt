package com.lerchenflo.hufly.server.repository

import com.lerchenflo.hufly.server.core.ServerMark
import org.springframework.dao.DuplicateKeyException

class FakeServerMarkRepository : ServerMarkRepository {
    val marks = mutableListOf<ServerMark>()

    override fun findById(id: String): ServerMark? = marks.firstOrNull { it.id == id }

    override fun insert(mark: ServerMark): ServerMark {
        if (findById(mark.id) != null) throw DuplicateKeyException(mark.id)
        marks += mark
        return mark
    }
}
