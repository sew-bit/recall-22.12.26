package com.recall.app.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.DeleteResult
import com.recall.app.data.InvalidReason
import com.recall.app.data.Repository
import com.recall.app.data.SaveResult
import com.recall.app.data.SystemEntity
import com.recall.app.data.SystemCounts
import com.recall.app.data.TopicDraft
import com.recall.app.data.TopicEntity
import com.recall.app.scheduler.Kind
import com.recall.app.ui.Args
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryView { ROOT, SYSTEM, TOPIC, QUICK, ARCHIVED }

data class LibraryUiState(
    val view: LibraryView = LibraryView.ROOT,
    val query: String = "",
    val systems: List<SystemCounts> = emptyList(),
    val topics: List<TopicEntity> = emptyList(),
    val results: List<TopicEntity> = emptyList(), // archived rows get a badge
    val title: String? = null,
    val parentIds: Set<String> = emptySet(),      // SYSTEM view: topics with active subtopics
    val contextSystemId: String? = null           // SYSTEM and TOPIC views: add-button prefill
)

data class TopicFormState(
    val topicId: String? = null,
    val draft: TopicDraft = TopicDraft("", Kind.TOPIC, null, null, null),
    val systems: List<SystemEntity> = emptyList(),
    val parents: List<TopicEntity> = emptyList(),
    val error: InvalidReason? = null,
    val deleteBlocked: DeleteResult.Blocked? = null,
    val finished: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: Repository,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val view: LibraryView = savedState.get<String>(Args.VIEW)
        ?.let { name -> LibraryView.values().firstOrNull { it.name == name } }
        ?: LibraryView.ROOT

    /** System id in the SYSTEM view, parent topic id in the TOPIC view, otherwise null. */
    val contextId: String? = savedState.get<String>(Args.ID)

    val uiState: StateFlow<LibraryUiState> = content().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(view = view)
    )

    private val editId: String? = savedState.get<String>(Args.TOPIC_ID)
    private val formState = MutableStateFlow(TopicFormState(topicId = editId))
    val form: StateFlow<TopicFormState> = formState.asStateFlow()

    private var allTopics: List<TopicEntity> = emptyList()
    private var formLoaded = false
    private var saving = false

    init {
        // Only the Library route carries a view argument; without it this is the Add/Edit route.
        if (!savedState.contains(Args.VIEW)) loadForm()
    }

    fun setQuery(query: String) {
        savedState[KEY_QUERY] = query
    }

    fun updateDraft(draft: TopicDraft) {
        formState.update { state ->
            val next = normalise(state.draft, draft)
            state.copy(draft = next, parents = parentsFor(next), error = null)
        }
    }

    fun createSystemInline(name: String) {
        viewModelScope.launch {
            when (val result = repository.createSystem(name)) {
                is SaveResult.Saved -> updateDraft(formState.value.draft.copy(systemId = result.id))
                is SaveResult.Invalid -> formState.update { it.copy(error = result.reason) }
            }
        }
    }

    fun save() {
        if (!formLoaded || saving || formState.value.finished) return
        saving = true
        viewModelScope.launch {
            val draft = formState.value.draft
            val result = if (editId == null) {
                repository.createTopic(draft)
            } else {
                repository.updateTopic(editId, draft)
            }
            when (result) {
                is SaveResult.Saved -> formState.update { it.copy(finished = true) }
                is SaveResult.Invalid -> formState.update { it.copy(error = result.reason) }
            }
            saving = false
        }
    }

    fun deleteTopic() {
        val id = editId ?: return
        viewModelScope.launch {
            when (val result = repository.deleteTopic(id)) {
                is DeleteResult.Blocked -> formState.update { it.copy(deleteBlocked = result) }
                DeleteResult.Deleted, DeleteResult.NotFound ->
                    formState.update { it.copy(finished = true) }
            }
        }
    }

    fun deleteSystem(systemId: String) {
        viewModelScope.launch {
            val result = repository.deleteSystem(systemId)
            if (result is DeleteResult.Blocked) {
                formState.update { it.copy(deleteBlocked = result) }
            }
        }
    }

    fun clearDeleteBlocked() {
        formState.update { it.copy(deleteBlocked = null) }
    }

    private fun loadForm() {
        viewModelScope.launch {
            val existing = editId?.let { repository.getTopic(it) }
            if (editId != null && existing == null) {
                formState.update { it.copy(finished = true) }
                return@launch
            }
            val draft = if (existing != null) {
                TopicDraft(
                    existing.title, existing.kind,
                    existing.systemId, existing.parentId, existing.note
                )
            } else {
                val kindName = savedState.get<String>(Args.KIND)
                val parentId = savedState.get<String>(Args.PARENT_ID)
                TopicDraft(
                    title = "",
                    kind = Kind.values().firstOrNull { it.name == kindName } ?: Kind.TOPIC,
                    systemId = savedState.get<String>(Args.SYSTEM_ID)
                        ?: parentId?.let { repository.getTopic(it)?.systemId },
                    parentId = parentId,
                    note = null
                )
            }
            formState.update { it.copy(draft = draft) }
            formLoaded = true

            repository.observeSystems().flatMapLatest { systems ->
                observeAllTopics(systems).map { topics -> systems to topics }
            }.collect { (systems, topics) ->
                allTopics = topics
                formState.update { it.copy(systems = systems, parents = parentsFor(it.draft)) }
            }
        }
    }

    private fun observeAllTopics(systems: List<SystemEntity>): Flow<List<TopicEntity>> {
        if (systems.isEmpty()) return flowOf(emptyList<TopicEntity>())
        return combine(systems.map { repository.observeSystemTopics(it.id) }) { lists ->
            lists.toList().flatten()
        }
    }

    private fun parentsFor(draft: TopicDraft): List<TopicEntity> {
        if (draft.kind == Kind.TOPIC) return emptyList()
        return allTopics.filter { topic ->
            topic.id != editId &&
                (topic.archivedAt == null || topic.id == draft.parentId) &&
                (draft.systemId == null || topic.systemId == draft.systemId)
        }.sortedBy { it.title }
    }

    private fun normalise(old: TopicDraft, draft: TopicDraft): TopicDraft {
        var next = if (editId != null) draft.copy(kind = old.kind) else draft
        if (next.kind == Kind.TOPIC) return next.copy(parentId = null)
        val parent = allTopics.firstOrNull { it.id == next.parentId } ?: return next
        next = if (next.systemId != old.systemId && next.systemId != parent.systemId) {
            next.copy(parentId = null)
        } else if (next.kind == Kind.SUBTOPIC) {
            next.copy(systemId = parent.systemId)
        } else {
            next
        }
        return next
    }

    private fun content(): Flow<LibraryUiState> = when (view) {
        LibraryView.ROOT -> rootContent()
        LibraryView.SYSTEM -> systemContent()
        LibraryView.TOPIC -> topicContent()
        LibraryView.QUICK -> repository.observeQuick().map {
            LibraryUiState(view = view, topics = it, title = "Quick items")
        }
        LibraryView.ARCHIVED -> repository.observeArchived().map {
            LibraryUiState(view = view, topics = it, title = "Archived")
        }
    }

    private fun rootContent(): Flow<LibraryUiState> {
        val query = savedState.getStateFlow(KEY_QUERY, "")
        val results = query.flatMapLatest { text ->
            val trimmed = text.trim()
            if (trimmed.isEmpty()) flowOf(emptyList<TopicEntity>()) else repository.search(trimmed)
        }
        return combine(query, repository.observeSystemCounts(), results) { text, systems, found ->
            LibraryUiState(view = view, query = text, systems = systems, results = found)
        }
    }

    private fun systemContent(): Flow<LibraryUiState> {
        val systemId = contextId ?: return flowOf(LibraryUiState(view = view))
        val topicsWithParents = repository.observeSystemTopics(systemId).flatMapLatest { topics ->
            observeParentIds(topics).map { parentIds -> topics to parentIds }
        }
        return combine(repository.observeSystems(), topicsWithParents) { systems, (topics, parentIds) ->
            LibraryUiState(
                view = view,
                // An archived topic stays listed only while it has active subtopics.
                topics = topics.filter { it.archivedAt == null || it.id in parentIds },
                title = systems.firstOrNull { it.id == systemId }?.name,
                parentIds = parentIds,
                contextSystemId = systemId
            )
        }
    }

    private fun observeParentIds(topics: List<TopicEntity>): Flow<Set<String>> {
        // combine() over an empty list never emits, so handle that case separately.
        if (topics.isEmpty()) return flowOf(emptySet())
        val flags = topics.map { topic ->
            repository.observeChildren(topic.id).map { children ->
                topic.id to children.any { it.kind == Kind.SUBTOPIC }
            }
        }
        return combine(flags) { pairs ->
            pairs.filter { it.second }.map { it.first }.toSet()
        }
    }

    private fun topicContent(): Flow<LibraryUiState> {
        val parentId = contextId ?: return flowOf(LibraryUiState(view = view))
        return combine(
            repository.observeDetail(parentId),
            repository.observeChildren(parentId)
        ) { detail, children ->
            val parent = detail?.topic
            LibraryUiState(
                view = view,
                topics = children.filter { it.kind == Kind.SUBTOPIC },
                title = parent?.title,
                // Null for an archived parent: it cannot take new subtopics.
                contextSystemId = parent?.takeIf { it.archivedAt == null }?.systemId
            )
        }
    }

    companion object {
        private const val KEY_QUERY = "query"

        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { LibraryViewModel(repository, createSavedStateHandle()) }
        }
    }
}
