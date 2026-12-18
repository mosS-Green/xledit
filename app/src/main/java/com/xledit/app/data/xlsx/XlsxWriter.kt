package com.xledit.app.data.xlsx

import android.util.Xml
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.core.util.DateSerial
import com.xledit.app.domain.engine.FilterSortEngine
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.CellValue
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.ExportScope
import com.xledit.app.domain.model.FormatType
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.Workbook
import kotlinx.coroutines.CancellationException
import org.xmlpull.v1.XmlSerializer
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object XlsxWriter {

    private data class StyleKey(
        val numFmtCode: String?, // null = General (id 0)
        val textColorArgb: Int?,
        val highlightArgb: Int?,
        val bold: Boolean
    )

    private class StyleTable {
        private val customFmtIds = LinkedHashMap<String, Int>()
        private var nextCustomFmtId = 164

        private val fontKeys = LinkedHashMap<Pair<Int?, Boolean>, Int>()
        private val fillKeys = LinkedHashMap<Int?, Int>()
        private val xfKeys = LinkedHashMap<StyleKey, Int>()

        init {
            // Index 0: default style
            getOrCreateStyle(StyleKey(null, null, null, false))
        }

        fun getOrCreateStyle(key: StyleKey): Int {
            return xfKeys.getOrPut(key) {
                if (key.numFmtCode != null && !customFmtIds.containsKey(key.numFmtCode)) {
                    customFmtIds[key.numFmtCode] = nextCustomFmtId++
                }
                fontKeys.getOrPut(key.textColorArgb to key.bold) { fontKeys.size }
                fillKeys.getOrPut(key.highlightArgb) { fillKeys.size + 2 } // 0=none, 1=gray125
                xfKeys.size
            }
        }

        fun numFmtIdFor(code: String?): Int =
            if (code == null) 0 else customFmtIds[code] ?: 0

        fun fontIdFor(textColorArgb: Int?, bold: Boolean): Int =
            fontKeys[textColorArgb to bold] ?: 0

        fun fillIdFor(highlightArgb: Int?): Int =
            if (highlightArgb == null) 0 else fillKeys[highlightArgb] ?: 0

        fun customFormats(): Map<String, Int> = customFmtIds
        fun fonts(): List<Pair<Int?, Boolean>> = fontKeys.keys.toList()
        fun customFills(): List<Int> = fillKeys.keys.filterNotNull()
        fun xfs(): List<StyleKey> = xfKeys.keys.toList()
    }

    fun write(
        workbook: Workbook,
        scope: ExportScope,
        applyFilterAndSort: Boolean,
        outputStream: OutputStream
    ): AppResult<Unit> {
        return try {
            val sheetsToWrite = when (scope) {
                ExportScope.ALL_SHEETS -> workbook.sheets
                ExportScope.CURRENT_SHEET -> listOfNotNull(workbook.sheets.getOrNull(workbook.activeSheetIndex))
            }.ifEmpty {
                return AppResult.Failure(AppError.Validation("No sheet to export."))
            }

            val sharedStringsMap = LinkedHashMap<String, Int>()
            val sharedStringsList = ArrayList<String>()
            fun internString(raw: String): Int {
                val safe = sanitizeXmlText(raw)
                return sharedStringsMap.getOrPut(safe) {
                    sharedStringsList.add(safe)
                    sharedStringsList.size - 1
                }
            }

            val styleTable = StyleTable()
            val preparedSheets = sheetsToWrite.map { sheet ->
                prepareSheet(sheet, workbook.date1904, applyFilterAndSort)
            }

            // Pre-register styles and shared strings so styles.xml and sharedStrings.xml can be written cleanly
            for (prep in preparedSheets) {
                val headIdx = prep.sheet.header?.headRowIndex ?: -1
                for ((rowIdx, row) in prep.rows.withIndex()) {
                    val isDataRow = headIdx < 0 || rowIdx > headIdx
                    val isHeaderRow = rowIdx == headIdx
                    for (colIdx in row.cells.indices) {
                        val cell = row.cells[colIdx]
                        val fmt = if (isDataRow) prep.sheet.columnFormats[colIdx] else null
                        val styleKey = buildStyleKey(fmt, isHeaderRow)
                        styleTable.getOrCreateStyle(styleKey)
                        if (cell.value is CellValue.Text) {
                            internString(cell.value.s)
                        } else if (fmt?.type == FormatType.CUSTOM && !fmt.customPattern.isNullOrBlank()) {
                            // Ensure text fallback if needed
                            val formatted = CellFormatter.formatCell(cell, fmt, isDataRow = true, date1904 = workbook.date1904)
                            if (cell.value is CellValue.Text) {
                                internString(formatted.text)
                            }
                        }
                    }
                }
            }

            ZipOutputStream(outputStream).use { zip ->
                writeEntry(zip, "[Content_Types].xml", serializeContentTypes(preparedSheets.size))
                writeEntry(zip, "_rels/.rels", serializeRootRels())
                writeEntry(zip, "xl/workbook.xml", serializeWorkbook(preparedSheets.map { it.sheet }, workbook.date1904))
                writeEntry(zip, "xl/_rels/workbook.xml.rels", serializeWorkbookRels(preparedSheets.size))
                writeEntry(zip, "xl/styles.xml", serializeStyles(styleTable))
                writeEntry(zip, "xl/sharedStrings.xml", serializeSharedStrings(sharedStringsList))

                for ((idx, prep) in preparedSheets.withIndex()) {
                    val xmlBytes = serializeWorksheet(
                        sheet = prep.sheet,
                        rows = prep.rows,
                        date1904 = workbook.date1904,
                        styleTable = styleTable,
                        internString = ::internString
                    )
                    writeEntry(zip, "xl/worksheets/sheet${idx + 1}.xml", xmlBytes)
                }
            }
            AppResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(AppError.FileTooLarge("Workbook too large to export in memory."))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Failed to write .xlsx file: ${t.message}", t.stackTraceToString()))
        }
    }

    private data class PreparedSheet(
        val sheet: Sheet,
        val rows: List<Row>
    )

    private fun prepareSheet(sheet: Sheet, date1904: Boolean, applyFilterAndSort: Boolean): PreparedSheet {
        if (!applyFilterAndSort) return PreparedSheet(sheet, sheet.rows)
        val evaluated = FilterSortEngine.evaluate(sheet, date1904)
        val rows = evaluated.tableVisibleRowIds.mapNotNull { id ->
            evaluated.idToIndex[id]?.let { idx -> sheet.rows[idx] }
        }
        return PreparedSheet(sheet, rows)
    }

    private fun buildStyleKey(format: ColumnFormat?, isHeaderRow: Boolean): StyleKey {
        if (isHeaderRow) {
            return StyleKey(numFmtCode = null, textColorArgb = null, highlightArgb = null, bold = true)
        }
        if (format == null) {
            return StyleKey(numFmtCode = null, textColorArgb = null, highlightArgb = null, bold = false)
        }
        val numFmtCode: String? = when (format.type) {
            FormatType.AUTO -> null
            FormatType.TEXT -> "@"
            FormatType.INTEGER -> if (format.useThousandsSeparator) "#,##0" else "0"
            FormatType.DATE -> DateSerial.toExcelDateFormat(format.datePattern)
            FormatType.CUSTOM -> {
                val p = format.customPattern
                if (p.isNullOrBlank()) null
                else if (DateSerial.isDatePattern(p)) DateSerial.toExcelDateFormat(p)
                else p
            }
        }
        return StyleKey(
            numFmtCode = numFmtCode,
            textColorArgb = format.textColorArgb,
            highlightArgb = format.highlightArgb,
            bold = false
        )
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun newSerializer(out: ByteArrayOutputStream): XmlSerializer =
        Xml.newSerializer().apply {
            setOutput(out, StandardCharsets.UTF_8.name())
            startDocument("UTF-8", true)
        }

    private fun serializeContentTypes(sheetCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val s = newSerializer(out)
        s.startTag(null, "Types")
        s.attribute(null, "xmlns", "http://schemas.openxmlformats.org/package/2006/content-types")
        addDefault(s, "rels", "application/vnd.openxmlformats-package.relationships+xml")
        addDefault(s, "xml", "application/xml")
        addOverride(s, "/xl/workbook.xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml")
        addOverride(s, "/xl/styles.xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml")
        addOverride(s, "/xl/sharedStrings.xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml")
        for (i in 1..sheetCount) {
            addOverride(s, "/xl/worksheets/sheet$i.xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml")
        }
        s.endTag(null, "Types")
        s.endDocument()
        return out.toByteArray()
    }

    private fun addDefault(s: XmlSerializer, ext: String, type: String) {
        s.startTag(null, "Default")
        s.attribute(null, "Extension", ext)
        s.attribute(null, "ContentType", type)
        s.endTag(null, "Default")
    }

    private fun addOverride(s: XmlSerializer, part: String, type: String) {
        s.startTag(null, "Override")
        s.attribute(null, "PartName", part)
        s.attribute(null, "ContentType", type)
        s.endTag(null, "Override")
    }

    private fun serializeRootRels(): ByteArray {
        val out = ByteArrayOutputStream()
        val s = newSerializer(out)
        s.startTag(null, "Relationships")
        s.attribute(null, "xmlns", "http://schemas.openxmlformats.org/package/2006/relationships")
        s.startTag(null, "Relationship")
        s.attribute(null, "Id", "rId1")
        s.attribute(null, "Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument")
        s.attribute(null, "Target", "xl/workbook.xml")
        s.endTag(null, "Relationship")
        s.endTag(null, "Relationships")
        s.endDocument()
        return out.toByteArray()
    }

    private fun serializeWorkbook(sheets: List<Sheet>, date1904: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val s = newSerializer(out)
        s.startTag(null, "workbook")
        s.attribute(null, "xmlns", "http://schemas.openxmlformats.org/spreadsheetml/2006/main")
        s.attribute(null, "xmlns:r", "http://schemas.openxmlformats.org/officeDocument/2006/relationships")
        if (date1904) {
            s.startTag(null, "workbookPr")
            s.attribute(null, "date1904", "1")
            s.endTag(null, "workbookPr")
        }
        s.startTag(null, "sheets")
        sheets.forEachIndexed { idx, sheet ->
            s.startTag(null, "sheet")
            s.attribute(null, "name", sanitizeSheetName(sheet.name, idx))
            s.attribute(null, "sheetId", "${idx + 1}")
            if (sheet.isHidden) s.attribute(null, "state", "hidden")
            s.attribute(null, "r:id", "rId${idx + 1}")
            s.endTag(null, "sheet")
        }
        s.endTag(null, "sheets")
        s.endTag(null, "workbook")
        s.endDocument()
        return out.toByteArray()
    }

    private fun serializeWorkbookRels(sheetCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val s = newSerializer(out)
        s.startTag(null, "Relationships")
        s.attribute(null, "xmlns", "http://schemas.openxmlformats.org/package/2006/relationships")
        for (i in 1..sheetCount) {
            s.startTag(null, "Relationship")
            s.attribute(null, "Id", "rId$i")
            s.attribute(null, "Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet")
            s.attribute(null, "Target", "worksheets/sheet$i.xml")
            s.endTag(null, "Relationship")
        }
        s.startTag(null, "Relationship")
        s.attribute(null, "Id", "rId${sheetCount + 1}")
        s.attribute(null, "Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles")
        s.attribute(null, "Target", "styles.xml")
        s.endTag(null, "Relationship")
        s.startTag(null, "Relationship")
        s.attribute(null, "Id", "rId${sheetCount + 2}")
        s.attribute(null, "Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings")
        s.attribute(null, "Target", "sharedStrings.xml")
        s.endTag(null, "Relationship")
        s.endTag(null, "Relationships")
        s.endDocument()
        return out.toByteArray()
    }

    private fun serializeStyles(table: StyleTable): ByteArray {
        val out = ByteArrayOutputStream()
        val s = newSerializer(out)
        s.startTag(null, "styleSheet")
        s.attribute(null, "xmlns", "http://schemas.openxmlformats.org/spreadsheetml/2006/main")

        val customFmts = table.customFormats()
        if (customFmts.isNotEmpty()) {
            s.startTag(null, "numFmts")
            s.attribute(null, "count", "${customFmts.size}")
            for ((code, id) in customFmts) {
                s.startTag(null, "numFmt")
                s.attribute(null, "numFmtId", "$id")
                s.attribute(null, "formatCode", code)
                s.endTag(null, "numFmt")
            }
            s.endTag(null, "numFmts")
        }

        val fonts = table.fonts()
        s.startTag(null, "fonts")
        s.attribute(null, "count", "${fonts.size}")
        for ((colorArgb, bold) in fonts) {
            s.startTag(null, "font")
            if (bold) {
                s.startTag(null, "b")
                s.endTag(null, "b")
            }
            s.startTag(null, "sz")
            s.attribute(null, "val", "11")
            s.endTag(null, "sz")
            if (colorArgb != null) {
                s.startTag(null, "color")
                s.attribute(null, "rgb", String.format("%08X", colorArgb))
                s.endTag(null, "color")
            }
            s.startTag(null, "name")
            s.attribute(null, "val", "Calibri")
            s.endTag(null, "name")
            s.endTag(null, "font")
        }
        s.endTag(null, "fonts")

        val customFills = table.customFills()
        s.startTag(null, "fills")
        s.attribute(null, "count", "${2 + customFills.size}")
        s.startTag(null, "fill"); s.startTag(null, "patternFill"); s.attribute(null, "patternType", "none"); s.endTag(null, "patternFill"); s.endTag(null, "fill")
        s.startTag(null, "fill"); s.startTag(null, "patternFill"); s.attribute(null, "patternType", "gray125"); s.endTag(null, "patternFill"); s.endTag(null, "fill")
        for (bg in customFills) {
            s.startTag(null, "fill")
            s.startTag(null, "patternFill")
            s.attribute(null, "patternType", "solid")
            s.startTag(null, "fgColor")
            s.attribute(null, "rgb", String.format("%08X", bg))
            s.endTag(null, "fgColor")
            s.endTag(null, "patternFill")
            s.endTag(null, "fill")
        }
        s.endTag(null, "fills")

        s.startTag(null, "borders")
        s.attribute(null, "count", "1")
        s.startTag(null, "border")
        s.startTag(null, "left"); s.endTag(null, "left")
        s.startTag(null, "right"); s.endTag(null, "right")
        s.startTag(null, "top"); s.endTag(null, "top")
        s.startTag(null, "bottom"); s.endTag(null, "bottom")
        s.startTag(null, "diagonal"); s.endTag(null, "diagonal")
        s.endTag(null, "border")
        s.endTag(null, "borders")

        val xfs = table.xfs()
        s.startTag(null, "cellXfs")
        s.attribute(null, "count", "${xfs.size}")
        for (xf in xfs) {
            val numFmtId = table.numFmtIdFor(xf.numFmtCode)
            val fontId = table.fontIdFor(xf.textColorArgb, xf.bold)
            val fillId = table.fillIdFor(xf.highlightArgb)
            s.startTag(null, "xf")
            s.attribute(null, "numFmtId", "$numFmtId")
            s.attribute(null, "fontId", "$fontId")
            s.attribute(null, "fillId", "$fillId")
            s.attribute(null, "borderId", "0")
            if (numFmtId != 0) s.attribute(null, "applyNumberFormat", "1")
            if (fontId != 0) s.attribute(null, "applyFont", "1")
            if (fillId != 0) s.attribute(null, "applyFill", "1")
            s.endTag(null, "xf")
        }
        s.endTag(null, "cellXfs")

        s.endTag(null, "styleSheet")
        s.endDocument()
        return out.toByteArray()
    }

    private fun serializeSharedStrings(strings: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        val s = newSerializer(out)
        s.startTag(null, "sst")
        s.attribute(null, "xmlns", "http://schemas.openxmlformats.org/spreadsheetml/2006/main")
        s.attribute(null, "count", "${strings.size}")
        s.attribute(null, "uniqueCount", "${strings.size}")
        for (str in strings) {
            s.startTag(null, "si")
            s.startTag(null, "t")
            if (str.startsWith(' ') || str.endsWith(' ') || str.contains('\n')) {
                s.attribute(null, "xml:space", "preserve")
            }
            s.text(str)
            s.endTag(null, "t")
            s.endTag(null, "si")
        }
        s.endTag(null, "sst")
        s.endDocument()
        return out.toByteArray()
    }

    private fun serializeWorksheet(
        sheet: Sheet,
        rows: List<Row>,
        date1904: Boolean,
        styleTable: StyleTable,
        internString: (String) -> Int
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val s = newSerializer(out)
        s.startTag(null, "worksheet")
        s.attribute(null, "xmlns", "http://schemas.openxmlformats.org/spreadsheetml/2006/main")

        if (sheet.colWidths.any { it != null }) {
            s.startTag(null, "cols")
            sheet.colWidths.forEachIndexed { idx, dpWidth ->
                if (dpWidth != null) {
                    val excelWidth = ((dpWidth - 16f) / 7.8f).coerceIn(4f, 120f)
                    s.startTag(null, "col")
                    s.attribute(null, "min", "${idx + 1}")
                    s.attribute(null, "max", "${idx + 1}")
                    s.attribute(null, "width", String.format(java.util.Locale.US, "%.2f", excelWidth))
                    s.attribute(null, "customWidth", "1")
                    s.endTag(null, "col")
                }
            }
            s.endTag(null, "cols")
        }

        s.startTag(null, "sheetData")
        val headIdx = sheet.header?.headRowIndex ?: -1

        rows.forEachIndexed { rowIdx, row ->
            val hasNonEmpty = row.cells.any { it.value !is CellValue.Empty || it.formula != null }
            if (hasNonEmpty) {
                val isDataRow = headIdx < 0 || rowIdx > headIdx
                val isHeaderRow = rowIdx == headIdx
                s.startTag(null, "row")
                s.attribute(null, "r", "${rowIdx + 1}")

                row.cells.forEachIndexed { colIdx, cell ->
                    if (cell.value !is CellValue.Empty || cell.formula != null) {
                        val fmt = if (isDataRow) sheet.columnFormats[colIdx] else null
                        val styleId = styleTable.getOrCreateStyle(buildStyleKey(fmt, isHeaderRow))
                        writeCell(s, rowIdx, colIdx, cell, styleId, date1904, internString)
                    }
                }
                s.endTag(null, "row")
            }
        }
        s.endTag(null, "sheetData")

        val header = sheet.header
        if (header != null && header.headRowIndex in rows.indices &&
            header.headStartCol <= header.headEndCol && rows.isNotEmpty()
        ) {
            val startRef = ColumnRef.formatCellRef(header.headRowIndex, header.headStartCol)
            val endRef = ColumnRef.formatCellRef(rows.lastIndex, header.headEndCol)
            s.startTag(null, "autoFilter")
            s.attribute(null, "ref", "$startRef:$endRef")
            s.endTag(null, "autoFilter")
        }

        if (sheet.merges.isNotEmpty()) {
            s.startTag(null, "mergeCells")
            s.attribute(null, "count", "${sheet.merges.size}")
            for (m in sheet.merges) {
                s.startTag(null, "mergeCell")
                val ref = "${ColumnRef.formatCellRef(m.startRow, m.startCol)}:${ColumnRef.formatCellRef(m.endRow, m.endCol)}"
                s.attribute(null, "ref", ref)
                s.endTag(null, "mergeCell")
            }
            s.endTag(null, "mergeCells")
        }

        s.endTag(null, "worksheet")
        s.endDocument()
        return out.toByteArray()
    }

    private fun writeCell(
        s: XmlSerializer,
        rowIdx: Int,
        colIdx: Int,
        cell: Cell,
        styleId: Int,
        @Suppress("UNUSED_PARAMETER") date1904: Boolean,
        internString: (String) -> Int
    ) {
        s.startTag(null, "c")
        s.attribute(null, "r", ColumnRef.formatCellRef(rowIdx, colIdx))
        if (styleId != 0) s.attribute(null, "s", "$styleId")

        val formula = cell.formula
        if (formula != null) {
            s.startTag(null, "f")
            s.text(sanitizeXmlText(formula))
            s.endTag(null, "f")
        }

        when (val v = cell.value) {
            CellValue.Empty -> Unit
            is CellValue.Num -> {
                s.startTag(null, "v")
                s.text(v.d.toString())
                s.endTag(null, "v")
            }
            is CellValue.Bool -> {
                s.attribute(null, "t", "b")
                s.startTag(null, "v")
                s.text(if (v.b) "1" else "0")
                s.endTag(null, "v")
            }
            is CellValue.Err -> {
                s.attribute(null, "t", "e")
                s.startTag(null, "v")
                s.text(sanitizeXmlText(v.code))
                s.endTag(null, "v")
            }
            is CellValue.Text -> {
                if (formula != null) {
                    s.attribute(null, "t", "str")
                    s.startTag(null, "v")
                    s.text(sanitizeXmlText(v.s))
                    s.endTag(null, "v")
                } else {
                    s.attribute(null, "t", "s")
                    s.startTag(null, "v")
                    s.text("${internString(v.s)}")
                    s.endTag(null, "v")
                }
            }
        }
        s.endTag(null, "c")
    }

    private fun sanitizeXmlText(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            val illegal = (code in 0x0000..0x0008) || code == 0x000B || code == 0x000C || (code in 0x000E..0x001F)
            if (!illegal) sb.append(ch)
        }
        return sb.toString()
    }

    private fun sanitizeSheetName(name: String, index: Int): String {
        val cleaned = name.replace(Regex("[\\\\/?*\\[\\]:]"), "_").trim().take(31)
        return cleaned.ifEmpty { "Sheet ${index + 1}" }
    }
}
