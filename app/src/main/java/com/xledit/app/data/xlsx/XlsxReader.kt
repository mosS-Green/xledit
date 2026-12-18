package com.xledit.app.data.xlsx

import android.util.Xml
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.core.util.DateSerial
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.CellRange
import com.xledit.app.domain.model.CellValue
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.FormatType
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.Workbook
import kotlinx.coroutines.CancellationException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

object XlsxReader {

    private data class WorkbookEntryMeta(
        val name: String,
        val rId: String,
        val isHidden: Boolean
    )

    private data class RelMeta(
        val target: String,
        val isWorksheet: Boolean
    )

    fun read(file: File): AppResult<Workbook> {
        if (!file.exists() || file.length() == 0L) {
            return AppResult.Failure(AppError.Parse("The file is empty or cannot be read."))
        }
        if (file.length() > ImportLimits.MAX_FILE_BYTES) {
            return AppResult.Failure(AppError.FileTooLarge("File exceeds the 100 MB size limit."))
        }

        val byteCounter = ByteCounter()
        val warnings = mutableListOf<String>()
        var skippedCells = 0

        return try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                var entryCount = 0
                val entryMap = HashMap<String, ZipEntry>()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    entryCount++
                    if (entryCount > ImportLimits.MAX_ZIP_ENTRIES) {
                        return AppResult.Failure(AppError.FileTooLarge("Archive has too many entries (limit 5,000)."))
                    }
                    entryMap[entry.name] = entry
                }

                val workbookEntry = entryMap["xl/workbook.xml"]
                    ?: return AppResult.Failure(AppError.Parse("Not a valid .xlsx spreadsheet (missing workbook.xml)."))

                val (sheetMetas, date1904) = parseWorkbookXml(zip, workbookEntry, byteCounter)
                val relsEntry = entryMap["xl/_rels/workbook.xml.rels"]
                val rels = if (relsEntry != null) parseRels(zip, relsEntry, byteCounter) else emptyMap()

                val sharedStrings = entryMap["xl/sharedStrings.xml"]?.let { ssEntry ->
                    runCatching {
                        zip.getInputStream(ssEntry).use { raw ->
                            val bounded = BoundedInputStream(raw, ImportLimits.MAX_ZIP_UNCOMPRESSED_BYTES, byteCounter)
                            val parser = XlsxStylesParser.newPullParser()
                            parser.setInput(InputStreamReader(bounded, StandardCharsets.UTF_8))
                            SharedStringsParser.parse(parser)
                        }
                    }.getOrDefault(emptyList())
                } ?: emptyList()

                val stylesInfo = entryMap["xl/styles.xml"]?.let { stylesEntry ->
                    runCatching {
                        zip.getInputStream(stylesEntry).use { raw ->
                            val bounded = BoundedInputStream(raw, ImportLimits.MAX_ZIP_UNCOMPRESSED_BYTES, byteCounter)
                            val parser = XlsxStylesParser.newPullParser()
                            parser.setInput(InputStreamReader(bounded, StandardCharsets.UTF_8))
                            XlsxStylesParser.parse(parser)
                        }
                    }.getOrElse { XlsxStylesInfo(emptyList()) }
                } ?: XlsxStylesInfo(emptyList())

                val parsedSheets = mutableListOf<Sheet>()
                var totalNonEmptyCells = 0

                for ((idx, meta) in sheetMetas.withIndex()) {
                    val rel = rels[meta.rId]
                    if (rel != null && !rel.isWorksheet) {
                        // Skip chartsheet / dialogsheet
                        continue
                    }
                    val targetPath = resolveWorksheetPath(rel?.target, idx)
                    val wsEntry = entryMap[targetPath] ?: continue

                    val wsResult = parseWorksheet(
                        zip = zip,
                        entry = wsEntry,
                        name = meta.name,
                        isHidden = meta.isHidden,
                        sharedStrings = sharedStrings,
                        styles = stylesInfo,
                        date1904 = date1904,
                        byteCounter = byteCounter,
                        remainingCellBudget = ImportLimits.MAX_NON_EMPTY_CELLS - totalNonEmptyCells
                    )
                    totalNonEmptyCells += wsResult.nonEmptyCount
                    skippedCells += wsResult.skippedCells
                    if (wsResult.overBudget) {
                        return AppResult.Failure(AppError.FileTooLarge("File too large for this device (>3M non-empty cells)."))
                    }
                    parsedSheets.add(wsResult.sheet)
                }

                if (parsedSheets.isEmpty()) {
                    return AppResult.Failure(AppError.Parse("No readable worksheets found in this file."))
                }

                // Visible sheets first, hidden sheets last
                val orderedSheets = parsedSheets.filter { !it.isHidden } + parsedSheets.filter { it.isHidden }
                if (skippedCells > 0) {
                    warnings.add("$skippedCells malformed cell(s) were skipped.")
                }

                AppResult.Success(
                    Workbook(
                        sheets = orderedSheets,
                        activeSheetIndex = 0,
                        date1904 = date1904
                    ),
                    warnings = warnings
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(AppError.FileTooLarge("File too large for this device's memory."))
        } catch (zb: ZipBombException) {
            AppResult.Failure(AppError.FileTooLarge(zb.message ?: "Archive exceeds safety limits."))
        } catch (ze: ZipException) {
            AppResult.Failure(AppError.Parse("Corrupt or unsupported .xlsx archive.", ze.message))
        } catch (xpe: XmlPullParserException) {
            AppResult.Failure(AppError.Parse("Malformed XML inside .xlsx file.", xpe.message))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Parse("Failed to open .xlsx file.", t.message))
        }
    }

    private fun parseWorkbookXml(
        zip: ZipFile,
        entry: ZipEntry,
        byteCounter: ByteCounter
    ): Pair<List<WorkbookEntryMeta>, Boolean> {
        val sheets = mutableListOf<WorkbookEntryMeta>()
        var date1904 = false
        zip.getInputStream(entry).use { raw ->
            val bounded = BoundedInputStream(raw, ImportLimits.MAX_ZIP_UNCOMPRESSED_BYTES, byteCounter)
            val parser = XlsxStylesParser.newPullParser()
            parser.setInput(InputStreamReader(bounded, StandardCharsets.UTF_8))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "workbookPr" -> {
                            val d1904 = parser.getAttributeValue(null, "date1904")
                            date1904 = d1904 == "1" || d1904.equals("true", ignoreCase = true)
                        }
                        "sheet" -> {
                            val name = parser.getAttributeValue(null, "name") ?: "Sheet ${sheets.size + 1}"
                            val rId = parser.getAttributeValue(null, "r:id")
                                ?: parser.getAttributeValue(null, "id")
                                ?: ""
                            val state = parser.getAttributeValue(null, "state")
                            val hidden = state == "hidden" || state == "veryHidden"
                            sheets.add(WorkbookEntryMeta(name = name, rId = rId, isHidden = hidden))
                        }
                    }
                }
                event = parser.next()
            }
        }
        return sheets to date1904
    }

    private fun parseRels(
        zip: ZipFile,
        entry: ZipEntry,
        byteCounter: ByteCounter
    ): Map<String, RelMeta> {
        val map = HashMap<String, RelMeta>()
        zip.getInputStream(entry).use { raw ->
            val bounded = BoundedInputStream(raw, ImportLimits.MAX_ZIP_UNCOMPRESSED_BYTES, byteCounter)
            val parser = XlsxStylesParser.newPullParser()
            parser.setInput(InputStreamReader(bounded, StandardCharsets.UTF_8))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                    val id = parser.getAttributeValue(null, "Id")
                    val target = parser.getAttributeValue(null, "Target")
                    val type = parser.getAttributeValue(null, "Type") ?: ""
                    if (id != null && target != null) {
                        val isWorksheet = type.endsWith("/worksheet") || target.contains("worksheets/")
                        map[id] = RelMeta(target = target, isWorksheet = isWorksheet)
                    }
                }
                event = parser.next()
            }
        }
        return map
    }

    private fun resolveWorksheetPath(target: String?, index: Int): String {
        if (target.isNullOrBlank()) return "xl/worksheets/sheet${index + 1}.xml"
        val clean = target.trimStart('/')
        return if (clean.startsWith("xl/")) clean else "xl/$clean"
    }

    private data class WorksheetParseOutput(
        val sheet: Sheet,
        val nonEmptyCount: Int,
        val skippedCells: Int,
        val overBudget: Boolean
    )

    private fun parseWorksheet(
        zip: ZipFile,
        entry: ZipEntry,
        name: String,
        isHidden: Boolean,
        sharedStrings: List<String>,
        styles: XlsxStylesInfo,
        date1904: Boolean,
        byteCounter: ByteCounter,
        remainingCellBudget: Int
    ): WorksheetParseOutput {
        val colWidthMap = HashMap<Int, Float>()
        val merges = mutableListOf<CellRange>()
        val sparseRows = HashMap<Int, MutableMap<Int, Cell>>()
        val dateStyledCounts = HashMap<Int, Int>()
        val nonEmptyColCounts = HashMap<Int, Int>()

        var maxRow = -1
        var maxCol = -1
        var nonEmptyCount = 0
        var skippedCells = 0

        zip.getInputStream(entry).use { raw ->
            val bounded = BoundedInputStream(raw, ImportLimits.MAX_ZIP_UNCOMPRESSED_BYTES, byteCounter)
            val parser = XlsxStylesParser.newPullParser()
            parser.setInput(InputStreamReader(bounded, StandardCharsets.UTF_8))

            var currentRowIdx = -1
            var currentColIdx = -1
            var currentType: String? = null
            var currentStyleIdx = 0
            var inCell = false
            var inValue = false
            var inFormula = false
            var inInlineStr = false
            var inInlineText = false
            var isSharedFormulaDependent = false
            val valueBuf = StringBuilder()
            val formulaBuf = StringBuilder()
            val inlineBuf = StringBuilder()

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "col" -> {
                                val min = parser.getAttributeValue(null, "min")?.toIntOrNull()
                                val max = parser.getAttributeValue(null, "max")?.toIntOrNull()
                                val width = parser.getAttributeValue(null, "width")?.toFloatOrNull()
                                val customWidth = parser.getAttributeValue(null, "customWidth")
                                if (min != null && max != null && width != null && (customWidth == "1" || width > 0f)) {
                                    val dpWidth = (width * 7.8f + 16f).coerceIn(56f, 380f)
                                    val clampedMax = minOf(max, ColumnRef.MAX_EXCEL_COLUMNS)
                                    for (c in min..clampedMax) {
                                        colWidthMap[c - 1] = dpWidth
                                    }
                                }
                            }
                            "mergeCell" -> {
                                val ref = parser.getAttributeValue(null, "ref")
                                parseMergeRef(ref)?.let { merges.add(it) }
                            }
                            "row" -> {
                                val rAttr = parser.getAttributeValue(null, "r")?.toIntOrNull()
                                currentRowIdx = if (rAttr != null && rAttr in 1..ColumnRef.MAX_EXCEL_ROWS) {
                                    rAttr - 1
                                } else {
                                    currentRowIdx + 1
                                }
                                if (currentRowIdx > maxRow) maxRow = currentRowIdx
                                currentColIdx = -1
                            }
                            "c" -> {
                                inCell = true
                                val refAttr = parser.getAttributeValue(null, "r")
                                val parsedCoord = refAttr?.let { ColumnRef.parseCellRef(it) }
                                if (parsedCoord != null) {
                                    currentRowIdx = parsedCoord.first
                                    currentColIdx = parsedCoord.second
                                } else {
                                    currentColIdx++
                                }
                                if (currentRowIdx > maxRow) maxRow = currentRowIdx
                                if (currentColIdx > maxCol) maxCol = currentColIdx

                                currentType = parser.getAttributeValue(null, "t")
                                currentStyleIdx = parser.getAttributeValue(null, "s")?.toIntOrNull() ?: 0
                                valueBuf.setLength(0)
                                formulaBuf.setLength(0)
                                inlineBuf.setLength(0)
                                isSharedFormulaDependent = false
                            }
                            "f" -> if (inCell) {
                                inFormula = true
                                val fType = parser.getAttributeValue(null, "t")
                                val fRef = parser.getAttributeValue(null, "ref")
                                if (fType == "shared" && fRef == null) {
                                    isSharedFormulaDependent = true
                                }
                            }
                            "v" -> if (inCell) inValue = true
                            "is" -> if (inCell) inInlineStr = true
                            "t" -> if (inCell && inInlineStr) inInlineText = true
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text ?: ""
                        if (inFormula) formulaBuf.append(txt)
                        else if (inValue) valueBuf.append(txt)
                        else if (inInlineText) inlineBuf.append(txt)
                    }
                    XmlPullParser.END_TAG -> {
                        when (parser.name) {
                            "f" -> inFormula = false
                            "v" -> inValue = false
                            "t" -> inInlineText = false
                            "is" -> inInlineStr = false
                            "c" -> {
                                if (inCell && currentRowIdx in 0 until ColumnRef.MAX_EXCEL_ROWS &&
                                    currentColIdx in 0 until ColumnRef.MAX_EXCEL_COLUMNS
                                ) {
                                    val cell = buildCell(
                                        type = currentType,
                                        rawValue = valueBuf.toString(),
                                        inlineText = inlineBuf.toString(),
                                        rawFormula = if (isSharedFormulaDependent) null else formulaBuf.toString().takeIf { it.isNotEmpty() },
                                        sharedStrings = sharedStrings,
                                        date1904 = date1904,
                                        onMalformed = { skippedCells++ }
                                    )
                                    if (cell.value !is CellValue.Empty || cell.formula != null) {
                                        nonEmptyCount++
                                        if (nonEmptyCount > remainingCellBudget) {
                                            return WorksheetParseOutput(
                                                sheet = Sheet(name = name, rows = emptyList(), colCount = 0),
                                                nonEmptyCount = nonEmptyCount,
                                                skippedCells = skippedCells,
                                                overBudget = true
                                            )
                                        }
                                        val rowMap = sparseRows.getOrPut(currentRowIdx) { HashMap() }
                                        rowMap[currentColIdx] = cell

                                        nonEmptyColCounts[currentColIdx] = (nonEmptyColCounts[currentColIdx] ?: 0) + 1
                                        if (styles.isDateStyle(currentStyleIdx) && cell.value is CellValue.Num) {
                                            dateStyledCounts[currentColIdx] = (dateStyledCounts[currentColIdx] ?: 0) + 1
                                        }
                                    }
                                }
                                inCell = false
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }

        val totalRows = (maxRow + 1).coerceAtLeast(0)
        val totalCols = (maxCol + 1).coerceAtLeast(0)
        val rows = ArrayList<Row>(totalRows)
        var nextId = 1L

        for (r in 0 until totalRows) {
            val map = sparseRows[r]
            if (map == null || map.isEmpty()) {
                rows.add(Row(id = nextId++, cells = emptyList()))
            } else {
                val rowMaxCol = map.keys.maxOrNull() ?: -1
                val cells = ArrayList<Cell>(rowMaxCol + 1)
                for (c in 0..rowMaxCol) {
                    cells.add(map[c] ?: Cell())
                }
                rows.add(Row(id = nextId++, cells = cells))
            }
        }

        val colWidths = if (colWidthMap.isEmpty() || totalCols == 0) {
            emptyList()
        } else {
            List(totalCols) { idx -> colWidthMap[idx] }
        }

        // Auto-set DATE format only if >= 80% of non-empty cells in that column are date-styled
        val autoFormats = mutableMapOf<Int, ColumnFormat>()
        for ((colIdx, count) in nonEmptyColCounts) {
            val dateCount = dateStyledCounts[colIdx] ?: 0
            if (count > 0 && dateCount.toDouble() / count.toDouble() >= 0.8) {
                autoFormats[colIdx] = ColumnFormat(type = FormatType.DATE, datePattern = "dd-MMM-yy")
            }
        }

        val sheet = Sheet(
            name = name,
            rows = rows,
            colCount = totalCols,
            colWidths = colWidths,
            merges = merges,
            header = null,
            columnFormats = autoFormats,
            filters = emptyMap(),
            sort = null,
            isHidden = isHidden,
            nextRowId = nextId
        )
        return WorksheetParseOutput(
            sheet = sheet,
            nonEmptyCount = nonEmptyCount,
            skippedCells = skippedCells,
            overBudget = false
        )
    }

    private fun buildCell(
        type: String?,
        rawValue: String,
        inlineText: String,
        rawFormula: String?,
        sharedStrings: List<String>,
        date1904: Boolean,
        onMalformed: () -> Unit
    ): Cell {
        val value: CellValue = when (type) {
            "s" -> {
                val ssIdx = rawValue.trim().toIntOrNull()
                if (ssIdx != null && ssIdx in sharedStrings.indices) {
                    CellValue.Text(sharedStrings[ssIdx])
                } else {
                    if (rawValue.isNotBlank()) onMalformed()
                    CellValue.Empty
                }
            }
            "inlineStr" -> if (inlineText.isEmpty()) CellValue.Empty else CellValue.Text(inlineText)
            "str" -> if (rawValue.isEmpty()) CellValue.Empty else CellValue.Text(rawValue)
            "b" -> when (rawValue.trim()) {
                "1", "true", "TRUE" -> CellValue.Bool(true)
                "0", "false", "FALSE" -> CellValue.Bool(false)
                else -> {
                    onMalformed()
                    CellValue.Empty
                }
            }
            "e" -> if (rawValue.isEmpty()) CellValue.Empty else CellValue.Err(rawValue)
            "d" -> {
                val serial = DateSerial.parseIsoDateToSerial(rawValue, date1904)
                if (serial != null) CellValue.Num(serial) else CellValue.Text(rawValue)
            }
            else -> {
                if (rawValue.isEmpty()) {
                    CellValue.Empty
                } else {
                    val d = rawValue.trim().toDoubleOrNull()
                    if (d != null) CellValue.Num(d) else CellValue.Text(rawValue)
                }
            }
        }
        return Cell(value = value, formula = rawFormula)
    }

    private fun parseMergeRef(ref: String?): CellRange? {
        if (ref.isNullOrBlank()) return null
        val parts = ref.split(':')
        if (parts.size != 2) return null
        val start = ColumnRef.parseCellRef(parts[0]) ?: return null
        val end = ColumnRef.parseCellRef(parts[1]) ?: return null
        return CellRange(
            startRow = minOf(start.first, end.first),
            startCol = minOf(start.second, end.second),
            endRow = maxOf(start.first, end.first),
            endCol = maxOf(start.second, end.second)
        )
    }
}
