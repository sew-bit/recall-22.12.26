package com.recall.app.scheduler

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.runners.Enclosed
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private val TODAY: LocalDate = LocalDate.of(2026, 1, 10)

private fun item(
    id: String,
    kind: Kind = Kind.TOPIC,
    parentId: String? = null,
    rung: Int = 1,
    nextDue: LocalDate = TODAY,
    archived: Boolean = false,
    createdAt: Long = 0L
) = SchedItem(id, kind, parentId, rung, nextDue, archived, createdAt)

private fun ids(rows: List<SchedItem>) = rows.map { it.id }

@RunWith(Enclosed::class)
class SchedulerTest {

    /** (a) Full progression. */
    @RunWith(Parameterized::class)
    class Progression(
        private val from: Int,
        private val to: Int,
        private val days: Long
    ) {
        companion object {
            @JvmStatic
            @Parameterized.Parameters(name = "S{0} DONE -> S{1}, +{2}d")
            fun cases(): List<Array<Any>> = listOf(
                arrayOf<Any>(1, 2, 4L),
                arrayOf<Any>(2, 3, 9L),
                arrayOf<Any>(3, 4, 18L),
                arrayOf<Any>(4, 5, 35L),
                arrayOf<Any>(5, 5, 35L)
            )
        }

        @Test
        fun doneAdvancesAndSchedulesFromToday() {
            // The old due date is deliberately overdue: the new one counts from today.
            val result = Scheduler.done(Schedule(from, TODAY.minusDays(3)), TODAY)
            assertEquals(Schedule(to, TODAY.plusDays(days)), result)
        }
    }

    class LadderRules {
        @Test
        fun intervalsAreFixed() {
            assertEquals(listOf(1, 4, 9, 18, 35), Ladder.intervals)
        }

        @Test
        fun cumulativeReviewDaysMatchSpec() {
            var date = TODAY
            var schedule = Scheduler.create(date)
            val days = mutableListOf<Long>()
            repeat(6) {
                date = schedule.nextDue
                days += date.toEpochDay() - TODAY.toEpochDay()
                schedule = Scheduler.done(schedule, date)
            }
            assertEquals(listOf(1L, 5L, 14L, 32L, 67L, 102L), days)
        }

        @Test
        fun outOfRangeStageIsRejected() {
            assertThrows(IllegalArgumentException::class.java) { Ladder.intervalFor(0) }
            assertThrows(IllegalArgumentException::class.java) { Ladder.intervalFor(6) }
        }
    }

    /** (b) Create and RESET. */
    class CreateAndReset {
        @Test
        fun createStartsAtStage1DueTomorrow() {
            assertEquals(Schedule(1, TODAY.plusDays(1)), Scheduler.create(TODAY))
        }

        @Test
        fun resetReturnsToStage1DueTomorrow() {
            assertEquals(Schedule(1, TODAY.plusDays(1)), Scheduler.reset(TODAY))
        }
    }

    /** (c) Snooze. */
    class SnoozeRules {
        @Test
        fun snoozeMovesFromTodayAndKeepsStage() {
            for (rung in Ladder.MIN_RUNG..Ladder.MAX_RUNG) {
                val overdue = Schedule(rung, TODAY.minusDays(10))
                assertEquals(
                    Schedule(rung, TODAY.plusDays(1)),
                    Scheduler.snooze(overdue, Snooze.ONE_DAY, TODAY)
                )
                assertEquals(
                    Schedule(rung, TODAY.plusDays(3)),
                    Scheduler.snooze(overdue, Snooze.THREE_DAYS, TODAY)
                )
            }
        }
    }

    /** (d) Overdue cap of 5. */
    class Caps {
        private val overdue = (1..8).map { item("t$it", nextDue = TODAY.minusDays(9L - it)) }

        @Test
        fun collapsedShowsFiveMostOverdue() {
            val capped = Scheduler.cap(Scheduler.dueSet(overdue.reversed(), TODAY).tree, false)
            assertEquals(listOf("t1", "t2", "t3", "t4", "t5"), ids(capped.visible))
            assertEquals(listOf("t6", "t7", "t8"), ids(capped.hidden))
        }

        @Test
        fun expandedShowsAll() {
            val capped = Scheduler.cap(overdue, true)
            assertEquals(overdue, capped.visible)
            assertTrue(capped.hidden.isEmpty())
        }

        @Test
        fun fiveOrFewerHidesNothing() {
            assertTrue(Scheduler.cap(overdue.take(5), false).hidden.isEmpty())
            assertTrue(Scheduler.cap(emptyList<SchedItem>(), false).visible.isEmpty())
        }

        @Test
        fun sameDueDateOrdersByCreation() {
            val rows = listOf(item("late", createdAt = 2), item("early", createdAt = 1))
            assertEquals(listOf("early", "late"), ids(Scheduler.dueSet(rows, TODAY).tree))
        }
    }

    /** (e) Planned includes hidden rows. */
    class Planned {
        @Test
        fun countsEveryDueRowInBothSections() {
            val rows = (1..7).map { item("t$it") } +
                (1..4).map { item("s$it", Kind.SUBTOPIC, parentId = "p") } +
                (1..6).map { item("q$it", Kind.QUICK) } +
                item("future", nextDue = TODAY.plusDays(1))

            val due = Scheduler.dueSet(rows, TODAY)
            assertEquals(11, due.tree.size)
            assertEquals(6, due.quick.size)
            assertEquals(1, Scheduler.cap(due.quick, false).hidden.size)
            assertEquals(17, Scheduler.planned(rows, TODAY))
        }
    }

    /** (f) Archive hides from due. */
    class Archive {
        @Test
        fun archivedRowsOfEveryKindAreExcluded() {
            val rows = Kind.values().map { item(it.name, it, archived = true) }
            assertTrue(rows.none { Scheduler.isSchedulable(it, rows) })
            assertEquals(DueSet(emptyList(), emptyList()), Scheduler.dueSet(rows, TODAY))
            assertEquals(0, Scheduler.planned(rows, TODAY))
        }
    }

    /** (g) Parent hidden while it has active subtopics. */
    class ParentVisibility {
        private val parent = item("p", rung = 3, nextDue = TODAY.minusDays(2))
        private val first = item("a", Kind.SUBTOPIC, parentId = "p")
        private val second = item("b", Kind.SUBTOPIC, parentId = "p")

        @Test
        fun activeSubtopicHidesParent() {
            val rows = listOf(parent, first, second.copy(archived = true))
            assertFalse(Scheduler.isSchedulable(parent, rows))
            assertEquals(listOf("a"), ids(Scheduler.dueSet(rows, TODAY).tree))
        }

        @Test
        fun subtopicNotYetDueStillHidesParent() {
            val rows = listOf(parent, first.copy(nextDue = TODAY.plusDays(5)))
            assertTrue(Scheduler.dueSet(rows, TODAY).tree.isEmpty())
        }

        @Test
        fun parentResumesUnchangedWhenAllSubtopicsArchived() {
            val rows = listOf(parent, first.copy(archived = true), second.copy(archived = true))
            assertEquals(listOf(parent), Scheduler.dueSet(rows, TODAY).tree)
        }

        @Test
        fun parentResumesWhenSubtopicsDeleted() {
            assertEquals(listOf(parent), Scheduler.dueSet(listOf(parent), TODAY).tree)
        }

        @Test
        fun quickChildNeverHidesParent() {
            val quick = item("q", Kind.QUICK, parentId = "p")
            val due = Scheduler.dueSet(listOf(parent, quick), TODAY)
            assertEquals(listOf("p"), ids(due.tree))
            assertEquals(listOf("q"), ids(due.quick))
        }
    }

    /** (h) New-started first-row rule. */
    class NewStarted {
        private val zone: ZoneId = ZoneOffset.UTC
        private val today = Instant.parse("2026-01-10T09:00:00Z")
        private val yesterday = Instant.parse("2026-01-09T09:00:00Z")

        @Test
        fun onlyTopicsWhoseFirstRowIsOnDateCount() {
            val reviews = listOf(
                ReviewFact("doneFirst", ReviewAction.DONE, today),
                ReviewFact("resetFirst", ReviewAction.RESET, today),
                ReviewFact("resetFirst", ReviewAction.DONE, today.plusSeconds(60)),
                ReviewFact("older", ReviewAction.DONE, today),
                ReviewFact("older", ReviewAction.RESET, yesterday)
            )
            assertEquals(
                setOf("doneFirst", "resetFirst"),
                Scheduler.newStartedIds(reviews, TODAY, zone)
            )
        }

        @Test
        fun noReviewsMeansNothingStarted() {
            assertTrue(Scheduler.newStartedIds(emptyList(), TODAY, zone).isEmpty())
        }
    }

    /** (i) Day boundary via LocalDate. */
    class DayBoundary {
        private val addis: ZoneId = ZoneId.of("Africa/Addis_Ababa")
        private val beforeMidnight = Instant.parse("2026-01-09T20:59:59Z")
        private val midnight = Instant.parse("2026-01-09T21:00:00Z")

        @Test
        fun localDateFollowsZoneNotUtc() {
            assertEquals(TODAY.minusDays(1), Scheduler.localDate(beforeMidnight, addis))
            assertEquals(TODAY, Scheduler.localDate(midnight, addis))
            assertEquals(TODAY.minusDays(1), Scheduler.localDate(midnight, ZoneOffset.UTC))
        }

        @Test
        fun newStartedSplitsAtLocalMidnight() {
            val reviews = listOf(
                ReviewFact("before", ReviewAction.DONE, beforeMidnight),
                ReviewFact("after", ReviewAction.DONE, midnight)
            )
            assertEquals(setOf("after"), Scheduler.newStartedIds(reviews, TODAY, addis))
        }

        @Test
        fun itemBecomesDueOnItsDateNotBefore() {
            val rows = listOf(item("t"))
            assertEquals(0, Scheduler.planned(rows, TODAY.minusDays(1)))
            assertEquals(1, Scheduler.planned(rows, TODAY))
            assertEquals(1, Scheduler.planned(rows, TODAY.plusDays(1)))
        }

        @Test
        fun intervalsCrossMonthAndLeapDay() {
            assertEquals(LocalDate.of(2028, 2, 29), Ladder.nextDue(1, LocalDate.of(2028, 2, 28)))
            assertEquals(LocalDate.of(2027, 2, 4), Ladder.nextDue(5, LocalDate.of(2026, 12, 31)))
        }
    }
}
