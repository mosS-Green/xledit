package com.xledit.app.presentation.form

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.FilteredSheetResult
import com.xledit.app.domain.model.HeaderConfig
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.SortDirection

@Composable
fun FormSetupDialog(
    sheet: Sheet,
    date1904: Boolean,
    onConfirm: (headRowIndex: Int, titleCol: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val maxRows = sheet.rows.size.coerceAtLeast(1)
    val maxCols = sheet.colCount.coerceAtLeast(1)
    val existing = sheet.header

    var headRowText by rememberSaveable(sheet.name) {
        mutableStateOf(((existing?.headRowIndex ?: 0) + 1).toString())
    }
    var titleColText by rememberSaveable(sheet.name) {
        mutableStateOf(((existing?.titleCol ?: 0) + 1).toString())
    }

    val parsedHeadRow = headRowText.trim().toIntOrNull()?.let { it - 1 }
    val parsedTitleCol = ColumnRef.parseColInput(titleColText)
    val headValid = parsedHeadRow != null && parsedHeadRow in 0 until maxRows
    val titleValid = parsedTitleCol != null && parsedTitleCol in 0 until maxCols

    val previewHeaders = remember(parsedHeadRow, sheet.rows.size, sheet.colCount) {
        if (parsedHeadRow == null || parsedHeadRow !in sheet.rows.indices) {
            ""
        } else {
            val row = sheet.rows[parsedHeadRow]
            (0 until minOf(sheet.colCount, 6)).mapNotNull { c ->
                val txt = CellFormatter.formatCell(
                    row.cells.safeGet(c) ?: Cell(),
                    null,
                    isDataRow = false,
                    date1904 = date1904
                ).text.trim()
                txt.ifEmpty { "Col ${ColumnRef.indexToLetters(c)}" }
            }.joinToString(", ")
        }
    }

    val sampleTitle = remember(parsedHeadRow, parsedTitleCol, sheet.rows.size) {
        if (parsedHeadRow == null || parsedTitleCol == null) ""
        else {
            val sampleRow = sheet.rows.getOrNull(parsedHeadRow + 1)
            if (sampleRow == null) "(no data rows below header)"
            else CellFormatter.formatCell(
                sampleRow.cells.safeGet(parsedTitleCol) ?: Cell(),
                sheet.columnFormats[parsedTitleCol],
                isDataRow = true,
                date1904 = date1904
            ).text.ifBlank { "(empty)" }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Form view setup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = headRowText,
                    onValueChange = { input ->
                        if (input.all { it.isDigit() }) headRowText = input
                    },
                    label = { Text("Head row number (1–$maxRows)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = headRowText.isNotEmpty() && !headValid,
                    supportingText = {
                        if (!headValid) Text("Enter a row number between 1 and $maxRows")
                        else if (previewHeaders.isNotEmpty()) Text("Headers: $previewHeaders")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = titleColText,
                    onValueChange = { titleColText = it },
                    label = { Text("Title column (1–$maxCols or A–${ColumnRef.indexToLetters(maxCols - 1)})") },
                    singleLine = true,
                    isError = titleColText.isNotEmpty() && !titleValid,
                    supportingText = {
                        if (!titleValid) Text("Enter a valid column number or letter")
                        else if (sampleTitle.isNotEmpty()) Text("Sample title: $sampleTitle")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = headValid && titleValid,
                onClick = {
                    if (parsedHeadRow != null && parsedTitleCol != null) {
                        onConfirm(parsedHeadRow, parsedTitleCol)
                    }
                }
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun HeaderChipsRow(
    sheet: Sheet,
    header: HeaderConfig,
    date1904: Boolean,
    hasActiveFilterOrSort: Boolean,
    onTapColumnChip: (colIndex: Int) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val headRow = sheet.rows.getOrNull(header.headRowIndex)
    val startCol = header.headStartCol.coerceAtLeast(0)
    val endCol = header.headEndCol.coerceAtMost((sheet.colCount - 1).coerceAtLeast(0))
    val cols = if (startCol <= endCol) (startCol..endCol).toList() else emptyList()

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasActiveFilterOrSort) {
            item(key = "clear_chip") {
                FilterChip(
                    selected = false,
                    onClick = onClearAll,
                    label = { Text("Clear") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = "Clear filters and sort",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }
        items(cols, key = { it }) { colIdx ->
            val rawHead = headRow?.cells?.safeGet(colIdx)?.let {
                CellFormatter.formatCell(it, null, isDataRow = false, date1904 = date1904).text
            }.orEmpty()
            val labelText = rawHead.ifBlank { "Column ${ColumnRef.indexToLetters(colIdx)}" }
            val isFiltered = sheet.filters.containsKey(colIdx)
            val sortDir = if (sheet.sort?.columnIndex == colIdx) sheet.sort.direction else null

            FilterChip(
                selected = isFiltered,
                onClick = { onTapColumnChip(colIdx) },
                label = { Text(labelText, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = when {
                    sortDir == SortDirection.ASC -> {
                        { Icon(Icons.Outlined.ArrowUpward, contentDescription = "Sorted ascending", modifier = Modifier.size(16.dp)) }
                    }
                    sortDir == SortDirection.DESC -> {
                        { Icon(Icons.Outlined.ArrowDownward, contentDescription = "Sorted descending", modifier = Modifier.size(16.dp)) }
                    }
                    isFiltered -> {
                        {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                            ) {}
                        }
                    }
                    else -> null
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    }
}

@Composable
fun FormListScreen(
    sheet: Sheet,
    date1904: Boolean,
    filtered: FilteredSheetResult,
    selectedRowId: Long?,
    onOpenSetup: () -> Unit,
    onTapColumnChip: (colIndex: Int) -> Unit,
    onClearFilters: () -> Unit,
    onSelectRow: (rowId: Long) -> Unit,
    onAddRow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val header = sheet.header
    if (header == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Set up Form view", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Choose which row holds your column headers and which column provides card titles.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onOpenSetup) {
                    Text("Configure headers")
                }
            }
        }
        return
    }

    val listState = remember(sheet.name) { LazyListState() }
    val hasActive = sheet.filters.isNotEmpty() || sheet.sort != null

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            HeaderChipsRow(
                sheet = sheet,
                header = header,
                date1904 = date1904,
                hasActiveFilterOrSort = hasActive,
                onTapColumnChip = onTapColumnChip,
                onClearAll = onClearFilters
            )

            if (filtered.formVisibleRowIds.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (hasActive) "No rows match your filters" else "No data rows below the header",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (hasActive) {
                            OutlinedButton(onClick = onClearFilters) {
                                Text("Clear filters")
                            }
                        } else {
                            Button(onClick = onAddRow) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add row")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = filtered.formVisibleRowIds,
                        key = { it },
                        contentType = { "form_row_card" }
                    ) { rowId ->
                        val origIdx = filtered.idToIndex[rowId] ?: return@items
                        val row = sheet.rows.getOrNull(origIdx) ?: return@items
                        val titleCell = row.cells.safeGet(header.titleCol) ?: Cell()
                        val titleFmt = sheet.columnFormats[header.titleCol]
                        val titleText = CellFormatter.formatCell(
                            cell = titleCell,
                            format = titleFmt,
                            isDataRow = true,
                            date1904 = date1904
                        ).text
                        val isSelected = selectedRowId == rowId

                        CardRow(
                            title = titleText,
                            rowNumber = origIdx + 1,
                            selected = isSelected,
                            onClick = { onSelectRow(rowId) }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onAddRow,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(Icons.Outlined.Add, contentDescription = "Add row")
        }
    }
}

@Composable
fun CardRow(
    title: String,
    rowNumber: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth()
    ) {
        Surface(
            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
            border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (title.isBlank()) {
                    Text(
                        text = "(empty)",
                        style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Text(
                        text = "Row $rowNumber",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
