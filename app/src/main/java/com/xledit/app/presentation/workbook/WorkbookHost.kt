package com.xledit.app.presentation.workbook

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowWidthSizeClass
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.ExportFormat
import com.xledit.app.domain.model.ExportOptions
import com.xledit.app.domain.model.ExportScope
import com.xledit.app.domain.model.GoogleUploadResult
import com.xledit.app.domain.model.SortSpec
import com.xledit.app.domain.model.SourceRef
import com.xledit.app.domain.model.WorkbookViewMode
import com.xledit.app.presentation.components.ConfirmDialog
import com.xledit.app.presentation.components.ErrorBanner
import com.xledit.app.presentation.components.ErrorStateScreen
import com.xledit.app.presentation.components.LoadingOverlay
import com.xledit.app.presentation.export.ExportSheet
import com.xledit.app.presentation.form.DeleteRangeDialog
import com.xledit.app.presentation.form.FormDetailPane
import com.xledit.app.presentation.form.FormListScreen
import com.xledit.app.presentation.form.FormSetupDialog
import com.xledit.app.presentation.table.FilterSheet
import com.xledit.app.presentation.table.TableScreen
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkbookHost(
    projectId: String,
    onBack: () -> Unit,
    onOpenFormDetail: (sheetIndex: Int, rowId: Long) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: WorkbookViewModel = koinViewModel(parameters = { parametersOf(projectId) })
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val widthSizeClass = currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass
    val isExpanded = widthSizeClass == WindowWidthSizeClass.EXPANDED

    var overflowOpen by remember { mutableStateOf(false) }
    var filterColumnIdx by remember { mutableStateOf<Int?>(null) }
    var showFormSetup by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var exportInitialFormat by remember { mutableStateOf(ExportFormat.XLSX) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showProjectInfo by remember { mutableStateOf(false) }
    var showFidelityDialog by remember { mutableStateOf(false) }
    var showRefreshConfirm by remember { mutableStateOf(false) }
    var deleteHiddenConfirm by remember { mutableStateOf(false) }
    var deleteVisibleConfirm by remember { mutableStateOf(false) }
    var deleteRangeMode by remember { mutableStateOf<Boolean?>(null) } // true=column, false=row
    var googleUploadedResult by remember { mutableStateOf<GoogleUploadResult?>(null) }
    var pendingExportOptions by remember { mutableStateOf<ExportOptions?>(null) }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val opts = pendingExportOptions
        pendingExportOptions = null
        if (uri != null && opts != null) {
            viewModel.exportToDestinationUri(opts, uri.toString())
        }
    }

    fun launchSaveAs(options: ExportOptions) {
        val project = state.project ?: return
        val ext = when (options.format) {
            ExportFormat.XLSX -> "xlsx"
            ExportFormat.CSV -> "csv"
            ExportFormat.PDF -> "pdf"
        }
        pendingExportOptions = options
        createDocLauncher.launch("${project.name}.$ext")
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.flushAutosaveSync()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is WorkbookEvent.Snackbar -> {
                    val res = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = if (event.message.startsWith("Deleted") && viewModel.uiState.value.canUndo) "Undo" else null
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.undo()
                    }
                }
                is WorkbookEvent.ShareFile -> {
                    runCatching {
                        val uri = Uri.parse(event.uriString)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = event.mimeType
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, event.title))
                    }.onFailure {
                        viewModel.emitSnackbar("No app available to share this file.")
                    }
                }
                is WorkbookEvent.GoogleUploaded -> googleUploadedResult = event.result
                is WorkbookEvent.OpenRowDetail -> {
                    if (isExpanded) {
                        viewModel.selectFormRow(event.rowId)
                    } else {
                        onOpenFormDetail(event.sheetIndex, event.rowId)
                    }
                }
                WorkbookEvent.RequestSaveAsFallback -> {
                    val isCsv = (state.project?.source as? SourceRef.LocalUri)?.mime?.contains("csv", true) == true
                    val fmt = if (isCsv) ExportFormat.CSV else ExportFormat.XLSX
                    launchSaveAs(ExportOptions(format = fmt, scope = ExportScope.ALL_SHEETS))
                }
                WorkbookEvent.RequestFidelityConfirmBeforeSave -> showFidelityDialog = true
            }
        }
    }

    // Prompt setup automatically the first time a sheet without header switches to Form view
    val project = state.project
    val workbook = state.workbook
    val sheet = state.activeSheet
    val viewMode = project?.uiState?.viewMode ?: WorkbookViewMode.TABLE

    LaunchedEffect(viewMode, state.activeSheetIndex, sheet?.header) {
        if (viewMode == WorkbookViewMode.FORM && sheet != null && sheet.header == null) {
            showFormSetup = true
        }
    }

    if (state.loadError != null && workbook == null) {
        ErrorStateScreen(
            message = state.loadError?.message ?: "Failed to load workbook.",
            onBack = onBack,
            onRetry = viewModel::load
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.clickable(enabled = project != null) { showRenameDialog = true }
                        ) {
                            Text(
                                text = project?.name ?: "xledit",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (project?.isModified == true) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondary)
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            viewModel.flushAutosave()
                            onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to projects")
                        }
                    },
                    actions = {
                        if (state.canUndo) {
                            IconButton(onClick = viewModel::undo) {
                                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo")
                            }
                        }
                        if (state.canRedo) {
                            IconButton(onClick = viewModel::redo) {
                                Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo")
                            }
                        }
                        val localSrc = project?.source as? SourceRef.LocalUri
                        val canSaveDirect = localSrc != null && localSrc.canWrite
                        IconButton(
                            onClick = { viewModel.requestSaveToSource() }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Save,
                                contentDescription = if (canSaveDirect) "Save to original file" else "Save as…",
                                tint = if (canSaveDirect) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            exportInitialFormat = ExportFormat.XLSX
                            showExportSheet = true
                        }) {
                            Icon(Icons.Outlined.IosShare, contentDescription = "Export & share")
                        }
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                            }
                            DropdownMenu(
                                expanded = overflowOpen,
                                onDismissRequest = { overflowOpen = false }
                            ) {
                                if (viewMode == WorkbookViewMode.TABLE) {
                                    DropdownMenuItem(
                                        text = { Text("Set headers") },
                                        leadingIcon = { Icon(Icons.Outlined.TableRows, contentDescription = null) },
                                        onClick = {
                                            overflowOpen = false
                                            viewModel.enterHeaderSelection()
                                        }
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text("Delete hidden rows") },
                                        enabled = state.hasActiveFilterOrSort,
                                        onClick = {
                                            overflowOpen = false
                                            deleteHiddenConfirm = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete visible rows") },
                                        enabled = state.filteredResult.formVisibleRowIds.isNotEmpty(),
                                        onClick = {
                                            overflowOpen = false
                                            deleteVisibleConfirm = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete column…") },
                                        onClick = {
                                            overflowOpen = false
                                            deleteRangeMode = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete row…") },
                                        onClick = {
                                            overflowOpen = false
                                            deleteRangeMode = false
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Form settings") },
                                        onClick = {
                                            overflowOpen = false
                                            showFormSetup = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Export…") },
                                        onClick = {
                                            overflowOpen = false
                                            showExportSheet = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (canSaveDirect) "Save" else "Save as…") },
                                        onClick = {
                                            overflowOpen = false
                                            viewModel.requestSaveToSource()
                                        }
                                    )
                                }

                                HorizontalDivider()
                                if (project?.source is SourceRef.GoogleSheet) {
                                    DropdownMenuItem(
                                        text = { Text("Refresh from Google Sheets") },
                                        onClick = {
                                            overflowOpen = false
                                            showRefreshConfirm = true
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Upload to Google Sheets") },
                                    onClick = {
                                        overflowOpen = false
                                        viewModel.uploadToGoogle(applyFilterAndSort = false)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Project info") },
                                    onClick = {
                                        overflowOpen = false
                                        showProjectInfo = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    onClick = {
                                        overflowOpen = false
                                        onOpenSettings()
                                    }
                                )
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                ErrorBanner(
                    error = state.bannerError,
                    onDismiss = viewModel::dismissBannerError
                )

                if (workbook != null && sheet != null) {
                    // View switch bar (Table | Form)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                selected = viewMode == WorkbookViewMode.TABLE,
                                onClick = { viewModel.setViewMode(WorkbookViewMode.TABLE) },
                                icon = { Icon(Icons.Outlined.GridOn, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                label = { Text("Table") }
                            )
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                selected = viewMode == WorkbookViewMode.FORM,
                                onClick = { viewModel.setViewMode(WorkbookViewMode.FORM) },
                                icon = { Icon(Icons.Outlined.ViewAgenda, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                label = { Text("Form") }
                            )
                        }
                    }

                    // Sheet tabs when multi-sheet
                    if (workbook.sheets.size > 1) {
                        SecondaryScrollableTabRow(
                            selectedTabIndex = state.activeSheetIndex.coerceIn(0, workbook.sheets.lastIndex),
                            edgePadding = 12.dp
                        ) {
                            workbook.sheets.forEachIndexed { idx, s ->
                                Tab(
                                    selected = idx == state.activeSheetIndex,
                                    onClick = { viewModel.setActiveSheet(idx) },
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (s.isHidden) {
                                                Icon(
                                                    imageVector = Icons.Outlined.VisibilityOff,
                                                    contentDescription = "Hidden sheet",
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Status line
                    val total = state.filteredResult.totalDataRows
                    val shown = state.filteredResult.visibleDataRows
                    if (total > 0 || state.hasActiveFilterOrSort) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Showing $shown of $total rows",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (state.hasActiveFilterOrSort) {
                                    TextButton(onClick = viewModel::clearAllFilters) {
                                        Text("Clear filters")
                                    }
                                }
                            }
                        }
                    }

                    // Main view area
                    if (viewMode == WorkbookViewMode.TABLE) {
                        TableScreen(
                            sheet = sheet,
                            date1904 = workbook.date1904,
                            filtered = state.filteredResult,
                            initialScrollRowId = project?.uiState?.scrollRowIdsBySheet?.get(state.activeSheetIndex),
                            headerSelection = state.headerSelection,
                            onScrollRowChanged = { rowId ->
                                viewModel.updateScrollRow(state.activeSheetIndex, rowId)
                            },
                            onTapCellInHeaderSelection = viewModel::tapCellInHeaderSelection,
                            onLongPressRowGutter = { rowIdx -> viewModel.enterHeaderSelection(rowIdx) },
                            onApplyHeaderSelection = viewModel::applyHeaderSelection,
                            onWholeRowHeader = viewModel::selectWholeHeaderRow,
                            onCancelHeaderSelection = viewModel::cancelHeaderSelection,
                            onOpenFilterForColumn = { colIdx -> filterColumnIdx = colIdx },
                            onResizeColumn = viewModel::updateColumnWidth,
                            onShowHint = viewModel::emitSnackbar,
                            modifier = Modifier.weight(1f)
                        )
                    } else if (isExpanded) {
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            FormListScreen(
                                sheet = sheet,
                                date1904 = workbook.date1904,
                                filtered = state.filteredResult,
                                selectedRowId = state.selectedFormRowId,
                                onOpenSetup = { showFormSetup = true },
                                onTapColumnChip = { filterColumnIdx = it },
                                onClearFilters = viewModel::clearAllFilters,
                                onSelectRow = { rowId -> viewModel.selectFormRow(rowId) },
                                onAddRow = viewModel::addBlankRowAndOpen,
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight()
                            )
                            VerticalDivider()
                            val activeRowId = state.selectedFormRowId
                            if (activeRowId != null && sheet.header != null) {
                                FormDetailPane(
                                    sheet = sheet,
                                    sheetIndex = state.activeSheetIndex,
                                    rowId = activeRowId,
                                    date1904 = workbook.date1904,
                                    onCommitCell = { colIdx, newCell ->
                                        viewModel.updateCell(state.activeSheetIndex, activeRowId, colIdx, newCell)
                                    },
                                    onApplyColumnFormat = viewModel::updateColumnFormat,
                                    onShowNotice = viewModel::emitSnackbar,
                                    onFlush = viewModel::flushAutosave,
                                    modifier = Modifier
                                        .weight(0.58f)
                                        .fillMaxHeight()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .weight(0.58f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "Select a card to inspect and edit",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        FormListScreen(
                            sheet = sheet,
                            date1904 = workbook.date1904,
                            filtered = state.filteredResult,
                            selectedRowId = null,
                            onOpenSetup = { showFormSetup = true },
                            onTapColumnChip = { filterColumnIdx = it },
                            onClearFilters = viewModel::clearAllFilters,
                            onSelectRow = { rowId -> onOpenFormDetail(state.activeSheetIndex, rowId) },
                            onAddRow = viewModel::addBlankRowAndOpen,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        LoadingOverlay(
            visible = state.isLoading || state.isBusy,
            message = if (state.isLoading) "Loading workbook…" else state.busyMessage
        )
    }

    // Filter sheet
    val fCol = filterColumnIdx
    if (fCol != null && sheet != null && workbook != null) {
        val headIdx = sheet.header?.headRowIndex ?: -1
        val colName = sheet.rows.getOrNull(headIdx)?.cells?.safeGet(fCol)?.let {
            CellFormatter.formatCell(it, null, isDataRow = false, date1904 = workbook.date1904).text
        }.orEmpty().ifBlank { "Column ${ColumnRef.indexToLetters(fCol)}" }
        val uniqueValues = remember(sheet, fCol) {
            viewModel.collectUniqueValuesForColumn(fCol)
        }
        FilterSheet(
            colIndex = fCol,
            columnTitle = colName,
            columnFormat = sheet.columnFormats[fCol],
            currentFilter = sheet.filters[fCol],
            currentSort = sheet.sort,
            uniqueValuesWithCounts = uniqueValues,
            onApply = { filterSpec, sortSpec ->
                viewModel.updateFilter(fCol, filterSpec)
                viewModel.updateSort(sortSpec)
            },
            onDismiss = { filterColumnIdx = null }
        )
    }

    if (showFormSetup && sheet != null && workbook != null) {
        FormSetupDialog(
            sheet = sheet,
            date1904 = workbook.date1904,
            onConfirm = { headRowIdx, titleCol ->
                viewModel.applyFormSetup(headRowIdx, titleCol)
                showFormSetup = false
            },
            onDismiss = { showFormSetup = false }
        )
    }

    if (showExportSheet && workbook != null) {
        ExportSheet(
            sheetCount = workbook.sheets.size,
            defaultCsvBom = state.settings.csvUtf8BomDefault,
            initialFormat = exportInitialFormat,
            onSaveToDevice = ::launchSaveAs,
            onShare = viewModel::exportAndShare,
            onUploadToGoogleSheets = { applyFilterAndSort ->
                viewModel.uploadToGoogle(applyFilterAndSort)
            },
            onDismiss = { showExportSheet = false }
        )
    }

    if (deleteHiddenConfirm) {
        val hiddenCount = (state.filteredResult.totalDataRows - state.filteredResult.visibleDataRows).coerceAtLeast(0)
        val formulaNote = if (viewModel.sheetHasFormulas()) {
            "\n\nFormulas in this sheet will be turned into their current values."
        } else ""
        ConfirmDialog(
            title = "Delete hidden rows?",
            message = "This will delete $hiddenCount hidden row(s) excluded by the current filters.$formulaNote",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                deleteHiddenConfirm = false
                viewModel.performDeleteHiddenRows()
            },
            onDismiss = { deleteHiddenConfirm = false }
        )
    }

    if (deleteVisibleConfirm) {
        val visCount = state.filteredResult.formVisibleRowIds.size
        val formulaNote = if (viewModel.sheetHasFormulas()) {
            "\n\nFormulas in this sheet will be turned into their current values."
        } else ""
        ConfirmDialog(
            title = "Delete visible rows?",
            message = "This will delete $visCount currently listed row(s).$formulaNote",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                deleteVisibleConfirm = false
                viewModel.performDeleteVisibleRows()
            },
            onDismiss = { deleteVisibleConfirm = false }
        )
    }

    deleteRangeMode?.let { isCol ->
        if (sheet != null) {
            DeleteRangeDialog(
                isColumn = isCol,
                sheet = sheet,
                hasFormulas = viewModel.sheetHasFormulas(),
                onConfirm = { indices ->
                    deleteRangeMode = null
                    if (isCol) viewModel.performDeleteColumns(indices)
                    else viewModel.performDeleteRows(indices)
                },
                onDismiss = { deleteRangeMode = null }
            )
        }
    }

    if (showFidelityDialog) {
        AlertDialog(
            onDismissRequest = { showFidelityDialog = false },
            title = { Text("Before overwriting original .xlsx") },
            text = {
                Text(
                    "xledit keeps values, formulas, formats, colours and merges. Charts, images and conditional formatting in the original file will be lost."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showFidelityDialog = false
                    launchSaveAs(ExportOptions(format = ExportFormat.XLSX, scope = ExportScope.ALL_SHEETS))
                }) {
                    Text("Save a copy instead")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showFidelityDialog = false }) { Text("Cancel") }
                    OutlinedButton(onClick = {
                        showFidelityDialog = false
                        viewModel.requestSaveToSource(acknowledgeLossy = true)
                    }) {
                        Text("Overwrite original")
                    }
                }
            }
        )
    }

    if (showRefreshConfirm) {
        ConfirmDialog(
            title = "Refresh from Google Sheets?",
            message = "Replace local edits with the latest sheet from Google Sheets?",
            confirmLabel = "Replace",
            dismissLabel = "Keep local",
            isDestructive = true,
            onConfirm = {
                showRefreshConfirm = false
                viewModel.refreshFromGoogle()
            },
            onDismiss = { showRefreshConfirm = false }
        )
    }

    if (showRenameDialog && project != null) {
        var nameDraft by rememberSaveable(project.id) { mutableStateOf(project.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename project") },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = nameDraft.isNotBlank(),
                    onClick = {
                        viewModel.renameProject(nameDraft)
                        showRenameDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showProjectInfo && project != null) {
        val sourceDesc = when (val s = project.source) {
            is SourceRef.LocalUri -> "Local file (${if (s.canWrite) "writable" else "read-only"})"
            is SourceRef.GoogleSheet -> "Google Sheet (${s.fileId})"
            SourceRef.None -> "Local working copy"
        }
        AlertDialog(
            onDismissRequest = { showProjectInfo = false },
            title = { Text("Project info") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${project.name}", fontWeight = FontWeight.SemiBold)
                    Text("Source: $sourceDesc")
                    Text("Sheets: ${workbook?.sheets?.size ?: 0}")
                    Text("Active sheet: ${sheet?.name ?: "-"} (${sheet?.rows?.size ?: 0} × ${sheet?.colCount ?: 0})")
                    Text("Status: ${if (project.isModified) "Modified since last save" else "Saved"}")
                }
            },
            confirmButton = {
                TextButton(onClick = { showProjectInfo = false }) { Text("Close") }
            }
        )
    }

    googleUploadedResult?.let { res ->
        AlertDialog(
            onDismissRequest = { googleUploadedResult = null },
            title = { Text(if (res.updatedExisting) "Google Sheet updated" else "Uploaded to Google Sheets") },
            text = {
                Text(
                    if (res.updatedExisting) "Your changes were uploaded back to the linked Google Sheet."
                    else "A new Google Sheet was created in your Google Drive."
                )
            },
            confirmButton = {
                val link = res.webViewLink
                if (!link.isNullOrBlank()) {
                    Button(onClick = {
                        googleUploadedResult = null
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                        }
                    }) {
                        Text("Open in Sheets")
                    }
                } else {
                    TextButton(onClick = { googleUploadedResult = null }) { Text("Done") }
                }
            },
            dismissButton = {
                TextButton(onClick = { googleUploadedResult = null }) { Text("Close") }
            }
        )
    }
}
