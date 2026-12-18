package com.xledit.app.presentation.workbook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.domain.engine.FilterSortEngine
import com.xledit.app.domain.engine.StructuralEditor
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
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.SortSpec
import com.xledit.app.domain.model.SourceRef
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.model.WorkbookViewMode
import com.xledit.app.domain.usecase.AddRowUseCase
import com.xledit.app.domain.usecase.ApplyFilterSortUseCase
import com.xledit.app.domain.usecase.DeleteColumnsUseCase
import com.xledit.app.domain.usecase.DeleteHiddenRowsUseCase
import com.xledit.app.domain.usecase.DeleteRowsUseCase
import com.xledit.app.domain.usecase.DeleteVisibleRowsUseCase
import com.xledit.app.domain.usecase.EditCellUseCase
import com.xledit.app.domain.usecase.ExportWorkbookUseCase
import com.xledit.app.domain.usecase.ManageProjectUseCase
import com.xledit.app.domain.usecase.ObserveSettingsUseCase
import com.xledit.app.domain.usecase.OpenWorkbookUseCase
import com.xledit.app.domain.usecase.RefreshGoogleSheetUseCase
import com.xledit.app.domain.usecase.SaveToSourceUseCase
import com.xledit.app.domain.usecase.SetColumnFormatUseCase
import com.xledit.app.domain.usecase.SetFilterSortUseCase
import com.xledit.app.domain.usecase.SetHeaderConfigUseCase
import com.xledit.app.domain.usecase.UndoRedoUseCase
import com.xledit.app.domain.usecase.UploadToGoogleSheetsUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HeaderSelectionState(
    val active: Boolean = false,
    val startRow: Int? = null,
    val startCol: Int? = null,
    val endCol: Int? = null
)

data class WorkbookUiState(
    val isLoading: Boolean = true,
    val loadError: AppError? = null,
    val bannerError: AppError? = null,
    val isBusy: Boolean = false,
    val busyMessage: String = "Working…",
    val project: Project? = null,
    val workbook: Workbook? = null,
    val activeSheet: Sheet? = null,
    val activeSheetIndex: Int = 0,
    val filteredResult: FilteredSheetResult = FilteredSheetResult(
        tableVisibleRowIds = emptyList(),
        formVisibleRowIds = emptyList(),
        totalDataRows = 0,
        visibleDataRows = 0,
        idToIndex = emptyMap()
    ),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoLabel: String? = null,
    val redoLabel: String? = null,
    val headerSelection: HeaderSelectionState = HeaderSelectionState(),
    val selectedFormRowId: Long? = null,
    val settings: AppSettings = AppSettings()
) {
    val hasActiveFilterOrSort: Boolean
        get() = activeSheet?.let { it.filters.isNotEmpty() || it.sort != null } ?: false
}

sealed interface WorkbookEvent {
    data class Snackbar(val message: String) : WorkbookEvent
    data class ShareFile(val uriString: String, val mimeType: String, val title: String) : WorkbookEvent
    data class GoogleUploaded(val result: GoogleUploadResult) : WorkbookEvent
    data class OpenRowDetail(val sheetIndex: Int, val rowId: Long) : WorkbookEvent
    data object RequestSaveAsFallback : WorkbookEvent
    data object RequestFidelityConfirmBeforeSave : WorkbookEvent
}

class WorkbookViewModel(
    private val projectId: String,
    private val session: WorkbookSession,
    private val openWorkbook: OpenWorkbookUseCase,
    private val applyFilterSort: ApplyFilterSortUseCase,
    private val editCell: EditCellUseCase,
    private val setColumnFormat: SetColumnFormatUseCase,
    private val setHeaderConfig: SetHeaderConfigUseCase,
    private val setFilterSort: SetFilterSortUseCase,
    private val addRow: AddRowUseCase,
    private val deleteRows: DeleteRowsUseCase,
    private val deleteColumns: DeleteColumnsUseCase,
    private val deleteHiddenRows: DeleteHiddenRowsUseCase,
    private val deleteVisibleRows: DeleteVisibleRowsUseCase,
    private val undoRedo: UndoRedoUseCase,
    private val saveToSource: SaveToSourceUseCase,
    private val exportWorkbook: ExportWorkbookUseCase,
    private val uploadToGoogleSheets: UploadToGoogleSheetsUseCase,
    private val refreshGoogleSheet: RefreshGoogleSheetUseCase,
    private val manageProject: ManageProjectUseCase,
    observeSettings: ObserveSettingsUseCase,
    @Suppress("UNUSED_PARAMETER") private val dispatchers: AppDispatchers
) : ViewModel() {

    private val isLoading = MutableStateFlow(true)
    private val loadError = MutableStateFlow<AppError?>(null)
    private val bannerError = MutableStateFlow<AppError?>(null)
    private val isBusy = MutableStateFlow(false)
    private val busyMessage = MutableStateFlow("Working…")
    private val headerSelection = MutableStateFlow(HeaderSelectionState())
    private val selectedFormRowId = MutableStateFlow<Long?>(null)

    private val _events = MutableSharedFlow<WorkbookEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<WorkbookEvent> = _events.asSharedFlow()

    private val handler = CoroutineExceptionHandler { _, throwable ->
        isLoading.value = false
        isBusy.value = false
        bannerError.value = AppError.Unexpected(
            throwable.message ?: "Unexpected error",
            throwable.stackTraceToString()
        )
    }

    private val evaluatedFlow = session.state
        .map { sessionState ->
            val wb = sessionState?.workbook
            val idx = wb?.activeSheetIndex ?: 0
            val sheet = wb?.sheets?.getOrNull(idx)
            if (wb != null && sheet != null) {
                applyFilterSort(sheet, wb.date1904)
            } else {
                FilteredSheetResult(emptyList(), emptyList(), 0, 0, emptyMap())
            }
        }

    private data class StatusTuple(
        val isLoading: Boolean,
        val loadError: AppError?,
        val bannerError: AppError?,
        val isBusy: Boolean,
        val busyMessage: String
    )

    private val statusFlow = combine(
        isLoading,
        loadError,
        bannerError,
        isBusy,
        busyMessage
    ) { loading, lErr, bErr, busy, bMsg ->
        StatusTuple(loading, lErr, bErr, busy, bMsg)
    }

    private val selectionFlow = combine(
        headerSelection,
        selectedFormRowId,
        observeSettings()
    ) { hSel, selRowId, settings ->
        Triple(hSel, selRowId, settings)
    }

    val uiState: StateFlow<WorkbookUiState> = combine(
        session.state,
        evaluatedFlow,
        statusFlow,
        selectionFlow
    ) { sessionState, filtered, status, (hSel, selRowId, settings) ->
        val wb = sessionState?.workbook
        val idx = wb?.activeSheetIndex ?: 0
        val sheet = wb?.sheets?.getOrNull(idx)

        WorkbookUiState(
            isLoading = status.isLoading,
            loadError = status.loadError,
            bannerError = status.bannerError,
            isBusy = status.isBusy,
            busyMessage = status.busyMessage,
            project = sessionState?.project,
            workbook = wb,
            activeSheet = sheet,
            activeSheetIndex = idx,
            filteredResult = filtered,
            canUndo = sessionState?.canUndo ?: false,
            canRedo = sessionState?.canRedo ?: false,
            undoLabel = sessionState?.undoLabel,
            redoLabel = sessionState?.redoLabel,
            headerSelection = hSel,
            selectedFormRowId = selRowId,
            settings = settings
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), WorkbookUiState())

    init {
        load()
    }

    fun load() {
        viewModelScope.launch(handler) {
            isLoading.value = true
            loadError.value = null
            when (val res = openWorkbook(projectId)) {
                is AppResult.Failure -> loadError.value = res.error
                is AppResult.Success -> {
                    if (res.warnings.isNotEmpty()) {
                        _events.tryEmit(WorkbookEvent.Snackbar(res.warnings.joinToString(" ")))
                    }
                }
            }
            isLoading.value = false
        }
    }

    fun dismissBannerError() {
        bannerError.value = null
    }

    fun flushAutosave() {
        viewModelScope.launch(handler) {
            session.flushAutosave()
        }
    }

    fun flushAutosaveSync() {
        session.flushAutosaveSync()
    }

    fun setActiveSheet(index: Int) {
        viewModelScope.launch(handler) {
            headerSelection.value = HeaderSelectionState()
            selectedFormRowId.value = null
            session.setActiveSheet(index)
        }
    }

    fun setViewMode(mode: WorkbookViewMode) {
        viewModelScope.launch(handler) {
            headerSelection.value = HeaderSelectionState()
            session.setViewMode(mode)
        }
    }

    fun updateScrollRow(sheetIndex: Int, firstRowId: Long) {
        viewModelScope.launch(handler) {
            session.updateScrollRow(sheetIndex, firstRowId)
        }
    }

    fun selectFormRow(rowId: Long?) {
        selectedFormRowId.value = rowId
    }

    fun renameProject(newName: String) {
        viewModelScope.launch(handler) {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) return@launch
            session.updateProjectMeta { it.copy(name = trimmed) }
            manageProject.rename(projectId, trimmed)
        }
    }

    // Header selection (Table view)
    fun enterHeaderSelection(preselectedRow: Int? = null) {
        val sheet = uiState.value.activeSheet ?: return
        if (preselectedRow != null && preselectedRow in sheet.rows.indices) {
            val maxCol = (sheet.colCount - 1).coerceAtLeast(0)
            headerSelection.value = HeaderSelectionState(
                active = true,
                startRow = preselectedRow,
                startCol = 0,
                endCol = maxCol
            )
        } else {
            headerSelection.value = HeaderSelectionState(active = true)
        }
    }

    fun cancelHeaderSelection() {
        headerSelection.value = HeaderSelectionState()
    }

    fun tapCellInHeaderSelection(rowIndex: Int, colIndex: Int) {
        val cur = headerSelection.value
        if (!cur.active) return
        val sRow = cur.startRow
        if (sRow == null) {
            headerSelection.value = cur.copy(startRow = rowIndex, startCol = colIndex, endCol = colIndex)
        } else if (rowIndex != sRow) {
            _events.tryEmit(WorkbookEvent.Snackbar("Header cells must be in row ${sRow + 1}."))
        } else {
            val startCol = cur.startCol ?: colIndex
            headerSelection.value = cur.copy(
                startCol = minOf(startCol, colIndex),
                endCol = maxOf(startCol, colIndex)
            )
        }
    }

    fun selectWholeHeaderRow() {
        val cur = headerSelection.value
        val row = cur.startRow ?: 0
        val sheet = uiState.value.activeSheet ?: return
        if (row !in sheet.rows.indices) return
        headerSelection.value = HeaderSelectionState(
            active = true,
            startRow = row,
            startCol = 0,
            endCol = (sheet.colCount - 1).coerceAtLeast(0)
        )
    }

    fun applyHeaderSelection() {
        val cur = headerSelection.value
        val row = cur.startRow ?: run {
            _events.tryEmit(WorkbookEvent.Snackbar("Tap a cell first to choose the header row."))
            return
        }
        val sheet = uiState.value.activeSheet ?: return
        val maxCol = (sheet.colCount - 1).coerceAtLeast(0)
        val startCol = (cur.startCol ?: 0).coerceIn(0, maxCol)
        val endCol = (cur.endCol ?: maxCol).coerceIn(startCol, maxCol)
        val existingTitle = sheet.header?.titleCol?.coerceIn(startCol, endCol) ?: startCol

        viewModelScope.launch(handler) {
            setHeaderConfig(
                uiState.value.activeSheetIndex,
                HeaderConfig(
                    headRowIndex = row,
                    headStartCol = startCol,
                    headEndCol = endCol,
                    titleCol = existingTitle
                )
            )
            headerSelection.value = HeaderSelectionState()
        }
    }

    fun applyFormSetup(headRowIndex: Int, titleCol: Int) {
        val sheet = uiState.value.activeSheet ?: return
        val maxRow = (sheet.rows.size - 1).coerceAtLeast(0)
        val maxCol = (sheet.colCount - 1).coerceAtLeast(0)
        val clampedRow = headRowIndex.coerceIn(0, maxRow)
        val clampedTitle = titleCol.coerceIn(0, maxCol)
        val existing = sheet.header
        val newHeader = if (existing != null && existing.headRowIndex == clampedRow) {
            existing.copy(
                headStartCol = minOf(existing.headStartCol, clampedTitle),
                headEndCol = maxOf(existing.headEndCol, clampedTitle),
                titleCol = clampedTitle
            )
        } else {
            HeaderConfig(
                headRowIndex = clampedRow,
                headStartCol = 0,
                headEndCol = maxCol,
                titleCol = clampedTitle
            )
        }
        viewModelScope.launch(handler) {
            setHeaderConfig(uiState.value.activeSheetIndex, newHeader)
        }
    }

    fun updateColumnWidth(colIndex: Int, widthDp: Float) {
        viewModelScope.launch(handler) {
            session.setColumnWidth(uiState.value.activeSheetIndex, colIndex, widthDp)
        }
    }

    fun updateCell(sheetIndex: Int, rowId: Long, colIndex: Int, newCell: Cell) {
        viewModelScope.launch(handler) {
            when (val res = editCell(sheetIndex, rowId, colIndex, newCell)) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> Unit
            }
        }
    }

    fun updateColumnFormat(colIndex: Int, format: ColumnFormat?) {
        viewModelScope.launch(handler) {
            when (val res = setColumnFormat(uiState.value.activeSheetIndex, colIndex, format)) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> Unit
            }
        }
    }

    fun updateFilter(colIndex: Int, spec: FilterSpec?) {
        viewModelScope.launch(handler) {
            setFilterSort.setFilter(uiState.value.activeSheetIndex, colIndex, spec)
        }
    }

    fun updateSort(sortSpec: SortSpec?) {
        viewModelScope.launch(handler) {
            setFilterSort.setSort(uiState.value.activeSheetIndex, sortSpec)
        }
    }

    fun clearAllFilters() {
        viewModelScope.launch(handler) {
            setFilterSort.clearAll(uiState.value.activeSheetIndex)
        }
    }

    fun addBlankRowAndOpen() {
        val sheetIdx = uiState.value.activeSheetIndex
        viewModelScope.launch(handler) {
            when (val res = addRow(sheetIdx)) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> _events.tryEmit(WorkbookEvent.OpenRowDetail(sheetIdx, res.data.id))
            }
        }
    }

    fun sheetHasFormulas(): Boolean =
        uiState.value.activeSheet?.let { StructuralEditor.sheetHasFormulas(it) } ?: false

    fun performDeleteHiddenRows() {
        val sIdx = uiState.value.activeSheetIndex
        val sheet = uiState.value.activeSheet ?: return
        val wb = uiState.value.workbook ?: return
        viewModelScope.launch(handler) {
            when (val res = deleteHiddenRows(sIdx, sheet, wb.date1904)) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> _events.tryEmit(WorkbookEvent.Snackbar("Deleted ${res.data} hidden row(s)"))
            }
        }
    }

    fun performDeleteVisibleRows() {
        val sIdx = uiState.value.activeSheetIndex
        val sheet = uiState.value.activeSheet ?: return
        val wb = uiState.value.workbook ?: return
        viewModelScope.launch(handler) {
            when (val res = deleteVisibleRows(sIdx, sheet, wb.date1904)) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> _events.tryEmit(WorkbookEvent.Snackbar("Deleted ${res.data} visible row(s)"))
            }
        }
    }

    fun performDeleteRows(indices: List<Int>) {
        val sIdx = uiState.value.activeSheetIndex
        viewModelScope.launch(handler) {
            when (val res = deleteRows(sIdx, indices, "Delete ${indices.size} row(s)")) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> _events.tryEmit(WorkbookEvent.Snackbar("Deleted ${res.data} row(s)"))
            }
        }
    }

    fun performDeleteColumns(indices: List<Int>) {
        val sIdx = uiState.value.activeSheetIndex
        viewModelScope.launch(handler) {
            when (val res = deleteColumns(sIdx, indices)) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> _events.tryEmit(WorkbookEvent.Snackbar("Deleted ${res.data} column(s)"))
            }
        }
    }

    fun undo() {
        viewModelScope.launch(handler) {
            when (val res = undoRedo.undo()) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> {
                    val lbl = res.data
                    if (lbl != null) _events.tryEmit(WorkbookEvent.Snackbar("Undid: $lbl"))
                }
            }
        }
    }

    fun redo() {
        viewModelScope.launch(handler) {
            when (val res = undoRedo.redo()) {
                is AppResult.Failure -> bannerError.value = res.error
                is AppResult.Success -> {
                    val lbl = res.data
                    if (lbl != null) _events.tryEmit(WorkbookEvent.Snackbar("Redid: $lbl"))
                }
            }
        }
    }

    fun requestSaveToSource(acknowledgeLossy: Boolean = false) {
        val project = uiState.value.project ?: return
        val wb = uiState.value.workbook ?: return
        val local = project.source as? SourceRef.LocalUri
        if (local == null || !local.canWrite) {
            _events.tryEmit(WorkbookEvent.RequestSaveAsFallback)
            return
        }
        val isXlsx = !local.mime.contains("csv", ignoreCase = true) && !project.name.endsWith(".csv", true)
        if (isXlsx && !project.lossySaveAcknowledged && !acknowledgeLossy) {
            _events.tryEmit(WorkbookEvent.RequestFidelityConfirmBeforeSave)
            return
        }

        viewModelScope.launch(handler) {
            busyMessage.value = "Saving file…"
            isBusy.value = true
            try {
                when (val res = saveToSource(project, wb)) {
                    is AppResult.Success -> _events.tryEmit(WorkbookEvent.Snackbar("Saved"))
                    is AppResult.Failure -> {
                        if (res.error is AppError.PermissionDenied) {
                            _events.tryEmit(WorkbookEvent.Snackbar(res.error.message))
                            _events.tryEmit(WorkbookEvent.RequestSaveAsFallback)
                        } else {
                            bannerError.value = res.error
                        }
                    }
                }
            } finally {
                isBusy.value = false
            }
        }
    }

    fun exportToDestinationUri(options: ExportOptions, uriString: String) {
        val project = uiState.value.project ?: return
        val wb = uiState.value.workbook ?: return
        viewModelScope.launch(handler) {
            busyMessage.value = "Exporting ${options.format.name}…"
            isBusy.value = true
            try {
                session.flushAutosave()
                when (val res = exportWorkbook.toUri(project, wb, options, uriString)) {
                    is AppResult.Success -> _events.tryEmit(WorkbookEvent.Snackbar("Exported ${options.format.name}"))
                    is AppResult.Failure -> bannerError.value = res.error
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isBusy.value = false
            }
        }
    }

    fun exportAndShare(options: ExportOptions) {
        val project = uiState.value.project ?: return
        val wb = uiState.value.workbook ?: return
        viewModelScope.launch(handler) {
            busyMessage.value = "Preparing ${options.format.name}…"
            isBusy.value = true
            try {
                session.flushAutosave()
                when (val res = exportWorkbook.toShareCache(project, wb, options)) {
                    is AppResult.Failure -> bannerError.value = res.error
                    is AppResult.Success -> {
                        val mime = when (options.format) {
                            com.xledit.app.domain.model.ExportFormat.XLSX ->
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                            com.xledit.app.domain.model.ExportFormat.CSV -> "text/csv"
                            com.xledit.app.domain.model.ExportFormat.PDF -> "application/pdf"
                        }
                        _events.tryEmit(WorkbookEvent.ShareFile(res.data, mime, "Share ${project.name}"))
                    }
                }
            } finally {
                isBusy.value = false
            }
        }
    }

    fun uploadToGoogle(applyFilterAndSort: Boolean) {
        val project = uiState.value.project ?: return
        val wb = uiState.value.workbook ?: return
        viewModelScope.launch(handler) {
            busyMessage.value = "Uploading to Google Sheets…"
            isBusy.value = true
            try {
                session.flushAutosave()
                when (val res = uploadToGoogleSheets(project, wb, applyFilterAndSort)) {
                    is AppResult.Failure -> bannerError.value = res.error
                    is AppResult.Success -> _events.tryEmit(WorkbookEvent.GoogleUploaded(res.data))
                }
            } finally {
                isBusy.value = false
            }
        }
    }

    fun refreshFromGoogle() {
        val project = uiState.value.project ?: return
        viewModelScope.launch(handler) {
            busyMessage.value = "Refreshing from Google Sheets…"
            isBusy.value = true
            try {
                when (val res = refreshGoogleSheet(project)) {
                    is AppResult.Failure -> bannerError.value = res.error
                    is AppResult.Success -> _events.tryEmit(WorkbookEvent.Snackbar("Refreshed from Google Sheets"))
                }
            } finally {
                isBusy.value = false
            }
        }
    }

    fun collectUniqueValuesForColumn(colIndex: Int): Pair<List<Pair<String, Int>>, Boolean> {
        val sheet = uiState.value.activeSheet ?: return emptyList<Pair<String, Int>>() to false
        val date1904 = uiState.value.workbook?.date1904 ?: false
        return FilterSortEngine.collectUniqueValues(sheet, colIndex, date1904)
    }

    fun emitSnackbar(message: String) {
        _events.tryEmit(WorkbookEvent.Snackbar(message))
    }
}
