package com.xledit.app.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.ProjectSortOrder
import com.xledit.app.domain.usecase.ImportFromGoogleLinkUseCase
import com.xledit.app.domain.usecase.ImportFromUriUseCase
import com.xledit.app.domain.usecase.ManageProjectUseCase
import com.xledit.app.domain.usecase.ObserveProjectsUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val projects: List<Project> = emptyList(),
    val searchQuery: String = "",
    val sortOrder: ProjectSortOrder = ProjectSortOrder.RECENT,
    val isImporting: Boolean = false,
    val importMessage: String = "Opening spreadsheet…",
    val error: AppError? = null
)

sealed interface HomeEvent {
    data class OpenWorkbook(val projectId: String) : HomeEvent
    data class ShowMessage(val text: String) : HomeEvent
}

class HomeViewModel(
    observeProjects: ObserveProjectsUseCase,
    private val importFromUri: ImportFromUriUseCase,
    private val importFromGoogleLink: ImportFromGoogleLinkUseCase,
    private val manageProject: ManageProjectUseCase,
    @Suppress("UNUSED_PARAMETER") private val dispatchers: com.xledit.app.core.dispatchers.AppDispatchers
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val sortOrder = MutableStateFlow(ProjectSortOrder.RECENT)
    private val isImporting = MutableStateFlow(false)
    private val importMessage = MutableStateFlow("Opening spreadsheet…")
    private val error = MutableStateFlow<AppError?>(null)

    private val _events = MutableSharedFlow<HomeEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<HomeEvent> = _events.asSharedFlow()

    private var importJob: Job? = null

    private val handler = CoroutineExceptionHandler { _, throwable ->
        isImporting.value = false
        error.value = AppError.Unexpected(
            throwable.message ?: "Unexpected error",
            throwable.stackTraceToString()
        )
    }

    private val filterParams = combine(searchQuery, sortOrder) { q, o -> q to o }
    private val importStatus = combine(isImporting, importMessage, error) { imp, msg, err ->
        Triple(imp, msg, err)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        observeProjects(),
        filterParams,
        importStatus
    ) { allProjects, (query, order), (importing, msg, err) ->
        val filtered = if (query.isBlank()) {
            allProjects
        } else {
            allProjects.filter { it.name.contains(query.trim(), ignoreCase = true) }
        }
        val sorted = when (order) {
            ProjectSortOrder.RECENT -> filtered.sortedWith(
                compareByDescending<Project> { it.pinned }.thenByDescending { it.lastOpenedAt }
            )
            ProjectSortOrder.NAME -> filtered.sortedWith(
                compareBy<Project> { it.name.lowercase() }
            )
            ProjectSortOrder.PINNED -> filtered.sortedWith(
                compareByDescending<Project> { it.pinned }.thenByDescending { it.lastOpenedAt }
            )
        }
        HomeUiState(
            projects = sorted,
            searchQuery = query,
            sortOrder = order,
            isImporting = importing,
            importMessage = msg,
            error = err
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), HomeUiState())

    fun setSearchQuery(q: String) {
        searchQuery.value = q
    }

    fun setSortOrder(order: ProjectSortOrder) {
        sortOrder.value = order
    }

    fun dismissError() {
        error.value = null
    }

    fun refreshSources() {
        viewModelScope.launch(handler) {
            manageProject.refreshAvailability()
        }
    }

    fun importLocalUri(uriString: String) {
        importJob?.cancel()
        importJob = viewModelScope.launch(handler) {
            error.value = null
            importMessage.value = "Reading spreadsheet…"
            isImporting.value = true
            try {
                when (val res = importFromUri(uriString)) {
                    is AppResult.Failure -> error.value = res.error
                    is AppResult.Success -> {
                        if (res.warnings.isNotEmpty()) {
                            _events.tryEmit(HomeEvent.ShowMessage(res.warnings.joinToString(" ")))
                        }
                        _events.tryEmit(HomeEvent.OpenWorkbook(res.data.first.id))
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isImporting.value = false
            }
        }
    }

    fun importGoogleLink(urlOrId: String) {
        importJob?.cancel()
        importJob = viewModelScope.launch(handler) {
            error.value = null
            importMessage.value = "Fetching Google Sheet…"
            isImporting.value = true
            try {
                when (val res = importFromGoogleLink(urlOrId)) {
                    is AppResult.Failure -> error.value = res.error
                    is AppResult.Success -> {
                        if (res.warnings.isNotEmpty()) {
                            _events.tryEmit(HomeEvent.ShowMessage(res.warnings.joinToString(" ")))
                        }
                        _events.tryEmit(HomeEvent.OpenWorkbook(res.data.first.id))
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isImporting.value = false
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
        isImporting.value = false
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch(handler) {
            when (val res = manageProject.rename(projectId, newName)) {
                is AppResult.Failure -> error.value = res.error
                is AppResult.Success -> Unit
            }
        }
    }

    fun togglePin(projectId: String) {
        viewModelScope.launch(handler) {
            manageProject.togglePin(projectId)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch(handler) {
            when (val res = manageProject.delete(projectId)) {
                is AppResult.Failure -> error.value = res.error
                is AppResult.Success -> _events.tryEmit(HomeEvent.ShowMessage("Removed from projects"))
            }
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch(handler) {
            when (val res = manageProject.duplicate(projectId)) {
                is AppResult.Failure -> error.value = res.error
                is AppResult.Success -> _events.tryEmit(HomeEvent.ShowMessage("Duplicated \"${res.data.name}\""))
            }
        }
    }
}
