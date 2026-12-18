package com.xledit.app.presentation.form

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.core.util.DateSerial
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.CellValue
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.FormatType
import com.xledit.app.domain.model.Sheet
import com.xledit.app.presentation.components.ConfirmDialog
import com.xledit.app.presentation.components.ErrorStateScreen
import com.xledit.app.presentation.workbook.WorkbookViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormDetailScreen(
    projectId: String,
    sheetIndex: Int,
    initialRowId: Long,
    onBack: () -> Unit,
    viewModel: WorkbookViewModel = koinViewModel(parameters = { parametersOf(projectId) })
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var currentRowId by remember(initialRowId) { mutableStateOf(initialRowId) }

    LaunchedEffect(sheetIndex) {
        if (state.activeSheetIndex != sheetIndex && state.workbook != null) {
            viewModel.setActiveSheet(sheetIndex)
        }
    }

    val wb = state.workbook
    val sheet = wb?.sheets?.getOrNull(sheetIndex) ?: state.activeSheet
    if (state.loadError != null) {
        ErrorStateScreen(
            message = state.loadError?.message ?: "Unable to load row.",
            onBack = onBack,
            onRetry = viewModel::load
        )
        return
    }
    if (wb == null || sheet == null) {
        return
    }

    val visibleRowIds = state.filteredResult.formVisibleRowIds
    val currentPosInVisible = visibleRowIds.indexOf(currentRowId)
    val origRowIdx = state.filteredResult.idToIndex[currentRowId]
        ?: sheet.rows.indexOfFirst { it.id == currentRowId }
    val row = sheet.rows.getOrNull(origRowIdx)
    val header = sheet.header

    if (row == null || header == null) {
        ErrorStateScreen(
            message = "This row is no longer available.",
            onBack = onBack
        )
        return
    }

    val titleCell = row.cells.safeGet(header.titleCol) ?: Cell()
    val rowTitle = CellFormatter.formatCell(
        cell = titleCell,
        format = sheet.columnFormats[header.titleCol],
        isDataRow = true,
        date1904 = wb.date1904
    ).text.ifBlank { "(empty)" }

    val prevRowId = if (currentPosInVisible > 0) visibleRowIds[currentPosInVisible - 1] else null
    val nextRowId = if (currentPosInVisible in 0 until visibleRowIds.lastIndex) visibleRowIds[currentPosInVisible + 1] else null

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "Row ${origRowIdx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.flushAutosave()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        enabled = prevRowId != null,
                        onClick = { if (prevRowId != null) currentRowId = prevRowId }
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.NavigateBefore, contentDescription = "Previous row")
                    }
                    IconButton(
                        enabled = nextRowId != null,
                        onClick = { if (nextRowId != null) currentRowId = nextRowId }
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.NavigateNext, contentDescription = "Next row")
                    }
                }
            )
        }
    ) { innerPadding ->
        FormDetailPane(
            sheet = sheet,
            sheetIndex = sheetIndex,
            rowId = currentRowId,
            date1904 = wb.date1904,
            onCommitCell = { colIndex, newCell ->
                viewModel.updateCell(sheetIndex, currentRowId, colIndex, newCell)
            },
            onApplyColumnFormat = { colIndex, format ->
                viewModel.updateColumnFormat(colIndex, format)
            },
            onShowNotice = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            },
            onFlush = viewModel::flushAutosave,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        )
    }
}

@Composable
fun FormDetailPane(
    sheet: Sheet,
    sheetIndex: Int,
    rowId: Long,
    date1904: Boolean,
    onCommitCell: (colIndex: Int, newCell: Cell) -> Unit,
    onApplyColumnFormat: (colIndex: Int, format: ColumnFormat?) -> Unit,
    onShowNotice: (String) -> Unit,
    onFlush: () -> Unit,
    modifier: Modifier = Modifier
) {
    val header = sheet.header ?: return
    val row = sheet.rows.firstOrNull { it.id == rowId } ?: return
    val headRow = sheet.rows.getOrNull(header.headRowIndex)

    val startCol = header.headStartCol.coerceAtLeast(0)
    val endCol = header.headEndCol.coerceAtMost((sheet.colCount - 1).coerceAtLeast(0))
    val cols = if (startCol <= endCol) (startCol..endCol).toList() else emptyList()

    var formatSheetCol by remember { mutableStateOf<Int?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        onFlush()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(cols, key = { "${sheetIndex}_${rowId}_$it" }) { colIdx ->
            val colName = headRow?.cells?.safeGet(colIdx)?.let {
                CellFormatter.formatCell(it, null, isDataRow = false, date1904 = date1904).text
            }.orEmpty().ifBlank { "Column ${ColumnRef.indexToLetters(colIdx)}" }

            val cell = row.cells.safeGet(colIdx) ?: Cell()
            val fmt = sheet.columnFormats[colIdx]

            FieldEditor(
                rowId = rowId,
                colIndex = colIdx,
                columnName = colName,
                cell = cell,
                format = fmt,
                date1904 = date1904,
                onCommit = { newCell -> onCommitCell(colIdx, newCell) },
                onOpenFormatSheet = { formatSheetCol = colIdx },
                onRevertedInvalid = { onShowNotice("Reverted invalid value in $colName") }
            )
        }
    }

    formatSheetCol?.let { colIdx ->
        val colName = headRow?.cells?.safeGet(colIdx)?.let {
            CellFormatter.formatCell(it, null, isDataRow = false, date1904 = date1904).text
        }.orEmpty().ifBlank { "Column ${ColumnRef.indexToLetters(colIdx)}" }
        val sampleCell = row.cells.safeGet(colIdx) ?: Cell()
        FieldFormatSheet(
            colIndex = colIdx,
            columnName = colName,
            sampleCell = sampleCell,
            currentFormat = sheet.columnFormats[colIdx],
            date1904 = date1904,
            onApply = { fmt -> onApplyColumnFormat(colIdx, fmt) },
            onDismiss = { formatSheetCol = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FieldEditor(
    rowId: Long,
    colIndex: Int,
    columnName: String,
    cell: Cell,
    format: ColumnFormat?,
    date1904: Boolean,
    onCommit: (Cell) -> Unit,
    onOpenFormatSheet: () -> Unit,
    onRevertedInvalid: () -> Unit
) {
    val formatted = remember(cell, format, date1904) {
        CellFormatter.formatCell(cell, format, isDataRow = true, date1904 = date1904)
    }

    var isEditing by remember(rowId, colIndex) { mutableStateOf(false) }
    var showDatePicker by remember(rowId, colIndex) { mutableStateOf(false) }
    var showFormulaConfirm by remember(rowId, colIndex) { mutableStateOf(false) }
    var formulaConfirmedOnce by remember(rowId, colIndex) { mutableStateOf(false) }
    var errorMessage by remember(rowId, colIndex) { mutableStateOf<String?>(null) }

    var draft by remember(rowId, colIndex, formatted.text) {
        mutableStateOf(
            TextFieldValue(
                text = formatted.text,
                selection = TextRange(formatted.text.length)
            )
        )
    }

    val isDateColumn = format?.type == FormatType.DATE ||
        (format?.type == FormatType.CUSTOM && !format.customPattern.isNullOrBlank() &&
            DateSerial.isDatePattern(format.customPattern))

    fun tryCommitCurrentDraft(): Boolean {
        val parsedValue = CellFormatter.parseEditedValue(
            input = draft.text,
            format = format,
            previousValue = cell.value,
            date1904 = date1904
        )
        if (parsedValue == null) {
            errorMessage = when {
                format?.type == FormatType.INTEGER -> "Enter a whole number"
                isDateColumn -> "Enter a valid date"
                else -> "Invalid value"
            }
            return false
        }
        errorMessage = null
        val newCell = Cell(value = parsedValue, formula = null)
        if (newCell != cell) {
            onCommit(newCell)
        }
        return true
    }

    // 600 ms typing debounce commit
    LaunchedEffect(isEditing, draft.text) {
        if (!isEditing) return@LaunchedEffect
        delay(600L)
        if (draft.text != formatted.text) {
            tryCommitCurrentDraft()
        }
    }

    // Flush or revert on leaving composition / switching rows
    DisposableEffect(rowId, colIndex) {
        onDispose {
            if (isEditing && draft.text != formatted.text) {
                val ok = tryCommitCurrentDraft()
                if (!ok) {
                    onRevertedInvalid()
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = columnName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (formatted.hasWarning && !isEditing) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = "Value does not match column format",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            IconButton(
                onClick = onOpenFormatSheet,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Format $columnName",
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (!isEditing) {
            val bgColor = format?.highlightArgb?.let { Color(it) }
                ?: MaterialTheme.colorScheme.surfaceContainerLow
            val txtColor = format?.textColorArgb?.let { Color(it) }
                ?: MaterialTheme.colorScheme.onSurface

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(bgColor)
                    .border(
                        width = 1.dp,
                        color = if (errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .combinedClickable(
                        onClick = {
                            if (cell.formula != null && !formulaConfirmedOnce) {
                                showFormulaConfirm = true
                            } else if (isDateColumn) {
                                showDatePicker = true
                            } else {
                                draft = TextFieldValue(formatted.text, TextRange(formatted.text.length))
                                isEditing = true
                            }
                        },
                        onLongClick = onOpenFormatSheet
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatted.text.ifEmpty { "Tap to edit" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (formatted.text.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f) else txtColor,
                        modifier = Modifier.weight(1f)
                    )
                    if (isDateColumn) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Outlined.CalendarMonth,
                            contentDescription = "Pick date",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        } else {
            val focusRequester = remember { FocusRequester() }
            var hadFocus by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }

            OutlinedTextField(
                value = draft,
                onValueChange = { next ->
                    draft = next
                    if (errorMessage != null) {
                        val valid = CellFormatter.parseEditedValue(
                            next.text,
                            format,
                            cell.value,
                            date1904
                        ) != null
                        if (valid) errorMessage = null
                    }
                },
                minLines = 1,
                isError = errorMessage != null,
                supportingText = {
                    if (errorMessage != null) Text(errorMessage.orEmpty())
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (format?.type == FormatType.INTEGER) KeyboardType.Number else KeyboardType.Text,
                    imeAction = if (format?.type == FormatType.INTEGER || isDateColumn) ImeAction.Done else ImeAction.Default
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (tryCommitCurrentDraft()) {
                            isEditing = false
                        }
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            hadFocus = true
                        } else if (hadFocus) {
                            if (tryCommitCurrentDraft()) {
                                isEditing = false
                            } else {
                                draft = TextFieldValue(formatted.text, TextRange(formatted.text.length))
                                errorMessage = null
                                isEditing = false
                                onRevertedInvalid()
                            }
                        }
                    }
            )
        }
    }

    if (showFormulaConfirm) {
        ConfirmDialog(
            title = "Replace formula?",
            message = "This cell has a formula (=${cell.formula}). Editing it will replace the formula with a value.",
            confirmLabel = "Edit value",
            onConfirm = {
                formulaConfirmedOnce = true
                showFormulaConfirm = false
                if (isDateColumn) showDatePicker = true
                else {
                    draft = TextFieldValue(formatted.text, TextRange(formatted.text.length))
                    isEditing = true
                }
            },
            onDismiss = { showFormulaConfirm = false }
        )
    }

    if (showDatePicker) {
        val initialMillis = remember(cell.value, date1904) {
            val localDate = when (val v = cell.value) {
                is CellValue.Num -> DateSerial.serialToLocalDate(v.d, date1904)
                is CellValue.Text -> DateSerial.parseUserDate(v.s, format?.datePattern)
                else -> null
            }
            localDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = pickerState.selectedDateMillis
                        if (millis != null) {
                            val pickedDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            val serial = DateSerial.localDateToSerial(pickedDate, date1904)
                            onCommit(Cell(CellValue.Num(serial), formula = null))
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showDatePicker = false
                            draft = TextFieldValue(formatted.text, TextRange(formatted.text.length))
                            isEditing = true
                        }
                    ) {
                        Text("Type manually")
                    }
                    TextButton(onClick = { showDatePicker = false }) {
                        Text("Cancel")
                    }
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}
