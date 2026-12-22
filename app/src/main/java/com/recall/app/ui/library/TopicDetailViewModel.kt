package com.recall.app.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.ActionResult
import com.recall.app.data.DeleteResult
import com.recall.app.data.Repository
import com.recall.app.data.TopicDetail
import com.recall.app.data.TopicEntity
import com.recall.app.scheduler.Kind
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.Args
import com.recall.app.ui.today.PendingUndo
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryRow(val date: LocalDate, val stage: Int?, val action: ReviewAction)

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data object Gone : DetailUiState
    data class Content(
        val id: String,
        val title: String,
        val path: List<String>,
        val stage: Int,
        val nextInDays: Int,
        val repetitions: Int,
        val note: String?,
        val linkedQuick: List<TopicEntity>,
        val history: List<HistoryRow>,
        val historyTotal: Int,
        val archived: Boolean,
        val canReview: Boolean,
        val canAddSubtopic: Boolean,
        val deleteBlocked: DeleteResult.Blocked?
    ) : DetailUiState
}

class TopicDetailViewModel(
    private val repository: Repository,
    savedState: SavedStateHandle
) : ViewModel() {

    private val topicId: String = savedState.get<String>(Args.TOPIC_ID).orEmpty()
    private val today = MutableStateFlow(LocalDate.now())
    private val deleteBlocked = MutableStateFlow<DeleteResult.Blocked?>(null)

    val uiState: StateFlow<DetailUiState> = combine(
        repository.observeDetail(topicId),
        today,
        deleteBlocked
    ) { detail, date, blocked ->
        detail?.toContent(date, blocked) ?: DetailUiState.Gone
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState.Loading)

    private val undoState = MutableStateFlow<PendingUndo?>(null)
    val pendingUndo: StateFlow<PendingUndo?> = undoState.asStateFlow()
    private var undoTimer: Job? = null

    /** Call on every resume so "next in Nd" follows the calendar day. */
    fun refreshDay() {
        val date = LocalDate.now()
        today.value = date
        viewModelScope.launch { repository.openDay(date) }
    }

    fun markDone() = act { repository.markDone(topicId) }

    fun snooze(by: Snooze) = act { repository.snooze(topicId, by) }

    fun resetToStage1() = act { repository.reset(topicId) }

    fun archive() = act { repository.archive(topicId) }

    fun unarchive() {
        clearUndo()
        viewModelScope.launch { repository.unarchive(topicId) }
    }

    fun delete() {
        viewModelScope.launch {
            val result = repository.deleteTopic(topicId)
            if (result is DeleteResult.Blocked) deleteBlocked.value = result
        }
    }

    fun clearDeleteBlocked() {
        deleteBlocked.value = null
    }

    fun undo() {
        val pending = undoState.value ?: return
        clearUndo()
        viewModelScope.launch { repository.undo(pending.token) }
    }

    private fun act(action: suspend () -> ActionResult) {
        viewModelScope.launch {
            val result = action()
            if (result is ActionResult.Success) {
                undoTimer?.cancel()
                undoState.value = PendingUndo(result.undo)
                undoTimer = viewModelScope.launch {
                    delay(UNDO_MILLIS)
                    undoState.value = null
                }
            }
        }
    }

    private fun clearUndo() {
        undoTimer?.cancel()
        undoState.value = null
    }

    private fun TopicDetail.toContent(
        date: LocalDate,
        blocked: DeleteResult.Blocked?
    ): DetailUiState.Content {
        val nextInDays = ChronoUnit.DAYS.between(date, LocalDate.parse(topic.nextDue)).toInt()
        val archived = topic.archivedAt != null
        val zone = ZoneId.systemDefault()
        return DetailUiState.Content(
            id = topic.id,
            title = topic.title,
            path = listOfNotNull(systemName, parentTitle),
            stage = topic.rung,
            nextInDays = nextInDays,
            repetitions = repetitions,
            note = topic.note,
            linkedQuick = linkedQuick,
            history = recent.map {
                HistoryRow(
                    date = Instant.ofEpochMilli(it.doneAt).atZone(zone).toLocalDate(),
                    stage = it.fromRung,
                    action = it.action
                )
            },
            historyTotal = totalReviews,
            archived = archived,
            canReview = !archived && schedulable && nextInDays <= 0,
            canAddSubtopic = !archived && topic.kind == Kind.TOPIC,
            deleteBlocked = blocked
        )
    }

    companion object {
        private const val UNDO_MILLIS = 5_000L

        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { TopicDetailViewModel(repository, createSavedStateHandle()) }
        }
    }
}
