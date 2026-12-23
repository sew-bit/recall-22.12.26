package com.recall.app.scheduler

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Kind { TOPIC, SUBTOPIC, QUICK }
enum class ReviewAction { DONE, RESET }
enum class Snooze(val days: Long) { ONE_DAY(1), THREE_DAYS(3) }

data class Schedule(val rung: Int, val nextDue: LocalDate)
data class SchedItem(
    val id: String, val kind: Kind, val parentId: String?,
    val rung: Int, val nextDue: LocalDate,
    val archived: Boolean, val createdAt: Long
)
data class ReviewFact(val topicId: String, val action: ReviewAction, val doneAt: Instant)
data class DueSet(val tree: List<SchedItem>, val quick: List<SchedItem>)
data class Capped<T>(val visible: List<T>, val hidden: List<T>)

object Scheduler {
    const val DAILY_CAP = 5

    private val OLDEST_DUE_FIRST = compareBy<SchedItem> { it.nextDue }.thenBy { it.createdAt }

    fun create(today: LocalDate): Schedule = atRung(Ladder.MIN_RUNG, today)

    fun done(current: Schedule, today: LocalDate): Schedule =
        atRung(Ladder.advance(current.rung), today)

    fun reset(today: LocalDate): Schedule = atRung(Ladder.MIN_RUNG, today)

    fun snooze(current: Schedule, by: Snooze, today: LocalDate): Schedule =
        current.copy(nextDue = today.plusDays(by.days))

    /** Not archived, and not a TOPIC with an active SUBTOPIC. QUICK children never hide a parent. */
    fun isSchedulable(item: SchedItem, all: List<SchedItem>): Boolean {
        if (item.archived) return false
        if (item.kind != Kind.TOPIC) return true
        return all.none { it.parentId == item.id && it.kind == Kind.SUBTOPIC && !it.archived }
    }

    /** Schedulable and nextDue <= today, ordered by nextDue, then createdAt. Uncapped. */
    fun dueSet(all: List<SchedItem>, today: LocalDate): DueSet {
        val (quick, tree) = all
            .filter { !it.nextDue.isAfter(today) && isSchedulable(it, all) }
            .sortedWith(OLDEST_DUE_FIRST)
            .partition { it.kind == Kind.QUICK }
        return DueSet(tree = tree, quick = quick)
    }

    /** Every pending item in one flat list, oldest due first. Uncapped. */
    fun ledger(all: List<SchedItem>, today: LocalDate): List<SchedItem> {
        val due = dueSet(all, today)
        return (due.tree + due.quick).sortedWith(OLDEST_DUE_FIRST)
    }

    /** ASSUMPTION: a display cap of 5 rows, not a daily completion quota. */
    fun <T> cap(rows: List<T>, expanded: Boolean): Capped<T> =
        if (expanded) Capped(rows, emptyList())
        else Capped(rows.take(DAILY_CAP), rows.drop(DAILY_CAP))

    fun planned(all: List<SchedItem>, today: LocalDate): Int { // includes hidden rows
        val due = dueSet(all, today)
        return due.tree.size + due.quick.size
    }

    /** Topics whose first DONE or RESET row falls on `date`. */
    fun newStartedIds(reviews: List<ReviewFact>, date: LocalDate, zone: ZoneId): Set<String> =
        reviews.groupBy { it.topicId }
            .filterValues { rows -> localDate(rows.minOf { it.doneAt }, zone) == date }
            .keys

    fun localDate(instant: Instant, zone: ZoneId): LocalDate =
        instant.atZone(zone).toLocalDate()

    private fun atRung(rung: Int, today: LocalDate): Schedule =
        Schedule(rung, Ladder.nextDue(rung, today))
}
