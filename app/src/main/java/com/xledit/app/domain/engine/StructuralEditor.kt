package com.xledit.app.domain.engine

import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.CellRange
import com.xledit.app.domain.model.HeaderConfig
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet

object StructuralEditor {

    fun sheetHasFormulas(sheet: Sheet): Boolean =
        sheet.rows.any { row -> row.cells.any { it.formula != null } }

    fun stripFormulas(sheet: Sheet): Sheet {
        if (!sheetHasFormulas(sheet)) return sheet
        val newRows = sheet.rows.map { row ->
            if (row.cells.any { it.formula != null }) {
                row.copy(cells = row.cells.map { cell ->
                    if (cell.formula != null) cell.copy(formula = null) else cell
                })
            } else {
                row
            }
        }
        return sheet.copy(rows = newRows)
    }

    /**
     * Deletes rows at [rowIndices] (0-based) and remaps header and merges consistently.
     * Call [stripFormulas] beforehand if the sheet has formulas and user confirmed.
     */
    fun deleteRows(sheet: Sheet, rowIndices: List<Int>): Sheet {
        val toDelete = rowIndices.filter { it in sheet.rows.indices }.toSortedSet()
        if (toDelete.isEmpty()) return sheet

        val newRows = ArrayList<Row>(sheet.rows.size - toDelete.size)
        for (i in sheet.rows.indices) {
            if (i !in toDelete) {
                newRows.add(sheet.rows[i])
            }
        }

        val newHeader = remapHeaderForDeletedRows(sheet.header, toDelete)
        val newMerges = remapMergesForDeletedRows(sheet.merges, toDelete)

        return sheet.copy(
            rows = newRows,
            header = newHeader,
            merges = newMerges
        )
    }

    /**
     * Deletes columns at [colIndices] (0-based) and remaps colCount, colWidths, header,
     * columnFormats, filters, sort, and merges consistently.
     */
    fun deleteColumns(sheet: Sheet, colIndices: List<Int>): Sheet {
        val toDelete = colIndices.filter { it in 0 until sheet.colCount }.toSortedSet()
        if (toDelete.isEmpty()) return sheet

        val keptColMap = HashMap<Int, Int>(sheet.colCount)
        var newIdx = 0
        for (oldIdx in 0 until sheet.colCount) {
            if (oldIdx !in toDelete) {
                keptColMap[oldIdx] = newIdx++
            }
        }
        val newColCount = newIdx

        val newRows = sheet.rows.map { row ->
            val newCells = ArrayList<Cell>(newColCount)
            for (c in 0 until sheet.colCount) {
                if (c !in toDelete) {
                    newCells.add(if (c < row.cells.size) row.cells[c] else Cell())
                }
            }
            row.copy(cells = newCells)
        }

        val newColWidths = if (sheet.colWidths.isEmpty()) {
            emptyList()
        } else {
            (0 until sheet.colCount)
                .filter { it !in toDelete }
                .map { idx -> sheet.colWidths.getOrNull(idx) }
        }

        val newFormats = sheet.columnFormats.mapNotNull { (oldCol, fmt) ->
            keptColMap[oldCol]?.let { it to fmt }
        }.toMap()

        val newFilters = sheet.filters.mapNotNull { (oldCol, spec) ->
            keptColMap[oldCol]?.let { it to spec }
        }.toMap()

        val newSort = sheet.sort?.let { s ->
            keptColMap[s.columnIndex]?.let { s.copy(columnIndex = it) }
        }

        val newHeader = remapHeaderForDeletedColumns(sheet.header, toDelete, keptColMap)
        val newMerges = remapMergesForDeletedColumns(sheet.merges, toDelete)

        return sheet.copy(
            rows = newRows,
            colCount = newColCount,
            colWidths = newColWidths,
            header = newHeader,
            columnFormats = newFormats,
            filters = newFilters,
            sort = newSort,
            merges = newMerges
        )
    }

    private fun remapHeaderForDeletedRows(
        header: HeaderConfig?,
        deletedRows: Set<Int>
    ): HeaderConfig? {
        if (header == null) return null
        if (header.headRowIndex in deletedRows) return null
        val shift = deletedRows.count { it < header.headRowIndex }
        return header.copy(headRowIndex = header.headRowIndex - shift)
    }

    private fun remapHeaderForDeletedColumns(
        header: HeaderConfig?,
        deletedCols: Set<Int>,
        keptColMap: Map<Int, Int>
    ): HeaderConfig? {
        if (header == null) return null
        val newTitleCol = keptColMap[header.titleCol] ?: return null
        val remainingCols = (header.headStartCol..header.headEndCol).mapNotNull { keptColMap[it] }
        if (remainingCols.isEmpty()) return null
        return header.copy(
            headStartCol = remainingCols.min(),
            headEndCol = remainingCols.max(),
            titleCol = newTitleCol
        )
    }

    private fun remapMergesForDeletedRows(
        merges: List<CellRange>,
        deletedRows: Set<Int>
    ): List<CellRange> {
        if (merges.isEmpty()) return merges
        return merges.mapNotNull { range ->
            var remainingStart = -1
            var remainingEnd = -1
            for (r in range.startRow..range.endRow) {
                if (r !in deletedRows) {
                    val shifted = r - deletedRows.count { it < r }
                    if (remainingStart < 0) remainingStart = shifted
                    remainingEnd = shifted
                }
            }
            if (remainingStart < 0) {
                null
            } else {
                val mapped = range.copy(startRow = remainingStart, endRow = remainingEnd)
                if (mapped.startRow == mapped.endRow && mapped.startCol == mapped.endCol) null else mapped
            }
        }
    }

    private fun remapMergesForDeletedColumns(
        merges: List<CellRange>,
        deletedCols: Set<Int>
    ): List<CellRange> {
        if (merges.isEmpty()) return merges
        return merges.mapNotNull { range ->
            var remainingStart = -1
            var remainingEnd = -1
            for (c in range.startCol..range.endCol) {
                if (c !in deletedCols) {
                    val shifted = c - deletedCols.count { it < c }
                    if (remainingStart < 0) remainingStart = shifted
                    remainingEnd = shifted
                }
            }
            if (remainingStart < 0) {
                null
            } else {
                val mapped = range.copy(startCol = remainingStart, endCol = remainingEnd)
                if (mapped.startRow == mapped.endRow && mapped.startCol == mapped.endCol) null else mapped
            }
        }
    }
}
