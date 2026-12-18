package com.xledit.app.domain.engine

import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.HeaderConfig
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.Workbook

sealed interface UndoAction {
    val label: String
    val sheetIndex: Int
    val estimatedBytes: Long

    data class CellEdit(
        override val sheetIndex: Int,
        val rowId: Long,
        val colIndex: Int,
        val oldCell: Cell,
        val newCell: Cell,
        override val label: String = "Edit cell"
    ) : UndoAction {
        override val estimatedBytes: Long get() = 128L
    }

    data class ColumnFormatEdit(
        override val sheetIndex: Int,
        val colIndex: Int,
        val oldFormat: ColumnFormat?,
        val newFormat: ColumnFormat?,
        override val label: String = "Format column"
    ) : UndoAction {
        override val estimatedBytes: Long get() = 128L
    }

    data class HeaderEdit(
        override val sheetIndex: Int,
        val oldHeader: HeaderConfig?,
        val newHeader: HeaderConfig?,
        override val label: String = "Update headers"
    ) : UndoAction {
        override val estimatedBytes: Long get() = 96L
    }

    data class RowAdded(
        override val sheetIndex: Int,
        val row: Row,
        val index: Int,
        override val label: String = "Add row"
    ) : UndoAction {
        override val estimatedBytes: Long get() = (row.cells.size * 32L).coerceAtLeast(128L)
    }

    data class RowsDeleted(
        override val sheetIndex: Int,
        val deletedEntries: List<Pair<Int, Row>>,
        val oldSheetMeta: SheetMetaSnapshot,
        val newSheetMeta: SheetMetaSnapshot,
        val strippedFormulas: Map<Pair<Long, Int>, String>,
        override val label: String
    ) : UndoAction {
        override val estimatedBytes: Long
            get() = deletedEntries.sumOf { (_, row) -> (row.cells.size * 32L).coerceAtLeast(64L) } +
                strippedFormulas.size * 48L
    }

    data class ColumnsDeleted(
        override val sheetIndex: Int,
        val deletedColumns: List<DeletedColumnData>,
        val oldSheetMeta: SheetMetaSnapshot,
        val newSheetMeta: SheetMetaSnapshot,
        val strippedFormulas: Map<Pair<Long, Int>, String>,
        override val label: String
    ) : UndoAction {
        override val estimatedBytes: Long
            get() = deletedColumns.sumOf { (it.cells.size * 32L).coerceAtLeast(64L) } +
                strippedFormulas.size * 48L
    }
}

data class SheetMetaSnapshot(
    val colCount: Int,
    val colWidths: List<Float?>,
    val merges: List<com.xledit.app.domain.model.CellRange>,
    val header: HeaderConfig?,
    val columnFormats: Map<Int, ColumnFormat>,
    val filters: Map<Int, com.xledit.app.domain.model.FilterSpec>,
    val sort: com.xledit.app.domain.model.SortSpec?
) {
    companion object {
        fun from(sheet: Sheet) = SheetMetaSnapshot(
            colCount = sheet.colCount,
            colWidths = sheet.colWidths,
            merges = sheet.merges,
            header = sheet.header,
            columnFormats = sheet.columnFormats,
            filters = sheet.filters,
            sort = sheet.sort
        )
    }

    fun applyTo(sheet: Sheet): Sheet = sheet.copy(
        colCount = colCount,
        colWidths = colWidths,
        merges = merges,
        header = header,
        columnFormats = columnFormats,
        filters = filters,
        sort = sort
    )
}

data class DeletedColumnData(
    val oldColIndex: Int,
    val cells: List<Cell>
)

class UndoHistory(
    private val maxEntries: Int = 50,
    private val maxBytes: Long = 50L * 1024L * 1024L
) {
    private val undoStack = ArrayDeque<UndoAction>()
    private val redoStack = ArrayDeque<UndoAction>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoLabel: String? get() = undoStack.lastOrNull()?.label
    val redoLabel: String? get() = redoStack.lastOrNull()?.label

    fun push(action: UndoAction) {
        undoStack.addLast(action)
        redoStack.clear()
        trim()
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    fun popUndo(): UndoAction? {
        if (undoStack.isEmpty()) return null
        val action = undoStack.removeLast()
        redoStack.addLast(action)
        return action
    }

    fun popRedo(): UndoAction? {
        if (redoStack.isEmpty()) return null
        val action = redoStack.removeLast()
        undoStack.addLast(action)
        trim()
        return action
    }

    private fun trim() {
        while (undoStack.size > maxEntries) {
            undoStack.removeFirst()
        }
        var total = undoStack.sumOf { it.estimatedBytes }
        while (total > maxBytes && undoStack.size > 1) {
            val removed = undoStack.removeFirst()
            total -= removed.estimatedBytes
        }
    }

    companion object {
        fun applyUndo(workbook: Workbook, action: UndoAction): Workbook =
            applyDirection(workbook, action, isUndo = true)

        fun applyRedo(workbook: Workbook, action: UndoAction): Workbook =
            applyDirection(workbook, action, isUndo = false)

        private fun applyDirection(workbook: Workbook, action: UndoAction, isUndo: Boolean): Workbook {
            val sheet = workbook.sheets.getOrNull(action.sheetIndex) ?: return workbook
            val updatedSheet = when (action) {
                is UndoAction.CellEdit -> {
                    val targetCell = if (isUndo) action.oldCell else action.newCell
                    val rowIdx = sheet.rows.indexOfFirst { it.id == action.rowId }
                    if (rowIdx < 0) sheet
                    else {
                        val row = sheet.rows[rowIdx]
                        val newCells = row.cells.toMutableList()
                        while (newCells.size <= action.colIndex) newCells.add(Cell())
                        newCells[action.colIndex] = targetCell
                        val newRows = sheet.rows.toMutableList()
                        newRows[rowIdx] = row.copy(cells = newCells)
                        sheet.copy(rows = newRows)
                    }
                }
                is UndoAction.ColumnFormatEdit -> {
                    val targetFmt = if (isUndo) action.oldFormat else action.newFormat
                    val mutable = sheet.columnFormats.toMutableMap()
                    if (targetFmt == null) mutable.remove(action.colIndex)
                    else mutable[action.colIndex] = targetFmt
                    sheet.copy(columnFormats = mutable)
                }
                is UndoAction.HeaderEdit -> {
                    sheet.copy(header = if (isUndo) action.oldHeader else action.newHeader)
                }
                is UndoAction.RowAdded -> {
                    val newRows = sheet.rows.toMutableList()
                    if (isUndo) {
                        newRows.removeAll { it.id == action.row.id }
                    } else {
                        val insertAt = action.index.coerceIn(0, newRows.size)
                        newRows.add(insertAt, action.row)
                    }
                    sheet.copy(rows = newRows)
                }
                is UndoAction.RowsDeleted -> {
                    if (isUndo) {
                        val restored = sheet.rows.toMutableList()
                        for ((idx, row) in action.deletedEntries.sortedBy { it.first }) {
                            restored.add(idx.coerceIn(0, restored.size), row)
                        }
                        val withFormulas = restoreFormulas(restored, action.strippedFormulas)
                        action.oldSheetMeta.applyTo(sheet.copy(rows = withFormulas))
                    } else {
                        val idsToRemove = action.deletedEntries.map { it.second.id }.toSet()
                        val remaining = sheet.rows.filterNot { it.id in idsToRemove }
                        val withoutFormulas = stripAllFormulas(remaining)
                        action.newSheetMeta.applyTo(sheet.copy(rows = withoutFormulas))
                    }
                }
                is UndoAction.ColumnsDeleted -> {
                    if (isUndo) {
                        val sortedDeleted = action.deletedColumns.sortedBy { it.oldColIndex }
                        val restoredRows = sheet.rows.mapIndexed { rIdx, row ->
                            val cells = row.cells.toMutableList()
                            for (colData in sortedDeleted) {
                                val cell = colData.cells.getOrElse(rIdx) { Cell() }
                                cells.add(colData.oldColIndex.coerceIn(0, cells.size), cell)
                            }
                            row.copy(cells = cells)
                        }
                        val withFormulas = restoreFormulas(restoredRows, action.strippedFormulas)
                        action.oldSheetMeta.applyTo(sheet.copy(rows = withFormulas))
                    } else {
                        val removeCols = action.deletedColumns.map { it.oldColIndex }.toSet()
                        val remainingRows = sheet.rows.map { row ->
                            val newCells = row.cells.filterIndexed { cIdx, _ -> cIdx !in removeCols }
                            row.copy(cells = newCells)
                        }
                        val withoutFormulas = stripAllFormulas(remainingRows)
                        action.newSheetMeta.applyTo(sheet.copy(rows = withoutFormulas))
                    }
                }
            }
            val newSheets = workbook.sheets.toMutableList()
            newSheets[action.sheetIndex] = updatedSheet
            return workbook.copy(sheets = newSheets)
        }

        private fun restoreFormulas(rows: List<Row>, formulas: Map<Pair<Long, Int>, String>): List<Row> {
            if (formulas.isEmpty()) return rows
            return rows.map { row ->
                val hasAny = row.cells.indices.any { c -> formulas.containsKey(row.id to c) }
                if (!hasAny) row
                else row.copy(cells = row.cells.mapIndexed { c, cell ->
                    val f = formulas[row.id to c]
                    if (f != null) cell.copy(formula = f) else cell
                })
            }
        }

        private fun stripAllFormulas(rows: List<Row>): List<Row> =
            rows.map { row ->
                if (row.cells.any { it.formula != null }) {
                    row.copy(cells = row.cells.map { it.copy(formula = null) })
                } else row
            }
    }
}
