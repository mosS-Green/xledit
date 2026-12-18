package com.xledit.app.presentation.table

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.FilteredSheetResult
import com.xledit.app.domain.model.Row as SheetRow
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.SortDirection
import com.xledit.app.presentation.components.EmptySpreadsheetIllustration
import com.xledit.app.presentation.workbook.HeaderSelectionState
import kotlinx.coroutines.flow.distinctUntilChanged

private data class CellInspectTarget(
    val rowNumber: Int,
    val colIndex: Int,
    val displayText: String,
    val formula: String?
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TableScreen(
    sheet: Sheet,
    date1904: Boolean,
    filtered: FilteredSheetResult,
    initialScrollRowId: Long?,
    headerSelection: HeaderSelectionState,
    onScrollRowChanged: (Long) -> Unit,
    onTapCellInHeaderSelection: (rowIndex: Int, colIndex: Int) -> Unit,
    onLongPressRowGutter: (rowIndex: Int) -> Unit,
    onApplyHeaderSelection: () -> Unit,
    onWholeRowHeader: () -> Unit,
    onCancelHeaderSelection: () -> Unit,
    onOpenFilterForColumn: (colIndex: Int) -> Unit,
    onResizeColumn: (colIndex: Int, widthDp: Float) -> Unit,
    onShowHint: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (sheet.rows.isEmpty() || sheet.colCount == 0) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(32.dp)
            ) {
                EmptySpreadsheetIllustration()
                Text("This sheet is empty", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Switch to another sheet tab or add rows in Form view.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val hScroll = rememberScrollState()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val bodyTextStyle = MaterialTheme.typography.bodyMedium

    // Compute auto widths once per sheet structure (first 200 non-empty cells per column)
    val autoWidthsDp = remember(sheet.name, sheet.colCount, sheet.rows.size) {
        val widths = FloatArray(sheet.colCount) { 100f }
        for (c in 0 until sheet.colCount) {
            val stored = sheet.colWidths.getOrNull(c)
            if (stored != null) {
                widths[c] = stored.coerceIn(72f, 280f)
            } else {
                var maxPx = 0
                var sampled = 0
                for (rIdx in sheet.rows.indices) {
                    val cell = sheet.rows[rIdx].cells.safeGet(c) ?: continue
                    val fmt = sheet.columnFormats[c]
                    val headIdx = sheet.header?.headRowIndex ?: -1
                    val text = CellFormatter.formatCell(
                        cell = cell,
                        format = fmt,
                        isDataRow = headIdx < 0 || rIdx > headIdx,
                        date1904 = date1904
                    ).text
                    if (text.isNotEmpty()) {
                        val measured = textMeasurer.measure(
                            text = text.take(80),
                            style = bodyTextStyle,
                            maxLines = 1
                        ).size.width
                        if (measured > maxPx) maxPx = measured
                        sampled++
                        if (sampled >= 200) break
                    }
                }
                val dpVal = with(density) { maxPx.toDp().value } + 28f
                widths[c] = dpVal.coerceIn(72f, 280f)
            }
        }
        widths
    }

    val liveWidthOverrides = remember(sheet.name, sheet.colCount) { mutableStateMapOf<Int, Float>() }
    fun colWidthDp(col: Int): Dp {
        val w = liveWidthOverrides[col] ?: sheet.colWidths.getOrNull(col) ?: autoWidthsDp.getOrElse(col) { 110f }
        return w.dp
    }

    // Build merge lookup: hidden merged cells (not top-left) map to Unit
    val hiddenMergedCoords = remember(sheet.merges) {
        val set = HashSet<Pair<Int, Int>>()
        for (m in sheet.merges) {
            for (r in m.startRow..m.endRow) {
                for (c in m.startCol..m.endCol) {
                    if (r != m.startRow || c != m.startCol) {
                        set.add(r to c)
                    }
                }
            }
        }
        set
    }

    val rowIdToOrigIndex = filtered.idToIndex
    val headRowIndex = sheet.header?.headRowIndex ?: -1
    val hasValidHeader = headRowIndex in sheet.rows.indices

    val rowsAboveHeader = remember(filtered.tableVisibleRowIds, headRowIndex) {
        if (!hasValidHeader) emptyList()
        else filtered.tableVisibleRowIds.filter { id ->
            val idx = rowIdToOrigIndex[id] ?: -1
            idx in 0 until headRowIndex
        }
    }
    val headerRowId = remember(filtered.tableVisibleRowIds, headRowIndex) {
        if (!hasValidHeader) null
        else sheet.rows.getOrNull(headRowIndex)?.id
    }
    val dataRowIds = remember(filtered.tableVisibleRowIds, headRowIndex) {
        if (!hasValidHeader) filtered.tableVisibleRowIds
        else filtered.tableVisibleRowIds.filter { id ->
            val idx = rowIdToOrigIndex[id] ?: -1
            idx > headRowIndex
        }
    }

    val listState = remember(sheet.name) {
        val initialIdx = if (initialScrollRowId != null) {
            filtered.tableVisibleRowIds.indexOf(initialScrollRowId).coerceAtLeast(0)
        } else 0
        LazyListState(firstVisibleItemIndex = initialIdx)
    }

    LaunchedEffect(listState, filtered.tableVisibleRowIds) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstIdx ->
                val id = filtered.tableVisibleRowIds.getOrNull(firstIdx)
                if (id != null) onScrollRowChanged(id)
            }
    }

    var inspectTarget by remember { mutableStateOf<CellInspectTarget?>(null) }
    var shownReadOnlyHint by rememberSaveable { mutableStateOf(false) }

    val gutterWidth = 52.dp
    val rowHeight = 42.dp
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Column(modifier = modifier.fillMaxSize()) {
        if (headerSelection.active) {
            HeaderSelectionBar(
                state = headerSelection,
                onApply = onApplyHeaderSelection,
                onWholeRow = onWholeRowHeader,
                onCancel = onCancelHeaderSelection
            )
        }

        // Top column-letter strip (A, B, C...) pinned at top, synced horizontally
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(0.5.dp, borderColor)
        ) {
            Box(
                modifier = Modifier
                    .width(gutterWidth)
                    .fillMaxHeight()
                    .border(0.5.dp, borderColor),
                contentAlignment = Alignment.Center
            ) {
                Text("#", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(hScroll)
            ) {
                for (c in 0 until sheet.colCount) {
                    val wDp = colWidthDp(c)
                    var dragStartWidth by remember(c) { mutableFloatStateOf(wDp.value) }
                    Box(
                        modifier = Modifier
                            .width(wDp)
                            .fillMaxHeight()
                            .border(0.5.dp, borderColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ColumnRef.indexToLetters(c),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // Column resize drag handle
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(14.dp)
                                .fillMaxHeight()
                                .pointerInput(c) {
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            dragStartWidth = liveWidthOverrides[c]
                                                ?: sheet.colWidths.getOrNull(c)
                                                ?: autoWidthsDp.getOrElse(c) { 110f }
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val deltaDp = with(density) { dragAmount.toDp().value }
                                            dragStartWidth = (dragStartWidth + deltaDp).coerceIn(56f, 420f)
                                            liveWidthOverrides[c] = dragStartWidth
                                        },
                                        onDragEnd = {
                                            val finalW = liveWidthOverrides[c] ?: dragStartWidth
                                            onResizeColumn(c, finalW)
                                        }
                                    )
                                }
                        )
                    }
                }
            }
        }

        // Grid body
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            if (rowsAboveHeader.isNotEmpty()) {
                items(rowsAboveHeader, key = { it }) { rowId ->
                    val origIdx = rowIdToOrigIndex[rowId] ?: return@items
                    val row = sheet.rows.getOrNull(origIdx) ?: return@items
                    TableDataRow(
                        row = row,
                        origRowIndex = origIdx,
                        sheet = sheet,
                        date1904 = date1904,
                        isHeaderRow = false,
                        isDataRow = false,
                        gutterWidth = gutterWidth,
                        rowHeight = rowHeight,
                        borderColor = borderColor,
                        hScroll = hScroll,
                        colWidthDp = ::colWidthDp,
                        hiddenMergedCoords = hiddenMergedCoords,
                        headerSelection = headerSelection,
                        onLongPressGutter = { onLongPressRowGutter(origIdx) },
                        onTapCell = { colIdx, text, formula ->
                            if (headerSelection.active) {
                                onTapCellInHeaderSelection(origIdx, colIdx)
                            } else {
                                inspectTarget = CellInspectTarget(origIdx + 1, colIdx, text, formula)
                            }
                        },
                        onLongPressCell = {
                            if (!shownReadOnlyHint) {
                                shownReadOnlyHint = true
                                onShowHint("Edit rows in Form view")
                            }
                        },
                        onTapFilter = {}
                    )
                }
            }

            if (headerRowId != null && hasValidHeader) {
                stickyHeader(key = "sticky_header_$headerRowId") {
                    val row = sheet.rows.getOrNull(headRowIndex)
                    if (row != null) {
                        TableDataRow(
                            row = row,
                            origRowIndex = headRowIndex,
                            sheet = sheet,
                            date1904 = date1904,
                            isHeaderRow = true,
                            isDataRow = false,
                            gutterWidth = gutterWidth,
                            rowHeight = rowHeight,
                            borderColor = borderColor,
                            hScroll = hScroll,
                            colWidthDp = ::colWidthDp,
                            hiddenMergedCoords = hiddenMergedCoords,
                            headerSelection = headerSelection,
                            onLongPressGutter = { onLongPressRowGutter(headRowIndex) },
                            onTapCell = { colIdx, text, formula ->
                                if (headerSelection.active) {
                                    onTapCellInHeaderSelection(headRowIndex, colIdx)
                                } else {
                                    inspectTarget = CellInspectTarget(headRowIndex + 1, colIdx, text, formula)
                                }
                            },
                            onLongPressCell = {},
                            onTapFilter = onOpenFilterForColumn
                        )
                    }
                }
            }

            items(dataRowIds, key = { it }) { rowId ->
                val origIdx = rowIdToOrigIndex[rowId] ?: return@items
                val row = sheet.rows.getOrNull(origIdx) ?: return@items
                TableDataRow(
                    row = row,
                    origRowIndex = origIdx,
                    sheet = sheet,
                    date1904 = date1904,
                    isHeaderRow = false,
                    isDataRow = true,
                    gutterWidth = gutterWidth,
                    rowHeight = rowHeight,
                    borderColor = borderColor,
                    hScroll = hScroll,
                    colWidthDp = ::colWidthDp,
                    hiddenMergedCoords = hiddenMergedCoords,
                    headerSelection = headerSelection,
                    onLongPressGutter = { onLongPressRowGutter(origIdx) },
                    onTapCell = { colIdx, text, formula ->
                        if (headerSelection.active) {
                            onTapCellInHeaderSelection(origIdx, colIdx)
                        } else {
                            inspectTarget = CellInspectTarget(origIdx + 1, colIdx, text, formula)
                        }
                    },
                    onLongPressCell = {
                        if (!shownReadOnlyHint) {
                            shownReadOnlyHint = true
                            onShowHint("Edit rows in Form view")
                        }
                    },
                    onTapFilter = {}
                )
            }
        }
    }

    inspectTarget?.let { target ->
        CellDetailSheet(
            target = target,
            onDismiss = { inspectTarget = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TableDataRow(
    row: SheetRow,
    origRowIndex: Int,
    sheet: Sheet,
    date1904: Boolean,
    isHeaderRow: Boolean,
    isDataRow: Boolean,
    gutterWidth: Dp,
    rowHeight: Dp,
    borderColor: Color,
    hScroll: androidx.compose.foundation.ScrollState,
    colWidthDp: (Int) -> Dp,
    hiddenMergedCoords: Set<Pair<Int, Int>>,
    headerSelection: HeaderSelectionState,
    onLongPressGutter: () -> Unit,
    onTapCell: (colIndex: Int, displayText: String, formula: String?) -> Unit,
    onLongPressCell: () -> Unit,
    onTapFilter: (colIndex: Int) -> Unit
) {
    val defaultBg = if (isHeaderRow) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surface
    }
    val headerCfg = sheet.header

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .background(defaultBg)
    ) {
        // Sticky left row-number gutter
        Box(
            modifier = Modifier
                .width(gutterWidth)
                .fillMaxHeight()
                .background(
                    if (isHeaderRow) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow
                )
                .border(0.5.dp, borderColor)
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPressGutter
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${origRowIndex + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = if (isHeaderRow) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontWeight = if (isHeaderRow) FontWeight.Bold else FontWeight.Medium
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(hScroll)
        ) {
            for (c in 0 until sheet.colCount) {
                val isHiddenMerge = (origRowIndex to c) in hiddenMergedCoords
                val cell = if (isHiddenMerge) Cell() else (row.cells.safeGet(c) ?: Cell())
                val fmt = if (isDataRow) sheet.columnFormats[c] else null
                val formatted = CellFormatter.formatCell(
                    cell = cell,
                    format = fmt,
                    isDataRow = isDataRow,
                    date1904 = date1904
                )

                val isSelectedForHeader = headerSelection.active &&
                    headerSelection.startRow == origRowIndex &&
                    headerSelection.startCol != null &&
                    headerSelection.endCol != null &&
                    c in headerSelection.startCol..headerSelection.endCol

                val cellBg = when {
                    isSelectedForHeader -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    isHeaderRow -> MaterialTheme.colorScheme.surfaceContainerHighest
                    fmt?.highlightArgb != null -> Color(fmt.highlightArgb)
                    else -> MaterialTheme.colorScheme.surface
                }
                val textColor = when {
                    isSelectedForHeader -> MaterialTheme.colorScheme.onPrimaryContainer
                    !isHeaderRow && fmt?.textColorArgb != null -> Color(fmt.textColorArgb)
                    else -> MaterialTheme.colorScheme.onSurface
                }

                val showFilterArrow = isHeaderRow &&
                    !headerSelection.active &&
                    headerCfg != null &&
                    c in headerCfg.headStartCol..headerCfg.headEndCol
                val isFiltered = showFilterArrow && sheet.filters.containsKey(c)
                val sortDir = if (showFilterArrow && sheet.sort?.columnIndex == c) sheet.sort.direction else null

                Row(
                    modifier = Modifier
                        .width(colWidthDp(c))
                        .fillMaxHeight()
                        .background(cellBg)
                        .border(0.5.dp, borderColor)
                        .combinedClickable(
                            onClick = { onTapCell(c, formatted.text, cell.formula) },
                            onLongClick = onLongPressCell
                        )
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatted.text,
                        style = if (isHeaderRow) {
                            MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (showFilterArrow) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clickable { onTapFilter(c) },
                            contentAlignment = Alignment.Center
                        ) {
                            val icon = when {
                                isFiltered -> Icons.Outlined.FilterAlt
                                sortDir == SortDirection.ASC -> Icons.Outlined.ArrowUpward
                                sortDir == SortDirection.DESC -> Icons.Outlined.ArrowDownward
                                else -> Icons.Outlined.ArrowDropDown
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = "Filter or sort column ${ColumnRef.indexToLetters(c)}",
                                tint = if (isFiltered || sortDir != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderSelectionBar(
    state: HeaderSelectionState,
    onApply: () -> Unit,
    onWholeRow: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val status = when {
                state.startRow == null -> "Tap first header cell, then last in the same row"
                state.startCol != null && state.endCol != null -> {
                    "Row ${state.startRow + 1}: ${ColumnRef.indexToLetters(state.startCol)}–${ColumnRef.indexToLetters(state.endCol)}"
                }
                else -> "Row ${state.startRow + 1} selected"
            }
            Text(text = status, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = state.startRow != null, onClick = onApply) {
                    Text("Apply")
                }
                OutlinedButton(onClick = onWholeRow) {
                    Text("Whole row")
                }
                TextButton(onClick = onCancel) {
                    Text("Cancel")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CellDetailSheet(
    target: CellInspectTarget,
    onDismiss: () -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cell ${ColumnRef.indexToLetters(target.colIndex)}${target.rowNumber}",
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(target.displayText))
                        onDismiss()
                    }
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy")
                }
            }
            SelectionContainer {
                Text(
                    text = target.displayText.ifEmpty { "(empty)" },
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            if (!target.formula.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "Formula: =${target.formula}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
