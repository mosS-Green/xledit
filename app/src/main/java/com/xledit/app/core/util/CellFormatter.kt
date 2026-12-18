package com.xledit.app.core.util

import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.CellValue
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.FormatType
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToLong

data class FormattedCellText(
    val text: String,
    val hasWarning: Boolean = false
)

object CellFormatter {
    private val integerRegex = Regex("^[+-]?\\d+$")

    fun formatCell(
        cell: Cell,
        format: ColumnFormat?,
        isDataRow: Boolean,
        date1904: Boolean = false
    ): FormattedCellText {
        val value = cell.value
        if (value is CellValue.Empty) return FormattedCellText("")
        val effectiveFormat = if (isDataRow) format else null
        if (effectiveFormat == null || effectiveFormat.type == FormatType.AUTO) {
            return FormattedCellText(formatAuto(value))
        }

        return when (effectiveFormat.type) {
            FormatType.AUTO -> FormattedCellText(formatAuto(value))
            FormatType.TEXT -> FormattedCellText(formatAuto(value))
            FormatType.INTEGER -> formatInteger(value, effectiveFormat.useThousandsSeparator)
            FormatType.DATE -> formatDate(value, effectiveFormat.datePattern, date1904)
            FormatType.CUSTOM -> formatCustom(value, effectiveFormat.customPattern, date1904)
        }
    }

    fun formatAuto(value: CellValue): String = when (value) {
        CellValue.Empty -> ""
        is CellValue.Text -> value.s
        is CellValue.Bool -> if (value.b) "TRUE" else "FALSE"
        is CellValue.Err -> value.code
        is CellValue.Num -> formatPlainNumber(value.d)
    }

    fun formatPlainNumber(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return d.toString()
        val rounded = d.roundToLong()
        return if (d == rounded.toDouble() && kotlin.math.abs(d) < 1e15) {
            rounded.toString()
        } else {
            BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()
        }
    }

    private fun formatInteger(value: CellValue, thousands: Boolean): FormattedCellText {
        val number: Double? = when (value) {
            is CellValue.Num -> value.d
            is CellValue.Text -> parseCleanNumber(value.s)
            is CellValue.Bool -> null
            is CellValue.Err -> return FormattedCellText(value.code, hasWarning = false)
            CellValue.Empty -> return FormattedCellText("")
        }
        if (number == null || number.isNaN() || number.isInfinite()) {
            return FormattedCellText(formatAuto(value), hasWarning = true)
        }
        val rounded = number.roundToLong()
        val text = if (thousands) {
            DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US)).format(rounded)
        } else {
            rounded.toString()
        }
        return FormattedCellText(text)
    }

    private fun formatDate(value: CellValue, pattern: String, date1904: Boolean): FormattedCellText {
        val serial: Double? = when (value) {
            is CellValue.Num -> value.d
            is CellValue.Text -> {
                val parsed = DateSerial.parseUserDate(value.s, pattern)
                if (parsed != null) DateSerial.localDateToSerial(parsed, date1904)
                else parseCleanNumber(value.s)
            }
            is CellValue.Err -> return FormattedCellText(value.code, hasWarning = false)
            is CellValue.Bool -> null
            CellValue.Empty -> return FormattedCellText("")
        }
        val formatted = if (serial != null) {
            DateSerial.formatSerial(serial, pattern, date1904)
        } else {
            null
        }
        return if (formatted != null) {
            FormattedCellText(formatted)
        } else {
            FormattedCellText(formatAuto(value), hasWarning = true)
        }
    }

    private fun formatCustom(
        value: CellValue,
        pattern: String?,
        date1904: Boolean
    ): FormattedCellText {
        if (pattern.isNullOrBlank()) return FormattedCellText(formatAuto(value))
        return if (DateSerial.isDatePattern(pattern)) {
            formatDate(value, pattern, date1904)
        } else {
            val number: Double? = when (value) {
                is CellValue.Num -> value.d
                is CellValue.Text -> parseCleanNumber(value.s)
                is CellValue.Err -> return FormattedCellText(value.code, hasWarning = false)
                is CellValue.Bool -> null
                CellValue.Empty -> return FormattedCellText("")
            }
            if (number == null || number.isNaN() || number.isInfinite()) {
                return FormattedCellText(formatAuto(value), hasWarning = true)
            }
            try {
                val df = DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.US))
                FormattedCellText(df.format(number))
            } catch (_: IllegalArgumentException) {
                FormattedCellText(formatAuto(value), hasWarning = true)
            }
        }
    }

    fun validateCustomPattern(pattern: String): String? {
        if (pattern.isBlank()) return "Enter a format pattern."
        return if (DateSerial.isDatePattern(pattern)) {
            try {
                java.time.format.DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)
                null
            } catch (e: IllegalArgumentException) {
                e.message ?: "Invalid date pattern."
            }
        } else {
            try {
                DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.US))
                null
            } catch (e: IllegalArgumentException) {
                e.message ?: "Invalid number pattern."
            }
        }
    }

    fun parseIntegerInput(input: String): Long? {
        val cleaned = input.trim().replace(",", "").replace(" ", "")
        if (!integerRegex.matches(cleaned)) return null
        return cleaned.toLongOrNull()
    }

    fun parseCleanNumber(input: String): Double? {
        val cleaned = input.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        return cleaned.toDoubleOrNull()
    }

    /**
     * Converts an edited string input into a validated [CellValue] according to [format].
     * Returns null if validation fails (e.g., invalid integer or invalid date).
     */
    fun parseEditedValue(
        input: String,
        format: ColumnFormat?,
        previousValue: CellValue,
        date1904: Boolean
    ): CellValue? {
        if (input.isEmpty()) return CellValue.Empty
        val type = format?.type ?: FormatType.AUTO
        return when (type) {
            FormatType.INTEGER -> {
                val parsed = parseIntegerInput(input) ?: return null
                CellValue.Num(parsed.toDouble())
            }
            FormatType.DATE -> {
                if (input.isBlank()) return CellValue.Empty
                val date = DateSerial.parseUserDate(input, format?.datePattern) ?: return null
                CellValue.Num(DateSerial.localDateToSerial(date, date1904))
            }
            FormatType.CUSTOM -> {
                val pattern = format?.customPattern
                if (!pattern.isNullOrBlank() && DateSerial.isDatePattern(pattern)) {
                    if (input.isBlank()) return CellValue.Empty
                    val date = DateSerial.parseUserDate(input, pattern) ?: return null
                    CellValue.Num(DateSerial.localDateToSerial(date, date1904))
                } else {
                    val asNum = parseCleanNumber(input)
                    if (asNum != null && (previousValue is CellValue.Num || !pattern.isNullOrBlank())) {
                        CellValue.Num(asNum)
                    } else {
                        CellValue.Text(input)
                    }
                }
            }
            FormatType.TEXT -> CellValue.Text(input)
            FormatType.AUTO -> {
                if (previousValue is CellValue.Num) {
                    val asNum = input.trim().toDoubleOrNull()
                    if (asNum != null && !hasLeadingZeroNumberIssue(input.trim())) {
                        return CellValue.Num(asNum)
                    }
                }
                CellValue.Text(input)
            }
        }
    }

    fun hasLeadingZeroNumberIssue(trimmed: String): Boolean {
        val unsigned = trimmed.removePrefix("-").removePrefix("+")
        return unsigned.length > 1 && unsigned.startsWith('0') && !unsigned.startsWith("0.")
    }
}
