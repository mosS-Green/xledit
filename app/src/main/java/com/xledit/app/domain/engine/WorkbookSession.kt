package com.xledit.app.domain.engine

import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.core.result.getOrNull
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.FilterSpec
import com.xledit.app.domain.model.HeaderConfig
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.SortSpec
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.model.WorkbookViewMode
import com.xledit.app.domain.repository.ProjectRepository
import com.xledit.app.domain.repository.WorkbookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class WorkbookSessionState(
    val project: Project,
    val workbook: Workbook,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoLabel: String? = null,
    val redoLabel: String? = null,
    val autosaveError: AppError? = null
)

class WorkbookSession(
    private val projectRepository: ProjectRepository,
    private val workbookRepository: WorkbookRepository,
    private val dispatchers: AppDispatchers
) {
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val undoHistory = UndoHistory()
    private var autosaveJob: Job? = null

    private val _state = MutableStateFlow<WorkbookSessionState?>(null)
    val state: StateFlow<WorkbookSessionState?> = _state.asStateFlow()

    suspend fun open(projectId: String): AppResult<WorkbookSessionState> = mutex.withLock {
        val current = _state.value
        if (current != null && current.project.id == projectId) {
            return@withLock AppResult.Success(current)
        }
        flushInternal()
        undoHistory.clear()

        val project = projectRepository.getProject(projectId)
            ?: return@withLock AppResult.Failure(AppError.NotFound("Project not found."))

        return@withLock when (val wcResult = workbookRepository.loadWorkingCopy(project)) {
            is AppResult.Failure -> wcResult
            is AppResult.Success -> {
                val now = System.currentTimeMillis()
                val updatedProject = project.copy(
                    lastOpenedAt = now,
                    workingRevision = wcResult.data.revision
                )
                projectRepository.upsertProject(updatedProject)
                val sessionState = WorkbookSessionState(
                    project = updatedProject,
                    workbook = wcResult.data.workbook
                )
                _state.value = sessionState
                AppResult.Success(sessionState, wcResult.warnings)
            }
        }
    }

    suspend fun reloadFromWorkbook(project: Project, workbook: Workbook): WorkbookSessionState = mutex.withLock {
        autosaveJob?.cancel()
        undoHistory.clear()
        val newRev = project.workingRevision + 1L
        val activeIdx = workbook.activeSheetIndex.coerceIn(0, (workbook.sheets.size - 1).coerceAtLeast(0))
        val normalizedWb = workbook.copy(activeSheetIndex = activeIdx)
        val firstSheet = normalizedWb.sheets.getOrNull(activeIdx)
        val updatedProject = project.copy(
            workingRevision = newRev,
            savedRevision = newRev,
            rowCount = firstSheet?.rows?.size ?: 0,
            colCount = firstSheet?.colCount ?: 0,
            lastOpenedAt = System.currentTimeMillis()
        )
        workbookRepository.saveWorkingCopy(updatedProject.id, normalizedWb, newRev)
        projectRepository.upsertProject(updatedProject)
        val s = WorkbookSessionState(project = updatedProject, workbook = normalizedWb)
        _state.value = s
        s
    }

    suspend fun editCell(
        sheetIndex: Int,
        rowId: Long,
        colIndex: Int,
        newCell: Cell
    ): AppResult<Unit> = mutateWorkbook(markModified = true) { current ->
        val sheet = current.workbook.sheets.getOrNull(sheetIndex)
            ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
        val rowIdx = sheet.rows.indexOfFirst { it.id == rowId }
        if (rowIdx < 0) return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Row not found."))
        val row = sheet.rows[rowIdx]
        val oldCell = row.cells.getOrNull(colIndex) ?: Cell()
        if (oldCell == newCell) return@mutateWorkbook MutationOutcome.NoOp

        val cells = row.cells.toMutableList()
        while (cells.size <= colIndex) cells.add(Cell())
        cells[colIndex] = newCell

        val newRows = sheet.rows.toMutableList()
        newRows[rowIdx] = row.copy(cells = cells)
        val newSheet = sheet.copy(rows = newRows)

        undoHistory.push(UndoAction.CellEdit(sheetIndex, rowId, colIndex, oldCell, newCell))
        MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, newSheet))
    }

    suspend fun setColumnFormat(
        sheetIndex: Int,
        colIndex: Int,
        format: ColumnFormat?
    ): AppResult<Unit> = mutateWorkbook(markModified = true) { current ->
        val sheet = current.workbook.sheets.getOrNull(sheetIndex)
            ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
        val oldFormat = sheet.columnFormats[colIndex]
        if (oldFormat == format) return@mutateWorkbook MutationOutcome.NoOp

        val updatedMap = sheet.columnFormats.toMutableMap()
        if (format == null) updatedMap.remove(colIndex) else updatedMap[colIndex] = format
        val newSheet = sheet.copy(columnFormats = updatedMap)
        undoHistory.push(UndoAction.ColumnFormatEdit(sheetIndex, colIndex, oldFormat, format))
        MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, newSheet))
    }

    suspend fun setHeaderConfig(
        sheetIndex: Int,
        header: HeaderConfig?
    ): AppResult<Unit> = mutateWorkbook(markModified = true) { current ->
        val sheet = current.workbook.sheets.getOrNull(sheetIndex)
            ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
        if (sheet.header == header) return@mutateWorkbook MutationOutcome.NoOp
        undoHistory.push(UndoAction.HeaderEdit(sheetIndex, sheet.header, header))
        MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, sheet.copy(header = header)))
    }

    suspend fun setColumnWidth(
        sheetIndex: Int,
        colIndex: Int,
        widthDp: Float
    ): AppResult<Unit> = mutateWorkbook(markModified = false) { current ->
        val sheet = current.workbook.sheets.getOrNull(sheetIndex)
            ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
        val widths = MutableList(maxOf(sheet.colCount, colIndex + 1)) { idx ->
            sheet.colWidths.getOrNull(idx)
        }
        widths[colIndex] = widthDp.coerceIn(56f, 420f)
        MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, sheet.copy(colWidths = widths)))
    }

    suspend fun setFilter(
        sheetIndex: Int,
        colIndex: Int,
        filterSpec: FilterSpec?
    ): AppResult<Unit> = mutateWorkbook(markModified = false) { current ->
        val sheet = current.workbook.sheets.getOrNull(sheetIndex)
            ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
        val mutable = sheet.filters.toMutableMap()
        if (filterSpec == null || (filterSpec.selectedDisplayValues == null && filterSpec.includeBlanks && filterSpec.rule == null)) {
            mutable.remove(colIndex)
        } else {
            mutable[colIndex] = filterSpec
        }
        if (mutable == sheet.filters) return@mutateWorkbook MutationOutcome.NoOp
        MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, sheet.copy(filters = mutable)))
    }

    suspend fun setSort(
        sheetIndex: Int,
        sortSpec: SortSpec?
    ): AppResult<Unit> = mutateWorkbook(markModified = false) { current ->
        val sheet = current.workbook.sheets.getOrNull(sheetIndex)
            ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
        if (sheet.sort == sortSpec) return@mutateWorkbook MutationOutcome.NoOp
        MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, sheet.copy(sort = sortSpec)))
    }

    suspend fun clearAllFiltersAndSort(sheetIndex: Int): AppResult<Unit> = mutateWorkbook(markModified = false) { current ->
        val sheet = current.workbook.sheets.getOrNull(sheetIndex)
            ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
        if (sheet.filters.isEmpty() && sheet.sort == null) return@mutateWorkbook MutationOutcome.NoOp
        MutationOutcome.Updated(
            replaceSheet(current.workbook, sheetIndex, sheet.copy(filters = emptyMap(), sort = null))
        )
    }

    suspend fun addBlankRow(sheetIndex: Int): AppResult<Row> {
        var addedRow: Row? = null
        val res = mutateWorkbook(markModified = true) { current ->
            val sheet = current.workbook.sheets.getOrNull(sheetIndex)
                ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
            val newId = sheet.nextRowId
            val blankCells = List(sheet.colCount.coerceAtLeast(1)) { Cell() }
            val newRow = Row(id = newId, cells = blankCells)
            addedRow = newRow
            val insertIdx = sheet.rows.size
            val newSheet = sheet.copy(
                rows = sheet.rows + newRow,
                nextRowId = newId + 1L
            )
            undoHistory.push(UndoAction.RowAdded(sheetIndex, newRow, insertIdx))
            MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, newSheet))
        }
        return when (res) {
            is AppResult.Failure -> res
            is AppResult.Success -> {
                val r = addedRow ?: return AppResult.Failure(AppError.Unexpected("Failed to create row."))
                AppResult.Success(r)
            }
        }
    }

    suspend fun deleteRows(
        sheetIndex: Int,
        rowIndices: List<Int>,
        actionLabel: String
    ): AppResult<Int> {
        var deletedCount = 0
        val res = mutateWorkbook(markModified = true) { current ->
            val sheet = current.workbook.sheets.getOrNull(sheetIndex)
                ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
            val validIndices = rowIndices.filter { it in sheet.rows.indices }.distinct().sorted()
            if (validIndices.isEmpty()) return@mutateWorkbook MutationOutcome.NoOp
            deletedCount = validIndices.size

            val deletedEntries = validIndices.map { it to sheet.rows[it] }
            val strippedFormulas = collectFormulas(sheet)
            val oldMeta = SheetMetaSnapshot.from(sheet)
            val stripped = StructuralEditor.stripFormulas(sheet)
            val updatedSheet = StructuralEditor.deleteRows(stripped, validIndices)
            val newMeta = SheetMetaSnapshot.from(updatedSheet)

            undoHistory.push(
                UndoAction.RowsDeleted(
                    sheetIndex = sheetIndex,
                    deletedEntries = deletedEntries,
                    oldSheetMeta = oldMeta,
                    newSheetMeta = newMeta,
                    strippedFormulas = strippedFormulas,
                    label = actionLabel
                )
            )
            MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, updatedSheet))
        }
        return when (res) {
            is AppResult.Failure -> res
            is AppResult.Success -> AppResult.Success(deletedCount)
        }
    }

    suspend fun deleteColumns(
        sheetIndex: Int,
        colIndices: List<Int>
    ): AppResult<Int> {
        var deletedCount = 0
        val res = mutateWorkbook(markModified = true) { current ->
            val sheet = current.workbook.sheets.getOrNull(sheetIndex)
                ?: return@mutateWorkbook MutationOutcome.Fail(AppError.NotFound("Sheet not found."))
            val validIndices = colIndices.filter { it in 0 until sheet.colCount }.distinct().sorted()
            if (validIndices.isEmpty()) return@mutateWorkbook MutationOutcome.NoOp
            if (validIndices.size >= sheet.colCount) {
                return@mutateWorkbook MutationOutcome.Fail(AppError.Validation("Cannot delete all columns in a sheet."))
            }
            deletedCount = validIndices.size

            val deletedCols = validIndices.map { cIdx ->
                DeletedColumnData(
                    oldColIndex = cIdx,
                    cells = sheet.rows.map { row -> row.cells.getOrNull(cIdx) ?: Cell() }
                )
            }
            val strippedFormulas = collectFormulas(sheet)
            val oldMeta = SheetMetaSnapshot.from(sheet)
            val stripped = StructuralEditor.stripFormulas(sheet)
            val updatedSheet = StructuralEditor.deleteColumns(stripped, validIndices)
            val newMeta = SheetMetaSnapshot.from(updatedSheet)

            undoHistory.push(
                UndoAction.ColumnsDeleted(
                    sheetIndex = sheetIndex,
                    deletedColumns = deletedCols,
                    oldSheetMeta = oldMeta,
                    newSheetMeta = newMeta,
                    strippedFormulas = strippedFormulas,
                    label = "Delete ${deletedCount} col(s)"
                )
            )
            MutationOutcome.Updated(replaceSheet(current.workbook, sheetIndex, updatedSheet))
        }
        return when (res) {
            is AppResult.Failure -> res
            is AppResult.Success -> AppResult.Success(deletedCount)
        }
    }

    suspend fun undo(): AppResult<String?> = mutex.withLock {
        val current = _state.value ?: return@withLock AppResult.Success(null)
        val action = undoHistory.popUndo() ?: return@withLock AppResult.Success(null)
        val nextWb = UndoHistory.applyUndo(current.workbook, action)
        val newRev = current.project.workingRevision + 1L
        val activeSheet = nextWb.sheets.getOrNull(nextWb.activeSheetIndex)
        val nextProject = current.project.copy(
            workingRevision = newRev,
            rowCount = activeSheet?.rows?.size ?: current.project.rowCount,
            colCount = activeSheet?.colCount ?: current.project.colCount
        )
        val nextState = current.copy(
            project = nextProject,
            workbook = nextWb,
            canUndo = undoHistory.canUndo,
            canRedo = undoHistory.canRedo,
            undoLabel = undoHistory.undoLabel,
            redoLabel = undoHistory.redoLabel
        )
        _state.value = nextState
        scheduleAutosave()
        AppResult.Success(action.label)
    }

    suspend fun redo(): AppResult<String?> = mutex.withLock {
        val current = _state.value ?: return@withLock AppResult.Success(null)
        val action = undoHistory.popRedo() ?: return@withLock AppResult.Success(null)
        val nextWb = UndoHistory.applyRedo(current.workbook, action)
        val newRev = current.project.workingRevision + 1L
        val activeSheet = nextWb.sheets.getOrNull(nextWb.activeSheetIndex)
        val nextProject = current.project.copy(
            workingRevision = newRev,
            rowCount = activeSheet?.rows?.size ?: current.project.rowCount,
            colCount = activeSheet?.colCount ?: current.project.colCount
        )
        val nextState = current.copy(
            project = nextProject,
            workbook = nextWb,
            canUndo = undoHistory.canUndo,
            canRedo = undoHistory.canRedo,
            undoLabel = undoHistory.undoLabel,
            redoLabel = undoHistory.redoLabel
        )
        _state.value = nextState
        scheduleAutosave()
        AppResult.Success(action.label)
    }

    suspend fun setActiveSheet(sheetIndex: Int) = mutex.withLock {
        val current = _state.value ?: return@withLock
        if (sheetIndex !in current.workbook.sheets.indices) return@withLock
        if (current.workbook.activeSheetIndex == sheetIndex) return@withLock
        val nextWb = current.workbook.copy(activeSheetIndex = sheetIndex)
        val sheet = nextWb.sheets[sheetIndex]
        val nextProject = current.project.copy(
            rowCount = sheet.rows.size,
            colCount = sheet.colCount,
            uiState = current.project.uiState.copy(activeSheetIndex = sheetIndex)
        )
        _state.value = current.copy(project = nextProject, workbook = nextWb)
        scheduleAutosave()
    }

    suspend fun setViewMode(mode: WorkbookViewMode) = mutex.withLock {
        val current = _state.value ?: return@withLock
        if (current.project.uiState.viewMode == mode) return@withLock
        val nextProject = current.project.copy(
            uiState = current.project.uiState.copy(viewMode = mode)
        )
        _state.value = current.copy(project = nextProject)
        scheduleAutosave()
    }

    suspend fun updateScrollRow(sheetIndex: Int, firstRowId: Long) = mutex.withLock {
        val current = _state.value ?: return@withLock
        val map = current.project.uiState.scrollRowIdsBySheet.toMutableMap()
        if (map[sheetIndex] == firstRowId) return@withLock
        map[sheetIndex] = firstRowId
        val nextProject = current.project.copy(
            uiState = current.project.uiState.copy(scrollRowIdsBySheet = map)
        )
        _state.value = current.copy(project = nextProject)
        scheduleAutosave()
    }

    suspend fun updateProjectMeta(transform: (Project) -> Project) = mutex.withLock {
        val current = _state.value ?: return@withLock
        val nextProject = transform(current.project)
        _state.value = current.copy(project = nextProject)
        projectRepository.upsertProject(nextProject)
    }

    suspend fun markSaved(savedProject: Project) = mutex.withLock {
        val current = _state.value ?: return@withLock
        val nextProject = savedProject.copy(savedRevision = current.project.workingRevision)
        _state.value = current.copy(project = nextProject)
        projectRepository.upsertProject(nextProject)
    }

    suspend fun flushAutosave() = mutex.withLock {
        flushInternal()
    }

    fun flushAutosaveSync() {
        val current = _state.value ?: return
        workbookRepository.saveWorkingCopySync(
            current.project.id,
            current.workbook,
            current.project.workingRevision
        )
    }

    private sealed interface MutationOutcome {
        data object NoOp : MutationOutcome
        data class Fail(val error: AppError) : MutationOutcome
        data class Updated(val workbook: Workbook) : MutationOutcome
    }

    private suspend fun mutateWorkbook(
        markModified: Boolean,
        block: (WorkbookSessionState) -> MutationOutcome
    ): AppResult<Unit> = mutex.withLock {
        val current = _state.value
            ?: return@withLock AppResult.Failure(AppError.NotFound("No workbook open."))
        return@withLock when (val outcome = block(current)) {
            MutationOutcome.NoOp -> AppResult.Success(Unit)
            is MutationOutcome.Fail -> AppResult.Failure(outcome.error)
            is MutationOutcome.Updated -> {
                val newRev = if (markModified) current.project.workingRevision + 1L else current.project.workingRevision
                val activeSheet = outcome.workbook.sheets.getOrNull(outcome.workbook.activeSheetIndex)
                val nextProject = current.project.copy(
                    workingRevision = newRev,
                    rowCount = activeSheet?.rows?.size ?: current.project.rowCount,
                    colCount = activeSheet?.colCount ?: current.project.colCount
                )
                _state.value = current.copy(
                    project = nextProject,
                    workbook = outcome.workbook,
                    canUndo = undoHistory.canUndo,
                    canRedo = undoHistory.canRedo,
                    undoLabel = undoHistory.undoLabel,
                    redoLabel = undoHistory.redoLabel,
                    autosaveError = null
                )
                scheduleAutosave()
                AppResult.Success(Unit)
            }
        }
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = scope.launch {
            delay(800L)
            mutex.withLock {
                flushInternal()
            }
        }
    }

    private suspend fun flushInternal() {
        autosaveJob?.cancel()
        val current = _state.value ?: return
        val saveRes = workbookRepository.saveWorkingCopy(
            current.project.id,
            current.workbook,
            current.project.workingRevision
        )
        if (saveRes is AppResult.Failure) {
            _state.value = current.copy(autosaveError = saveRes.error)
        } else {
            projectRepository.upsertProject(current.project)
        }
    }

    private fun replaceSheet(workbook: Workbook, index: Int, sheet: Sheet): Workbook {
        val sheets = workbook.sheets.toMutableList()
        if (index in sheets.indices) sheets[index] = sheet
        return workbook.copy(sheets = sheets)
    }

    private fun collectFormulas(sheet: Sheet): Map<Pair<Long, Int>, String> {
        val map = mutableMapOf<Pair<Long, Int>, String>()
        for (row in sheet.rows) {
            for (c in row.cells.indices) {
                val f = row.cells[c].formula
                if (f != null) map[row.id to c] = f
            }
        }
        return map
    }
}
