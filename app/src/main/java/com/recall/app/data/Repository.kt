package com.recall.app.data

import androidx.room.withTransaction
import com.recall.app.scheduler.Kind
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.SchedItem
import com.recall.app.scheduler.Schedule
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class TopicDraft(
    val title: String,
    val kind: Kind,
    val systemId: String?,
    val parentId: String?,
    val note: String?
)

sealed interface SaveResult {
    data class Saved(val id: String) : SaveResult
    data class Invalid(val reason: InvalidReason) : SaveResult
}

enum class InvalidReason {
    BLANK_TITLE, BLANK_NAME, DUPLICATE_NAME, SYSTEM_REQUIRED,
    PARENT_REQUIRED, BAD_PARENT, KIND_CHANGED
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult
    data class Blocked(val activeRefs: Int, val archivedRefs: Int) : DeleteResult
    data object NotFound : DeleteResult
}

sealed interface UndoToken {
    val topicId: String

    data class Done(
        override val topicId: String,
        val reviewId: String,
        val before: Schedule,
        val after: Schedule
    ) : UndoToken

    data class Reset(
        override val topicId: String,
        val reviewId: String,
        val before: Schedule,
        val after: Schedule
    ) : UndoToken

    data class Snoozed(
        override val topicId: String,
        val before: Schedule,
        val after: Schedule
    ) : UndoToken

    data class Archived(override val topicId: String, val archivedAt: Long) : UndoToken
}

sealed interface ActionResult {
    data class Success(val undo: UndoToken) : ActionResult
    data object NotEligible : ActionResult
    data object NotFound : ActionResult
}

enum class UndoResult { RESTORED, STALE }

enum class ThemeMode { LIGHT, DARK, AMOLED }

data class TodaySnapshot(
    val systems: List<SystemEntity>,
    val topics: List<TopicEntity>,
    val doneTodayIds: List<String>
)

data class TopicDetail(
    val topic: TopicEntity,
    val systemName: String?,
    val parentTitle: String?,
    val linkedQuick: List<TopicEntity>,
    val recent: List<ReviewEntity>,
    val totalReviews: Int,
    val repetitions: Int,
    val schedulable: Boolean
)

data class DigestCounts(val dueToday: Int, val overdue: Int)

data class ExportSnapshot(
    val systems: List<SystemEntity>,
    val topics: List<TopicEntity>,
    val reviews: List<ReviewEntity>,
    val dailyStats: List<DailyStatEntity>,
    val settings: List<SettingEntity>
)

enum class StatsRange { TODAY, WEEK, MONTH }

data class DayValue(val date: LocalDate, val done: Int)

data class WeekValue(val weekStart: LocalDate, val done: Int)

data class SystemCompletion(val systemName: String, val done: Int, val planned: Int)

data class ForecastDay(val date: LocalDate, val topicsAndSubtopics: Int, val quick: Int) {
    val total: Int get() = topicsAndSubtopics + quick
    val breakdown: String get() = "T+S $topicsAndSubtopics / Q $quick"
}

data class StatsData(
    val planned: Int,
    val done: Int,
    val onTimePercent: Int?,
    val avgLatenessDays: Double?,
    val overdueNow: Int,
    val newStarted: Int,
    val stageCounts: List<Int>,
    val perSystem: List<SystemCompletion>,
    val heatmap: List<DayValue>,
    val forecast: List<ForecastDay>,
    val coverage30dPercent: Int?,
    val trend: List<WeekValue>,
    val resetRatePercent: List<Int?>
)

/** Sole database writer (apart from the creation-time seed in AppDatabase). */
class Repository(
    private val db: AppDatabase,
    private val clock: () -> Clock = { Clock.systemDefaultZone() }
) {
    private val systems = db.systemDao()
    private val topics = db.topicDao()
    private val reviews = db.reviewDao()
    private val dailyStats = db.dailyStatDao()
    private val settings = db.settingDao()

    // Reads

    fun observeToday(date: LocalDate): Flow<TodaySnapshot> {
        val zone = clock().zone
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return combine(
            systems.observeAll(),
            topics.observeAll(),
            reviews.observeDoneTopicIds(from, until)
        ) { allSystems, allTopics, doneIds ->
            TodaySnapshot(allSystems, allTopics, doneIds.distinct())
        }.distinctUntilChanged()
    }

    fun observeSystems(): Flow<List<SystemEntity>> = systems.observeAll()

    fun observeSystemCounts(): Flow<List<SystemCounts>> = systems.observeCounts()

    fun observeSystemTopics(systemId: String): Flow<List<TopicEntity>> =
        topics.observeSystemTopics(systemId)

    fun observeChildren(parentId: String): Flow<List<TopicEntity>> =
        topics.observeChildren(parentId)

    fun observeQuick(): Flow<List<TopicEntity>> = topics.observeQuick()

    fun observeArchived(): Flow<List<TopicEntity>> = topics.observeArchived()

    fun search(query: String): Flow<List<TopicEntity>> = topics.search(query.trim())

    fun observeDetail(topicId: String): Flow<TopicDetail?> =
        combine(
            systems.observeAll(),
            topics.observeAll(),
            reviews.observeRecent(topicId),
            reviews.observeTotal(topicId),
            reviews.observeRepetitions(topicId)
        ) { allSystems, allTopics, recent, total, repetitions ->
            allTopics.firstOrNull { it.id == topicId }?.let { topic ->
                TopicDetail(
                    topic = topic,
                    systemName = allSystems.firstOrNull { it.id == topic.systemId }?.name,
                    parentTitle = allTopics.firstOrNull { it.id == topic.parentId }?.title,
                    linkedQuick = allTopics
                        .filter { it.parentId == topicId && it.kind == Kind.QUICK && it.archivedAt == null }
                        .sortedBy { it.title },
                    recent = recent,
                    totalReviews = total,
                    repetitions = repetitions,
                    schedulable = Scheduler.isSchedulable(
                        topic.toSchedItem(),
                        allTopics.map { it.toSchedItem() }
                    )
                )
            }
        }.distinctUntilChanged()

    /** "Today" is read from the clock on each emission; resubscribe when the date changes. */
    fun observeStats(range: StatsRange): Flow<StatsData> =
        combine(
            systems.observeAll(),
            topics.observeAll(),
            reviews.observeAll(),
            dailyStats.observeRange("0000-01-01", "9999-12-31")
        ) { allSystems, allTopics, allReviews, days ->
            val now = clock()
            StatsCalculator.compute(
                range, LocalDate.now(now), now.zone, allSystems, allTopics, allReviews, days
            )
        }.distinctUntilChanged()

    fun observeTheme(): Flow<ThemeMode> =
        settings.observe(KEY_THEME)
            .map { stored -> ThemeMode.values().firstOrNull { it.name == stored } ?: ThemeMode.DARK }
            .distinctUntilChanged()

    suspend fun getTopic(id: String): TopicEntity? = topics.getById(id)

    // Writes

    suspend fun setTheme(mode: ThemeMode) {
        db.withTransaction { settings.put(SettingEntity(KEY_THEME, mode.name)) }
    }

    suspend fun createSystem(name: String): SaveResult = db.withTransaction {
        val clean = name.trim()
        when {
            clean.isEmpty() -> SaveResult.Invalid(InvalidReason.BLANK_NAME)
            systems.findByName(clean) != null -> SaveResult.Invalid(InvalidReason.DUPLICATE_NAME)
            else -> {
                val id = newId()
                systems.insert(SystemEntity(id, clean, systems.maxSortOrder() + 1))
                SaveResult.Saved(id)
            }
        }
    }

    suspend fun deleteSystem(id: String): DeleteResult = db.withTransaction {
        val refs = topics.countBySystem(id)
        when {
            refs.active + refs.archived > 0 -> DeleteResult.Blocked(refs.active, refs.archived)
            systems.deleteById(id) == 0 -> DeleteResult.NotFound
            else -> DeleteResult.Deleted
        }
    }

    suspend fun createTopic(draft: TopicDraft): SaveResult = db.withTransaction {
        ensureDay(today())
        when (val checked = validate(draft, currentParentId = null)) {
            is Checked.Bad -> SaveResult.Invalid(checked.reason)
            is Checked.Ok -> {
                val now = clock()
                val schedule = Scheduler.create(LocalDate.now(now))
                val id = newId()
                topics.insert(
                    TopicEntity(
                        id = id,
                        kind = checked.draft.kind,
                        title = checked.draft.title,
                        systemId = checked.draft.systemId,
                        parentId = checked.draft.parentId,
                        note = checked.draft.note,
                        rung = schedule.rung,
                        nextDue = schedule.nextDue.toString(),
                        archivedAt = null,
                        createdAt = now.millis()
                    )
                )
                SaveResult.Saved(id)
            }
        }
    }

    /** Throws IllegalStateException if [id] does not exist: SaveResult has no NotFound case. */
    suspend fun updateTopic(id: String, draft: TopicDraft): SaveResult = db.withTransaction {
        ensureDay(today())
        val existing = checkNotNull(topics.getById(id)) { "No topic with id $id" }
        if (draft.kind != existing.kind) {
            SaveResult.Invalid(InvalidReason.KIND_CHANGED)
        } else {
            when (val checked = validate(draft, currentParentId = existing.parentId)) {
                is Checked.Bad -> SaveResult.Invalid(checked.reason)
                is Checked.Ok -> {
                    val clean = checked.draft
                    topics.update(
                        existing.copy(
                            title = clean.title,
                            systemId = clean.systemId,
                            parentId = clean.parentId,
                            note = clean.note
                        )
                    )
                    if (existing.kind == Kind.TOPIC) {
                        clean.systemId?.let { topics.moveSubtopics(id, it) }
                    }
                    SaveResult.Saved(id)
                }
            }
        }
    }

    suspend fun deleteTopic(id: String): DeleteResult = db.withTransaction {
        val today = today()
        ensureDay(today)
        val refs = topics.countByParent(id)
        when {
            refs.active + refs.archived > 0 -> DeleteResult.Blocked(refs.active, refs.archived)
            topics.deleteById(id) == 0 -> DeleteResult.NotFound
            else -> {
                reconcile(today)
                DeleteResult.Deleted
            }
        }
    }

    suspend fun markDone(id: String): ActionResult = db.withTransaction {
        val now = clock()
        val today = LocalDate.now(now)
        ensureDay(today)
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (!isEligible(topic, today)) return@withTransaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = Scheduler.done(before, today)
        val reviewId = recordReview(topic, ReviewAction.DONE, now.millis())
        save(id, after)
        reconcile(today)
        ActionResult.Success(UndoToken.Done(id, reviewId, before, after))
    }

    suspend fun reset(id: String): ActionResult = db.withTransaction {
        val now = clock()
        val today = LocalDate.now(now)
        ensureDay(today)
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (topic.archivedAt != null) return@withTransaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = Scheduler.reset(today)
        val reviewId = recordReview(topic, ReviewAction.RESET, now.millis())
        save(id, after)
        reconcile(today)
        ActionResult.Success(UndoToken.Reset(id, reviewId, before, after))
    }

    suspend fun snooze(id: String, by: Snooze): ActionResult = db.withTransaction {
        val today = today()
        ensureDay(today)
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (!isEligible(topic, today)) return@withTransaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = Scheduler.snooze(before, by, today)
        save(id, after)
        ActionResult.Success(UndoToken.Snoozed(id, before, after))
    }

    suspend fun archive(id: String): ActionResult = db.withTransaction {
        ensureDay(today())
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (topic.archivedAt != null) return@withTransaction ActionResult.NotEligible

        val archivedAt = clock().millis()
        topics.setArchivedAt(id, archivedAt)
        ActionResult.Success(UndoToken.Archived(id, archivedAt))
    }

    suspend fun unarchive(id: String) {
        db.withTransaction {
            ensureDay(today())
            topics.setArchivedAt(id, null)
        }
    }

    /** The 5 s window is owned by the ViewModel; this only rejects stale tokens. */
    suspend fun undo(token: UndoToken): UndoResult = db.withTransaction {
        val today = today()
        ensureDay(today)
        val topic = topics.getById(token.topicId) ?: return@withTransaction UndoResult.STALE
        val result = when (token) {
            is UndoToken.Done ->
                undoReview(topic, token.reviewId, token.before, token.after)
            is UndoToken.Reset ->
                undoReview(topic, token.reviewId, token.before, token.after)
            is UndoToken.Snoozed ->
                if (topic.schedule() != token.after) {
                    UndoResult.STALE
                } else {
                    save(topic.id, token.before)
                    UndoResult.RESTORED
                }
            is UndoToken.Archived ->
                if (topic.archivedAt != token.archivedAt) {
                    UndoResult.STALE
                } else {
                    topics.setArchivedAt(topic.id, null)
                    UndoResult.RESTORED
                }
        }
        if (result == UndoResult.RESTORED) reconcile(today)
        result
    }

    /** Call on every resume. Creates today's daily_stats row and refreshes its counts. */
    suspend fun openDay(today: LocalDate) {
        db.withTransaction {
            ensureDay(today)
            reconcile(today)
        }
    }

    // Helpers. Call only inside a transaction.

    private fun today(): LocalDate = LocalDate.now(clock())

    /** On a new day, closes the previous row and creates today's, before anything changes. */
    private suspend fun ensureDay(today: LocalDate) {
        if (dailyStats.get(today.toString()) != null) return
        val items = topics.getAll().map { it.toSchedItem() }

        dailyStats.latestBefore(today.toString())?.let { previous ->
            val leftOver = Scheduler.planned(items, LocalDate.parse(previous.date))
            dailyStats.upsert(previous.copy(overdueEnd = leftOver))
        }

        val due = Scheduler.dueSet(items, today)
        val pending = due.tree + due.quick
        val done = doneCount(today)
        dailyStats.upsert(
            DailyStatEntity(
                date = today.toString(),
                planned = done + pending.size,
                done = done,
                overdueEnd = pending.count { it.nextDue < today },
                newStarted = newStartedCount(today)
            )
        )
    }

    /** Recomputes today's row from the review log, so undo cannot leave counts behind. */
    private suspend fun reconcile(today: LocalDate) {
        val row = dailyStats.get(today.toString()) ?: return
        val done = doneCount(today)
        val due = Scheduler.planned(topics.getAll().map { it.toSchedItem() }, today)
        dailyStats.upsert(
            row.copy(
                done = done,
                newStarted = newStartedCount(today),
                planned = maxOf(row.planned, done + due)
            )
        )
    }

    private suspend fun doneCount(date: LocalDate): Int {
        val zone = clock().zone
        return reviews.countDone(
            date.atStartOfDay(zone).toInstant().toEpochMilli(),
            date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    private suspend fun newStartedCount(date: LocalDate): Int {
        val zone = clock().zone
        return reviews.firstReviews().count {
            Scheduler.localDate(Instant.ofEpochMilli(it.firstAt), zone) == date
        }
    }

    private sealed interface Checked {
        data class Ok(val draft: TopicDraft) : Checked
        data class Bad(val reason: InvalidReason) : Checked
    }

    /**
     * Normalises and validates a draft. An unchanged parent is accepted even if it
     * has since been archived, so that its children remain editable.
     */
    private suspend fun validate(draft: TopicDraft, currentParentId: String?): Checked {
        val title = draft.title.trim()
        if (title.isEmpty()) return Checked.Bad(InvalidReason.BLANK_TITLE)

        val parent = draft.parentId?.let { parentId ->
            val found = topics.getById(parentId)
            if (found == null || found.kind != Kind.TOPIC ||
                (found.archivedAt != null && parentId != currentParentId)
            ) {
                return Checked.Bad(InvalidReason.BAD_PARENT)
            }
            found
        }

        val systemId = when (draft.kind) {
            Kind.TOPIC -> {
                if (parent != null) return Checked.Bad(InvalidReason.BAD_PARENT)
                draft.systemId ?: return Checked.Bad(InvalidReason.SYSTEM_REQUIRED)
            }
            Kind.SUBTOPIC -> {
                if (parent == null) return Checked.Bad(InvalidReason.PARENT_REQUIRED)
                parent.systemId ?: return Checked.Bad(InvalidReason.SYSTEM_REQUIRED)
            }
            Kind.QUICK -> draft.systemId
        }
        if (systemId != null && systems.getAll().none { it.id == systemId }) {
            return Checked.Bad(InvalidReason.SYSTEM_REQUIRED)
        }

        val note = draft.note?.replace(LINE_BREAKS, " ")?.trim()?.takeIf { it.isNotEmpty() }
        return Checked.Ok(draft.copy(title = title, systemId = systemId, note = note))
    }

    private suspend fun isEligible(topic: TopicEntity, today: LocalDate): Boolean {
        val item = topic.toSchedItem()
        val all = topics.getAll().map { it.toSchedItem() }
        return Scheduler.isSchedulable(item, all) && !item.nextDue.isAfter(today)
    }

    private suspend fun recordReview(topic: TopicEntity, action: ReviewAction, at: Long): String {
        val reviewId = newId()
        reviews.insert(
            ReviewEntity(
                id = reviewId,
                topicId = topic.id,
                action = action,
                fromRung = topic.rung,
                dueDate = topic.nextDue,
                doneAt = at
            )
        )
        return reviewId
    }

    private suspend fun undoReview(
        topic: TopicEntity,
        reviewId: String,
        before: Schedule,
        after: Schedule
    ): UndoResult {
        if (topic.schedule() != after || !reviews.exists(reviewId)) return UndoResult.STALE
        reviews.deleteById(reviewId)
        save(topic.id, before)
        return UndoResult.RESTORED
    }

    private suspend fun save(id: String, schedule: Schedule) {
        topics.updateSchedule(id, schedule.rung, schedule.nextDue.toString())
    }

    private fun TopicEntity.schedule() = Schedule(rung, LocalDate.parse(nextDue))

    private fun TopicEntity.toSchedItem() = SchedItem(
        id = id,
        kind = kind,
        parentId = parentId,
        rung = rung,
        nextDue = LocalDate.parse(nextDue),
        archived = archivedAt != null,
        createdAt = createdAt
    )

    private fun newId(): String = UUID.randomUUID().toString()

    private companion object {
        const val KEY_THEME = "theme"
        val LINE_BREAKS = Regex("[\\r\\n]+")
    }
}
