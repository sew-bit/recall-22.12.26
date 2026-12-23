package com.recall.app.scheduler

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class LedgerTest {

    private val today = LocalDate.of(2026, 12, 23)

    private fun item(id: String, kind: Kind, dueOffset: Long, createdAt: Long = 0) =
        SchedItem(id, kind, null, 1, today.plusDays(dueOffset), false, createdAt)

    @Test
    fun `ledger merges kinds, oldest due first, then creation order`() {
        val items = listOf(
            item("today", Kind.TOPIC, 0),
            item("oldQuick", Kind.QUICK, -3),
            item("lateB", Kind.TOPIC, -1, createdAt = 2),
            item("lateA", Kind.QUICK, -1, createdAt = 1),
            item("future", Kind.TOPIC, 1)
        )
        assertEquals(
            listOf("oldQuick", "lateA", "lateB", "today"),
            Scheduler.ledger(items, today).map { it.id }
        )
    }
}
