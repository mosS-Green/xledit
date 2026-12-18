package com.xledit.app.data.csv

import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.data.xlsx.ImportLimits
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.CellValue
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.Workbook
import kotlinx.coroutines.CancellationException
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

object CsvReader {

    private data class DecodedText(
        val text: String,
        val encodingNote: String? = null
    )

    fun read(file: File, sheetName: String = "Sheet 1"): AppResult<Workbook> {
        if (!file.exists() || file.length() == 0L) {
            return AppResult.Failure(AppError.Parse("The CSV file is empty or cannot be read."))
        }
        if (file.length() > ImportLimits.MAX_FILE_BYTES) {
            return AppResult.Failure(AppError.FileTooLarge("File exceeds the 100 MB size limit."))
        }

        return try {
            val bytes = file.readBytes()
            val decoded = decodeBytes(bytes)
            val delimiter = sniffDelimiter(decoded.text)
            val parsedRows = parseRfc4180(decoded.text, delimiter)

            if (parsedRows.exceededCellBudget) {
                return AppResult.Failure(AppError.FileTooLarge("File too large for this device (>3M non-empty cells)."))
            }

            val rows = parsedRows.rows
            val colCount = rows.maxOfOrNull { it.cells.size } ?: 0
            val sheet = Sheet(
                name = sheetName.take(31).ifBlank { "Sheet 1" },
                rows = rows,
                colCount = colCount,
                nextRowId = (rows.size + 1).toLong()
            )
            val warnings = listOfNotNull(decoded.encodingNote)
            AppResult.Success(Workbook(sheets = listOf(sheet)), warnings = warnings)
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(AppError.FileTooLarge("CSV file too large for this device's memory."))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Parse("Failed to parse CSV file: ${t.message}", t.stackTraceToString()))
        }
    }

    private fun decodeBytes(bytes: ByteArray): DecodedText {
        // BOM detection
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return DecodedText(String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8))
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE))
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE))
        }

        // Strict UTF-8 check, fallback to windows-1252
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val charBuf = decoder.decode(ByteBuffer.wrap(bytes))
            DecodedText(charBuf.toString())
        } catch (_: Throwable) {
            val cp1252 = runCatching { Charset.forName("windows-1252") }
                .getOrElse { StandardCharsets.ISO_8859_1 }
            DecodedText(
                text = String(bytes, cp1252),
                encodingNote = "Decoded using Windows-1252 fallback."
            )
        }
    }

    private fun sniffDelimiter(text: String): Char {
        val candidates = charArrayOf(',', ';', '\t', '|')
        val sampleLines = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (i in text.indices) {
            val ch = text[i]
            if (ch == '"') {
                inQuotes = !inQuotes
                sb.append(ch)
            } else if ((ch == '\n' || ch == '\r') && !inQuotes) {
                if (sb.isNotEmpty()) {
                    sampleLines.add(sb.toString())
                    sb.setLength(0)
                    if (sampleLines.size >= 50) break
                }
            } else {
                sb.append(ch)
            }
        }
        if (sb.isNotEmpty() && sampleLines.size < 50) {
            sampleLines.add(sb.toString())
        }
        if (sampleLines.isEmpty()) return ','

        var bestDelim = ','
        var bestScore = -1.0

        for (delim in candidates) {
            val counts = sampleLines.map { line -> countUnquoted(line, delim) }
            val nonZero = counts.count { it > 0 }
            if (nonZero == 0) continue
            val avg = counts.average()
            val mode = counts.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
            val consistency = counts.count { it == mode }.toDouble() / counts.size.toDouble()
            val score = consistency * 100.0 + avg
            if (score > bestScore) {
                bestScore = score
                bestDelim = delim
            }
        }
        return bestDelim
    }

    private fun countUnquoted(line: String, delim: Char): Int {
        var inQuotes = false
        var count = 0
        for (ch in line) {
            if (ch == '"') inQuotes = !inQuotes
            else if (ch == delim && !inQuotes) count++
        }
        return count
    }

    private data class ParseOutput(
        val rows: List<Row>,
        val exceededCellBudget: Boolean
    )

    private fun parseRfc4180(text: String, delimiter: Char): ParseOutput {
        val rows = ArrayList<Row>()
        var currentRow = ArrayList<Cell>()
        val field = StringBuilder()
        var inQuotes = false
        var fieldStart = true
        var i = 0
        var nextRowId = 1L
        var nonEmptyCells = 0

        fun flushField() {
            val raw = field.toString()
            field.setLength(0)
            fieldStart = true
            val cell = parseCsvCell(raw)
            if (cell.value !is CellValue.Empty) {
                nonEmptyCells++
            }
            if (currentRow.size < ColumnRef.MAX_EXCEL_COLUMNS) {
                currentRow.add(cell)
            }
        }

        fun flushRow() {
            if (rows.size < ColumnRef.MAX_EXCEL_ROWS) {
                rows.add(Row(id = nextRowId++, cells = currentRow))
            }
            currentRow = ArrayList()
        }

        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when {
                    fieldStart && ch == '"' -> {
                        inQuotes = true
                        fieldStart = false
                    }
                    ch == delimiter -> {
                        flushField()
                        if (nonEmptyCells > ImportLimits.MAX_NON_EMPTY_CELLS) {
                            return ParseOutput(emptyList(), exceededCellBudget = true)
                        }
                    }
                    ch == '\r' -> {
                        flushField()
                        flushRow()
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                    }
                    ch == '\n' -> {
                        flushField()
                        flushRow()
                    }
                    else -> {
                        field.append(ch)
                        fieldStart = false
                    }
                }
            }
            i++
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            flushField()
            flushRow()
        }

        if (nonEmptyCells > ImportLimits.MAX_NON_EMPTY_CELLS) {
            return ParseOutput(emptyList(), exceededCellBudget = true)
        }
        return ParseOutput(rows, exceededCellBudget = false)
    }

    private fun parseCsvCell(raw: String): Cell {
        if (raw.isEmpty()) return Cell(CellValue.Empty)
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty() && !CellFormatter.hasLeadingZeroNumberIssue(trimmed)) {
            val num = trimmed.toDoubleOrNull()
            if (num != null && !num.isNaN() && !num.isInfinite()) {
                return Cell(CellValue.Num(num))
            }
        }
        return Cell(CellValue.Text(raw))
    }
}
