package com.xledit.app.data.repository

import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.data.storage.ProjectStore
import com.xledit.app.data.storage.SafAccess
import com.xledit.app.data.storage.WorkingCopyStore
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.SourceRef
import com.xledit.app.domain.repository.ProjectRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class ProjectRepositoryImpl(
    private val projectStore: ProjectStore,
    private val workingCopyStore: WorkingCopyStore,
    private val safAccess: SafAccess,
    private val dispatchers: AppDispatchers
) : ProjectRepository {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val _projects = MutableStateFlow<List<Project>>(emptyList())

    init {
        scope.launch {
            _projects.value = projectStore.loadAll()
            refreshSourceAvailability()
        }
    }

    override fun observeProjects(): Flow<List<Project>> = _projects.asStateFlow()

    override suspend fun getProject(projectId: String): Project? = withContext(dispatchers.io) {
        val cached = _projects.value.firstOrNull { it.id == projectId }
        if (cached != null) return@withContext cached
        val loaded = projectStore.loadAll()
        _projects.value = loaded
        loaded.firstOrNull { it.id == projectId }
    }

    override suspend fun upsertProject(project: Project): AppResult<Unit> = withContext(dispatchers.io) {
        val res = projectStore.update { list ->
            val idx = list.indexOfFirst { it.id == project.id }
            if (idx >= 0) {
                list.toMutableList().apply { this[idx] = project }
            } else {
                list + project
            }
        }
        when (res) {
            is AppResult.Failure -> res
            is AppResult.Success -> {
                _projects.value = res.data
                AppResult.Success(Unit)
            }
        }
    }

    override suspend fun updateProject(
        projectId: String,
        transform: (Project) -> Project
    ): AppResult<Project> = withContext(dispatchers.io) {
        var updated: Project? = null
        val res = projectStore.update { list ->
            val idx = list.indexOfFirst { it.id == projectId }
            if (idx < 0) return@update list
            val next = transform(list[idx])
            updated = next
            list.toMutableList().apply { this[idx] = next }
        }
        when (res) {
            is AppResult.Failure -> res
            is AppResult.Success -> {
                _projects.value = res.data
                val p = updated
                if (p != null) AppResult.Success(p)
                else AppResult.Failure(AppError.NotFound("Project not found."))
            }
        }
    }

    override suspend fun deleteProject(projectId: String): AppResult<Unit> = withContext(dispatchers.io) {
        val res = projectStore.update { list -> list.filterNot { it.id == projectId } }
        when (res) {
            is AppResult.Failure -> res
            is AppResult.Success -> {
                _projects.value = res.data
                projectStore.deleteWorkingDirectory(projectId)
                AppResult.Success(Unit)
            }
        }
    }

    override suspend fun duplicateProject(projectId: String): AppResult<Project> = withContext(dispatchers.io) {
        val original = getProject(projectId)
            ?: return@withContext AppResult.Failure(AppError.NotFound("Project not found."))
        val newId = UUID.randomUUID().toString()
        val copyWc = workingCopyStore.duplicate(original.id, newId)
        if (copyWc is AppResult.Failure) return@withContext copyWc

        val copyProject = original.copy(
            id = newId,
            name = "${original.name} (copy)",
            source = SourceRef.None,
            workingFileName = "working.json.gz",
            lastOpenedAt = System.currentTimeMillis(),
            pinned = false,
            workingRevision = 1L,
            savedRevision = 0L,
            sourceUnavailable = false
        )
        return@withContext when (val res = upsertProject(copyProject)) {
            is AppResult.Failure -> res
            is AppResult.Success -> AppResult.Success(copyProject)
        }
    }

    override suspend fun refreshSourceAvailability() {
        withContext(dispatchers.io) {
            val current = projectStore.loadAll()
            var changed = false
            val updated = current.map { proj ->
                val unavailable = when (val src = proj.source) {
                    is SourceRef.LocalUri -> !safAccess.isUriAccessible(src.uriString)
                    else -> false
                }
                if (unavailable != proj.sourceUnavailable) {
                    changed = true
                    proj.copy(sourceUnavailable = unavailable)
                } else proj
            }
            if (changed) {
                projectStore.saveAll(updated)
                _projects.value = updated
            } else {
                _projects.value = current
            }
        }
    }
}
