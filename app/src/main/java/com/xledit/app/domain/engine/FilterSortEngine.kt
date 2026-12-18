package com.xledit.app.domain.engine

import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.DateSerial
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.CellValue
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.DateFilterOp
import com.xledit.app.domain.model.FilterRule
import com.xledit.app.domain.model.FilterSpec
import com.xledit.app.domain.model.FilteredSheetResult
import com.xledit.app.domain.model.FormatType
import com.xledit.app.domain.model.NumberFilterOp
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.SortDirection
import com.xledit.app.domain.model.SortSpec
import com.xledit.app.domain.model.TextFilterOp
import java.text.Collator
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

object FilterSortEngine {

    fun evaluate(sheet: Sheet, date1904: Boolean): FilteredSheetResult {
        val rows = sheet.rows
        val idToIndex = HashMap<Long, Int>(rows.size)
        for (i in rows.indices) {
            idToIndex[rows[i].id] = i
        }

        val headRowIndex = sheet.header?.headRowIndex ?: -1
        val topFixedCount = if (headRowIndex >= 0) minOf(headRowIndex + 1, rows.size) else 0
        val topIds = ArrayList<Long>(topFixedCount)
        for (i in 0 until topFixedCount) {
            topIds.add(rows[i].id)
        }

        val dataRows = if (topFixedCount < rows.size) rows.subList(topFixedCount, rows.size) else emptyList()
        val topNThresholds = computeTopNThresholds(sheet, dataRows)

        val activeFilters = sheet.filters.entries.filter { (_, spec) ->
            spec.selectedDisplayValues != null || !spec.includeBlanks || spec.rule != null
        }

        val filteredData = if (activeFilters.isEmpty()) {
            dataRows
        } else {
            dataRows.filter { row ->
                activeFilters.all { (colIdx, spec) ->
                    val cell = row.cells.safeGet(colIdx) ?: Cell()
                    val format = sheet.columnFormats[colIdx]
                    matchesFilter(
                        cell = cell,
                        format = format,
                        spec = spec,
                        date1904 = date1904,
                        topNCutoff = topNThresholds[colIdx]
                    )
                }
            }
        }

        val sortedData = applySort(filteredData, sheet.sort, sheet.columnFormats, date1904)
        val formIds = sortedData.map { it.id }
        val tableIds = ArrayList<Long>(topIds.size + formIds.size).apply {
            addAll(topIds)
            addAll(formIds)
        }

        return FilteredSheetResult(
            tableVisibleRowIds = tableIds,
            formVisibleRowIds = formIds,
            totalDataRows = dataRows.size,
            visibleDataRows = formIds.size,
            idToIndex = idToIndex
        )
    }

    private fun computeTopNThresholds(sheet: Sheet, dataRows: List<Row>): Map<Int, Double> {
        val result = mutableMapOf<Int, Double>()
        for ((colIdx, spec) in sheet.filters) {
            val rule = spec.rule as? FilterRule.NumberRule ?: continue
            if (rule.op != NumberFilterOp.TOP_N) continue
            val n = rule.a.toInt().coerceAtLeast(1)
            val nums = dataRows.mapNotNull { row ->
                extractNumeric(row.cells.safeGet(colIdx)?.value ?: CellValue.Empty)
            }.sortedDescending()
            if (nums.isNotEmpty()) {
                val cutoffIdx = minOf(n - 1, nums.lastIndex)
                result[colIdx] = nums[cutoffIdx]
            }
        }
        return result
    }

    private fun matchesFilter(
        cell: Cell,
        format: ColumnFormat?,
        spec: FilterSpec,
        date1904: Boolean,
        topNCutoff: Double?
    ): Boolean {
        val display = CellFormatter.formatCell(cell, format, isDataRow = true, date1904 = date1904).text
        val isBlank = cell.value is CellValue.Empty || display.isBlank()

        if (isBlank) {
            if (!spec.includeBlanks) return false
        } else if (spec.selectedDisplayValues != null && display !in spec.selectedDisplayValues) {
            return false
        }

        val rule = spec.rule ?: return true
        return when (rule) {
            is FilterRule.TextRule -> matchesTextRule(display, rule)
            is FilterRule.NumberRule -> matchesNumberRule(cell.value, rule, topNCutoff)
            is FilterRule.DateRule -> matchesDateRule(cell.value, format, rule, date1904)
        }
    }

    private fun matchesTextRule(display: String, rule: FilterRule.TextRule): Boolean {
        val q = rule.query
        return when (rule.op) {
            TextFilterOp.CONTAINS -> display.contains(q, ignoreCase = true)
            TextFilterOp.DOES_NOT_CONTAIN -> !display.contains(q, ignoreCase = true)
            TextFilterOp.EQUALS -> display.equals(q, ignoreCase = true)
            TextFilterOp.BEGINS_WITH -> display.startsWith(q, ignoreCase = true)
            TextFilterOp.ENDS_WITH -> display.endsWith(q, ignoreCase = true)
        }
    }

    private fun matchesNumberRule(
        value: CellValue,
        rule: FilterRule.NumberRule,
        topNCutoff: Double?
    ): Boolean {
        val num = extractNumeric(value) ?: return false
        return when (rule.op) {
            NumberFilterOp.EQUALS -> num == rule.a
            NumberFilterOp.NOT_EQUALS -> num != rule.a
            NumberFilterOp.GREATER_THAN -> num > rule.a
            NumberFilterOp.GREATER_OR_EQUAL -> num >= rule.a
            NumberFilterOp.LESS_THAN -> num < rule.a
            NumberFilterOp.LESS_OR_EQUAL -> num <= rule.a
            NumberFilterOp.BETWEEN -> {
                val hi = rule.b ?: rule.a
                val lo = minOf(rule.a, hi)
                val max = maxOf(rule.a, hi)
                num in lo..max
            }
            NumberFilterOp.TOP_N -> topNCutoff != null && num >= topNCutoff
        }
    }

    private fun matchesDateRule(
        value: CellValue,
        format: ColumnFormat?,
        rule: FilterRule.DateRule,
        date1904: Boolean
    ): Boolean {
        val date = extractDate(value, format, date1904) ?: return false
        val epochDay = date.toEpochDay()
        val today = LocalDate.now()
        return when (rule.op) {
            DateFilterOp.BEFORE -> rule.startEpochDay != null && epochDay < rule.startEpochDay
            DateFilterOp.AFTER -> rule.startEpochDay != null && epochDay > rule.startEpochDay
            DateFilterOp.BETWEEN -> {
                val a = rule.startEpochDay ?: return false
                val b = rule.endEpochDay ?: a
                epochDay in minOf(a, b)..maxOf(a, b)
            }
            DateFilterOp.TODAY -> date == today
            DateFilterOp.THIS_WEEK -> {
                val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val end = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
                !date.isBefore(start) && !date.isAfter(end)
            }
            DateFilterOp.THIS_MONTH -> date.year == today.year && date.month == today.month
            DateFilterOp.THIS_YEAR -> date.year == today.year
        }
    }

    private fun applySort(
        rows: List<Row>,
        sort: SortSpec?,
        columnFormats: Map<Int, ColumnFormat>,
        date1904: Boolean
    ): List<Row> {
        if (sort == null || rows.size <= 1) return rows
        val colIdx = sort.columnIndex
        val format = columnFormats[colIdx]
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }

        data class SortKey(
            val row: Row,
            val isBlank: Boolean,
            val numeric: Double?,
            val text: String
        )

        val keyed = rows.map { row ->
            val cell = row.cells.safeGet(colIdx) ?: Cell()
            val display = CellFormatter.formatCell(cell, format, isDataRow = true, date1904 = date1904).text
            val isBlank = cell.value is CellValue.Empty || display.isBlank()
            val numeric = when {
                isBlank -> null
                format?.type == FormatType.DATE ||
                    (format?.type == FormatType.CUSTOM && !format.customPattern.isNullOrBlank() && DateSerial.isDatePattern(format.customPattern)) -> {
                    extractDate(cell.value, format, date1904)?.toEpochDay()?.toDouble()
                        ?: extractNumeric(cell.value)
                }
                else -> extractNumeric(cell.value)
            }
            SortKey(row, isBlank, numeric, display)
        }

        val sorted = keyed.sortedWith { a, b ->
            // Blanks always last
            if (a.isBlank && b.isBlank) return@sortedWith 0
            if (a.isBlank) return@sortedWith 1
            if (b.isBlank) return@sortedWith -1

            val cmp = if (a.numeric != null && b.numeric != null) {
                a.numeric.compareTo(b.numeric)
            } else if (a.numeric != null) {
                -1
            } else if (b.numeric != null) {
                1
            } else {
                collator.compare(a.text, b.text)
            }
            if (sort.direction == SortDirection.ASC) cmp else -cmp
        }
        return sorted.map { it.row }
    }

    fun extractNumeric(value: CellValue): Double? = when (value) {
        is CellValue.Num -> value.d
        is CellValue.Text -> CellFormatter.parseCleanNumber(value.s)
        else -> null
    }

    fun extractDate(value: CellValue, format: ColumnFormat?, date1904: Boolean): LocalDate? = when (value) {
        is CellValue.Num -> DateSerial.serialToLocalDate(value.d, date1904)
        is CellValue.Text -> DateSerial.parseUserDate(value.s, format?.datePattern)
        else -> null
    }

    /** Computes distinct formatted values with counts across all data rows for [colIndex]. */
    fun collectUniqueValues(
        sheet: Sheet,
        colIndex: Int,
        date1904: Boolean,
        limit: Int = 5_000
    ): Pair<List<Pair<String, Int>>, Boolean> {
        val headRowIndex = sheet.header?.headRowIndex ?: -1
        val start = if (headRowIndex >= 0) minOf(headRowIndex + 1, sheet.rows.size) else 0
        val format = sheet.columnFormats[colIndex]
        val counts = LinkedHashMap<String, Int>()
        var blankCount = 0
        var truncated = false

        for (i in start until sheet.rows.size) {
            val cell = sheet.rows[i].cells.safeGet(colIndex) ?: Cell()
            val text = CellFormatter.formatCell(cell, format, isDataRow = true, date1904 = date1904).text
            if (cell.value is CellValue.Empty || text.isBlank()) {
                blankCount++
            } else {
                if (counts.size >= limit && !counts.containsKey(text)) {
                    truncated = true
                } else {
                    counts[text] = (counts[text] ?: 0) + 1
                }
            }
        }

        val list = counts.entries
            .sortedBy { it.key.lowercase() }
            .map { it.key to it.value }
            .toMutableList()
        if (blankCount > 0) {
            list.add(0, "" to blankCount)
        }
        return list to truncated
    }
}
