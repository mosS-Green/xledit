package com.xledit.app.domain.repository

import com.xledit.app.core.result.AppResult
import com.xledit.app.domain.model.AppSettings
import com.xledit.app.domain.model.ExportOptions
import com.xledit.app.domain.model.GoogleUploadResult
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.model.WorkingCopy
import kotlinx.coroutines.flow.Flow

interface ProjectRepository {
    fun observeProjects(): Flow<List<Project>>
    suspend fun getProject(projectId: String): Project?
    suspend fun upsertProject(project: Project): AppResult<Unit>
    suspend fun updateProject(projectId: String, transform: (Project) -> Project): AppResult<Project>
    suspend fun deleteProject(projectId: String): AppResult<Unit>
    suspend fun duplicateProject(projectId: String): AppResult<Project>
    suspend fun refreshSourceAvailability()
}

interface WorkbookRepository {
    suspend fun loadWorkingCopy(project: Project): AppResult<WorkingCopy>
    suspend fun saveWorkingCopy(projectId: String, workbook: Workbook, revision: Long): AppResult<Unit>
    fun saveWorkingCopySync(projectId: String, workbook: Workbook, revision: Long)
    suspend fun importFromUri(uriString: String, suggestedName: String? = null): AppResult<Pair<Project, Workbook>>
    suspend fun saveToOriginalSource(project: Project, workbook: Workbook): AppResult<Project>
    suspend fun replaceFromWorkbook(projectId: String, workbook: Workbook): AppResult<Project>
}

interface ExportRepository {
    suspend fun exportToUri(
        project: Project,
        workbook: Workbook,
        options: ExportOptions,
        destinationUriString: String
    ): AppResult<Unit>

    suspend fun exportToShareCache(
        project: Project,
        workbook: Workbook,
        options: ExportOptions
    ): AppResult<String> // returns FileProvider URI string
}

interface GoogleSheetsRepository {
    suspend fun importFromLink(urlOrId: String): AppResult<Pair<Project, Workbook>>
    suspend fun refreshGoogleProject(project: Project): AppResult<Workbook>
    suspend fun uploadToGoogleSheets(
        project: Project,
        workbook: Workbook,
        applyFilterAndSort: Boolean
    ): AppResult<GoogleUploadResult>
}

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun setTheme(theme: com.xledit.app.domain.model.ThemePreference)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setCsvUtf8BomDefault(enabled: Boolean)
}
