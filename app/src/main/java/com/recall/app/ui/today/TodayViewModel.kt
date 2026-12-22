package com.recall.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.ActionResult
import com.recall.app.data.Repository
import com.recall.app.data.TodaySnapshot
import com.recall.app.data.TopicEntity
import com.recall.app.data.UndoToken
import com.recall.app.scheduler.Kind
import com.recall.app.scheduler.SchedItem
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Section { TREE, QUICK }

data class TodayRow(
    val id: String,
    val title: String,
    val kind: Kind,
    val isOverdue: Boolean,
    val isDone: Boolean
)

sealed interface TodayNode {
    data class ParentLabel(val id: String, val title: String) : TodayNode
    data class Item(val row: TodayRow, val depth: Int) : TodayNode
}

data class SystemGroup(val systemId: String, val name: String, val nodes: List<TodayNode>)

data class TodayUiState(
    val loading: Boolean = true,
    val dueToday: Int = 0,
    val overdue: Int = 0,
    val done: Int = 0,
    val tree: List<SystemGroup> = emptyList(),
    val quick: List<TodayRow> = emptyList(),
    val treeTotal: Int = 0,
    val quickTotal: Int = 0,
    val treeExpanded: Boolean = false,
    val quickExpanded: Boolean = false
)

data class PendingUndo(val token: UndoToken)

private const val UNDO_WINDOW_MS = 5000L

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val repository: Repository) : ViewModel() {

    private val date = MutableStateFlow(LocalDate.now())
    private val treeExpanded = MutableStateFlow(false)
    private val quickExpanded = MutableStateFlow(false)

    val uiState: StateFlow<TodayUiState> = combine(
        date.flatMapLatest { day -> repository.observeToday(day).map { day to it } },
        treeExpanded,
        quickExpanded
    ) { (day, snapshot), treeOpen, quickOpen ->
        assemble(day, snapshot, treeOpen, quickOpen)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TodayUiState())

    private val _pendingUndo = MutableStateFlow<PendingUndo?>(null)
    val pendingUndo: StateFlow<PendingUndo?> = _pendingUndo.asStateFlow()

    private var undoTimer: Job? = null

    fun refreshDay() {
        viewModelScope.launch {
            val today = LocalDate.now()
            repository.openDay(today)
            date.value = today
        }
    }

    fun markDone(id: String) = perform { repository.markDone(id) }

    fun snooze(id: String, by: Snooze) = perform { repository.snooze(id, by) }

    fun resetToStage1(id: String) = perform { repository.reset(id) }

    fun archive(id: String) = perform { repository.archive(id) }

    fun undo() {
        val token = _pendingUndo.value?.token ?: return
        undoTimer?.cancel()
        _pendingUndo.value = null
        viewModelScope.launch { repository.undo(token) }
    }

    fun toggleExpanded(section: Section) {
        when (section) {
            Section.TREE -> treeExpanded.update { !it }
            Section.QUICK -> quickExpanded.update { !it }
        }
    }

    private fun perform(action: suspend () -> ActionResult) {
        viewModelScope.launch {
            val result = action()
            if (result is ActionResult.Success) {
                undoTimer?.cancel()
                _pendingUndo.value = PendingUndo(result.undo)
                undoTimer = viewModelScope.launch {
                    delay(UNDO_WINDOW_MS)
                    _pendingUndo.value = null
                }
            }
        }
    }

    private fun assemble(
        today: LocalDate,
        snapshot: TodaySnapshot,
        treeOpen: Boolean,
        quickOpen: Boolean
    ): TodayUiState {
        val byId = snapshot.topics.associateBy { it.id }
        val due = Scheduler.dueSet(snapshot.topics.map { it.toSchedItem() }, today)
        val pending = due.tree + due.quick
        val pendingIds = pending.mapTo(HashSet()) { it.id }

        fun pendingRow(item: SchedItem): TodayRow {
            val topic = byId.getValue(item.id)
            return TodayRow(topic.id, topic.title, topic.kind, item.nextDue < today, false)
        }

        val doneRows = snapshot.doneTodayIds
            .distinct()
            .filterNot { it in pendingIds }
            .mapNotNull { byId[it] }
            .filter { it.archivedAt == null }
            .map { TodayRow(it.id, it.title, it.kind, isOverdue = false, isDone = true) }

        val allTree = due.tree.map(::pendingRow) + doneRows.filter { it.kind != Kind.QUICK }
        val allQuick = due.quick.map(::pendingRow) + doneRows.filter { it.kind == Kind.QUICK }

        val rowsBySystem = Scheduler.cap(allTree, treeOpen).visible
            .groupBy { byId.getValue(it.id).systemId }

        val groups = snapshot.systems.sortedBy { it.sortOrder }.mapNotNull { system ->
            val rows = rowsBySystem[system.id] ?: return@mapNotNull null
            val (done, open) = rows.partition { it.isDone }
            SystemGroup(system.id, system.name, toNodes(open, byId) + toNodes(done, byId))
        }

        return TodayUiState(
            loading = false,
            dueToday = pending.count { it.nextDue == today },
            overdue = pending.count { it.nextDue < today },
            done = doneRows.size,
            tree = groups,
            quick = Scheduler.cap(allQuick, quickOpen).visible,
            treeTotal = allTree.size,
            quickTotal = allQuick.size,
            treeExpanded = treeOpen,
            quickExpanded = quickOpen
        )
    }

    /** Keeps sibling subtopics together under one parent label, in first-due order. */
    private fun toNodes(rows: List<TodayRow>, byId: Map<String, TopicEntity>): List<TodayNode> =
        rows.groupBy { row ->
            if (row.kind == Kind.SUBTOPIC) byId.getValue(row.id).parentId ?: row.id else row.id
        }.flatMap { (key, members) ->
            if (members.first().kind != Kind.SUBTOPIC) {
                members.map { TodayNode.Item(it, depth = 0) }
            } else {
                val label = byId[key]?.let { TodayNode.ParentLabel(it.id, it.title) }
                listOfNotNull(label) + members.map { TodayNode.Item(it, depth = 1) }
            }
        }

    private fun TopicEntity.toSchedItem() = SchedItem(
        id = id,
        kind = kind,
        parentId = parentId,
        rung = rung,
        nextDue = LocalDate.parse(nextDue),
        archived = archivedAt != null,
        createdAt = createdAt
    )

    companion object {
        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { TodayViewModel(repository) }
        }
    }
}
