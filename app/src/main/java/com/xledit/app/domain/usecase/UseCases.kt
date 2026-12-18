package com.xledit.app.domain.usecase

import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.result.AppResult
import com.xledit.app.domain.engine.FilterSortEngine
import com.xledit.app.domain.engine.WorkbookSession
import com.xledit.app.domain.engine.WorkbookSessionState
import com.xledit.app.domain.model.AppSettings
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.ExportOptions
import com.xledit.app.domain.model.FilterSpec
import com.xledit.app.domain.model.FilteredSheetResult
import com.xledit.app.domain.model.GoogleUploadResult
import com.xledit.app.domain.model.HeaderConfig
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.SortSpec
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.model.WorkbookViewMode
import com.xledit.app.domain.repository.ExportRepository
import com.xledit.app.domain.repository.GoogleSheetsRepository
import com.xledit.app.domain.repository.ProjectRepository
import com.xledit.app.domain.repository.SettingsRepository
import com.xledit.app.domain.repository.WorkbookRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class ObserveProjectsUseCase(private val projectRepository: ProjectRepository) {
    operator fun invoke(): Flow<List<Project>> = projectRepository.observeProjects()
}

class ImportFromUriUseCase(private val workbookRepository: WorkbookRepository) {
    suspend operator fun invoke(uriString: String, suggestedName: String? = null): AppResult<Pair<Project, Workbook>> =
        workbookRepository.importFromUri(uriString, suggestedName)
}

class ImportFromGoogleLinkUseCase(private val googleSheetsRepository: GoogleSheetsRepository) {
    suspend operator fun invoke(urlOrId: String): AppResult<Pair<Project, Workbook>> =
        googleSheetsRepository.importFromLink(urlOrId)
}

class OpenWorkbookUseCase(private val session: WorkbookSession) {
    suspend operator fun invoke(projectId: String): AppResult<WorkbookSessionState> =
        session.open(projectId)
}

class ApplyFilterSortUseCase(private val dispatchers: AppDispatchers) {
    suspend operator fun invoke(sheet: Sheet, date1904: Boolean): FilteredSheetResult =
        withContext(dispatchers.default) {
            FilterSortEngine.evaluate(sheet, date1904)
        }
}

class EditCellUseCase(private val session: WorkbookSession) {
    suspend operator fun invoke(sheetIndex: Int, rowId: Long, colIndex: Int, newCell: Cell): AppResult<Unit> =
        session.editCell(sheetIndex, rowId, colIndex, newCell)
}

class SetColumnFormatUseCase(private val session: WorkbookSession) {
    suspend operator fun invoke(sheetIndex: Int, colIndex: Int, format: ColumnFormat?): AppResult<Unit> =
        session.setColumnFormat(sheetIndex, colIndex, format)
}

class SetHeaderConfigUseCase(private val session: WorkbookSession) {
    suspend operator fun invoke(sheetIndex: Int, header: HeaderConfig?): AppResult<Unit> =
        session.setHeaderConfig(sheetIndex, header)
}

class SetFilterSortUseCase(private val session: WorkbookSession) {
    suspend fun setFilter(sheetIndex: Int, colIndex: Int, spec: FilterSpec?): AppResult<Unit> =
        session.setFilter(sheetIndex, colIndex, spec)

    suspend fun setSort(sheetIndex: Int, sort: SortSpec?): AppResult<Unit> =
        session.setSort(sheetIndex, sort)

    suspend fun clearAll(sheetIndex: Int): AppResult<Unit> =
        session.clearAllFiltersAndSort(sheetIndex)
}

class AddRowUseCase(private val session: WorkbookSession) {
    suspend operator fun invoke(sheetIndex: Int): AppResult<Row> =
        session.addBlankRow(sheetIndex)
}

class DeleteRowsUseCase(private val session: WorkbookSession) {
    suspend operator fun invoke(sheetIndex: Int, rowIndices: List<Int>, label: String = "Delete rows"): AppResult<Int> =
        session.deleteRows(sheetIndex, rowIndices, label)
}

class DeleteColumnsUseCase(private val session: WorkbookSession) {
    suspend operator fun invoke(sheetIndex: Int, colIndices: List<Int>): AppResult<Int> =
        session.deleteColumns(sheetIndex, colIndices)
}

class DeleteHiddenRowsUseCase(
    private val session: WorkbookSession,
    private val dispatchers: AppDispatchers
) {
    suspend operator fun invoke(sheetIndex: Int, sheet: Sheet, date1904: Boolean): AppResult<Int> {
        val indices = withContext(dispatchers.default) {
            val evaluated = FilterSortEngine.evaluate(sheet, date1904)
            val visibleIds = evaluated.tableVisibleRowIds.toHashSet()
            sheet.rows.indices.filter { idx -> sheet.rows[idx].id !in visibleIds }
        }
        return session.deleteRows(sheetIndex, indices, "Delete hidden rows")
    }
}

class DeleteVisibleRowsUseCase(
    private val session: WorkbookSession,
    private val dispatchers: AppDispatchers
) {
    suspend operator fun invoke(sheetIndex: Int, sheet: Sheet, date1904: Boolean): AppResult<Int> {
        val indices = withContext(dispatchers.default) {
            val evaluated = FilterSortEngine.evaluate(sheet, date1904)
            val visibleDataIds = evaluated.formVisibleRowIds.toHashSet()
            sheet.rows.indices.filter { idx -> sheet.rows[idx].id in visibleDataIds }
        }
        return session.deleteRows(sheetIndex, indices, "Delete visible rows")
    }
}

class UndoRedoUseCase(private val session: WorkbookSession) {
    suspend fun undo(): AppResult<String?> = session.undo()
    suspend fun redo(): AppResult<String?> = session.redo()
}

class SaveToSourceUseCase(
    private val workbookRepository: WorkbookRepository,
    private val session: WorkbookSession
) {
    suspend operator fun invoke(project: Project, workbook: Workbook): AppResult<Project> {
        session.flushAutosave()
        val result = workbookRepository.saveToOriginalSource(project, workbook)
        if (result is AppResult.Success) {
            session.markSaved(result.data)
        }
        return result
    }
}

class ExportWorkbookUseCase(private val exportRepository: ExportRepository) {
    suspend fun toUri(
        project: Project,
        workbook: Workbook,
        options: ExportOptions,
        destinationUriString: String
    ): AppResult<Unit> = exportRepository.exportToUri(project, workbook, options, destinationUriString)

    suspend fun toShareCache(
        project: Project,
        workbook: Workbook,
        options: ExportOptions
    ): AppResult<String> = exportRepository.exportToShareCache(project, workbook, options)
}

class UploadToGoogleSheetsUseCase(
    private val googleSheetsRepository: GoogleSheetsRepository
) {
    suspend operator fun invoke(
        project: Project,
        workbook: Workbook,
        applyFilterAndSort: Boolean
    ): AppResult<GoogleUploadResult> =
        googleSheetsRepository.uploadToGoogleSheets(project, workbook, applyFilterAndSort)
}

class RefreshGoogleSheetUseCase(
    private val googleSheetsRepository: GoogleSheetsRepository,
    private val session: WorkbookSession
) {
    suspend operator fun invoke(project: Project): AppResult<Workbook> {
        val result = googleSheetsRepository.refreshGoogleProject(project)
        if (result is AppResult.Success) {
            session.reloadFromWorkbook(project, result.data)
        }
        return result
    }
}

class ManageProjectUseCase(
    private val projectRepository: ProjectRepository
) {
    suspend fun rename(projectId: String, newName: String): AppResult<Project> =
        projectRepository.updateProject(projectId) { it.copy(name = newName.trim().ifEmpty { it.name }) }

    suspend fun togglePin(projectId: String): AppResult<Project> =
        projectRepository.updateProject(projectId) { it.copy(pinned = !it.pinned) }

    suspend fun delete(projectId: String): AppResult<Unit> =
        projectRepository.deleteProject(projectId)

    suspend fun duplicate(projectId: String): AppResult<Project> =
        projectRepository.duplicateProject(projectId)

    suspend fun refreshAvailability() = projectRepository.refreshSourceAvailability()
}

class ObserveSettingsUseCase(private val settingsRepository: SettingsRepository) {
    operator fun invoke(): Flow<AppSettings> = settingsRepository.observeSettings()
}
