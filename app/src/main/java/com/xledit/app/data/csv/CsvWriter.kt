package com.xledit.app.data.csv

import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.engine.FilterSortEngine
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.Sheet
import kotlinx.coroutines.CancellationException
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

object CsvWriter {

    fun write(
        sheet: Sheet,
        date1904: Boolean,
        applyFilterAndSort: Boolean,
        includeBom: Boolean,
        rawValues: Boolean,
        outputStream: OutputStream,
        delimiter: Char = ','
    ): AppResult<Unit> {
        return try {
            val rows = if (applyFilterAndSort) {
                val eval = FilterSortEngine.evaluate(sheet, date1904)
                eval.tableVisibleRowIds.mapNotNull { id ->
                    eval.idToIndex[id]?.let { idx -> sheet.rows[idx] }
                }
            } else {
                sheet.rows
            }

            val headIdx = sheet.header?.headRowIndex ?: -1
            BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8)).use { writer ->
                if (includeBom) {
                    writer.write('\uFEFF'.code)
                }
                for ((rowIdx, row) in rows.withIndex()) {
                    val isDataRow = headIdx < 0 || rowIdx > headIdx
                    val cols = maxOf(sheet.colCount, row.cells.size)
                    for (c in 0 until cols) {
                        if (c > 0) writer.write(delimiter.code)
                        val cell = row.cells.safeGet(c) ?: Cell()
                        val text = if (rawValues) {
                            CellFormatter.formatAuto(cell.value)
                        } else {
                            CellFormatter.formatCell(
                                cell = cell,
                                format = sheet.columnFormats[c],
                                isDataRow = isDataRow,
                                date1904 = date1904
                            ).text
                        }
                        writer.write(quoteIfNeeded(text, delimiter))
                    }
                    writer.write("\r\n")
                }
                writer.flush()
            }
            AppResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Failed to write CSV: ${t.message}", t.stackTraceToString()))
        }
    }

    private fun quoteIfNeeded(value: String, delimiter: Char): String {
        val needsQuotes = value.any { it == delimiter || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return value
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
