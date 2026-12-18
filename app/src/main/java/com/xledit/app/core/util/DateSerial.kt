package com.xledit.app.core.util

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToLong

object DateSerial {
    private val EPOCH_1900: LocalDate = LocalDate.of(1899, 12, 30)
    private val EPOCH_1900_PRE_BUG: LocalDate = LocalDate.of(1899, 12, 31)
    private val EPOCH_1904: LocalDate = LocalDate.of(1904, 1, 1)

    val DATE_PRESETS: List<String> = listOf(
        "dd-MMM-yy",
        "dd-MMM-yyyy",
        "dd/MM/yyyy",
        "MM/dd/yyyy",
        "yyyy-MM-dd",
        "d MMMM yyyy"
    )

    private val ACCEPTED_INPUT_PATTERNS: List<String> = listOf(
        "dd-MMM-yy",
        "d-MMM-yy",
        "dd-MMM-yyyy",
        "d-MMM-yyyy",
        "d/M/yyyy",
        "dd/MM/yyyy",
        "dd/MM/yy",
        "d/M/yy",
        "MM/dd/yyyy",
        "yyyy-MM-dd",
        "dd.MM.yyyy",
        "d.M.yyyy",
        "MMM d, yyyy",
        "d MMMM yyyy"
    )

    fun serialToLocalDate(serial: Double, date1904: Boolean = false): LocalDate? {
        if (serial.isNaN() || serial.isInfinite()) return null
        val days = floor(serial).toLong()
        if (days < 0L || days > 2_958_465L) return null // up to year 9999
        return try {
            if (date1904) {
                EPOCH_1904.plusDays(days)
            } else {
                when {
                    days < 60L -> EPOCH_1900_PRE_BUG.plusDays(days)
                    days == 60L -> LocalDate.of(1900, 2, 28) // Excel 1900 leap-year bug fallback
                    else -> EPOCH_1900.plusDays(days)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun serialToLocalDateTime(serial: Double, date1904: Boolean = false): LocalDateTime? {
        val date = serialToLocalDate(serial, date1904) ?: return null
        val frac = serial - floor(serial)
        val nanos = (frac * 86_400_000_000_000.0).roundToLong().coerceIn(0L, 86_399_999_999_999L)
        return LocalDateTime.of(date, LocalTime.ofNanoOfDay(nanos))
    }

    fun localDateToSerial(date: LocalDate, date1904: Boolean = false): Double {
        if (date1904) {
            return ChronoUnit.DAYS.between(EPOCH_1904, date).toDouble()
        }
        val days = ChronoUnit.DAYS.between(EPOCH_1900, date)
        return if (days <= 60L) {
            ChronoUnit.DAYS.between(EPOCH_1900_PRE_BUG, date).toDouble()
        } else {
            days.toDouble()
        }
    }

    fun parseUserDate(input: String, preferredPattern: String? = null): LocalDate? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val patterns = buildList {
            if (!preferredPattern.isNullOrBlank()) add(preferredPattern)
            addAll(ACCEPTED_INPUT_PATTERNS)
        }.distinct()

        for (pattern in patterns) {
            try {
                val formatter = DateTimeFormatterBuilder()
                    .parseCaseInsensitive()
                    .appendPattern(pattern)
                    .toFormatter(Locale.ENGLISH)
                return LocalDate.parse(trimmed, formatter)
            } catch (_: DateTimeParseException) {
                // try next
            } catch (_: IllegalArgumentException) {
                // skip bad pattern
            }
        }
        return null
    }

    fun parseIsoDateToSerial(iso: String, date1904: Boolean = false): Double? {
        val trimmed = iso.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            val datePart = trimmed.substringBefore('T')
            val date = LocalDate.parse(datePart, DateTimeFormatter.ISO_LOCAL_DATE)
            localDateToSerial(date, date1904)
        }.getOrNull()
    }

    fun isDatePattern(pattern: String): Boolean {
        var inQuotes = false
        for (ch in pattern) {
            if (ch == '\'') {
                inQuotes = !inQuotes
            } else if (!inQuotes && ch in charArrayOf('y', 'M', 'd', 'H', 'h', 'm', 's')) {
                return true
            }
        }
        return false
    }

    fun formatSerial(serial: Double, pattern: String, date1904: Boolean = false): String? {
        val dt = serialToLocalDateTime(serial, date1904) ?: return null
        return try {
            val formatter = DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)
            dt.format(formatter)
        } catch (_: Throwable) {
            null
        }
    }

    /** Converts a Java DateTimeFormatter pattern like "dd-MMM-yy" to Excel numFmt tokens like "dd\\-mmm\\-yy". */
    fun toExcelDateFormat(javaPattern: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < javaPattern.length) {
            val ch = javaPattern[i]
            when (ch) {
                'M' -> {
                    var count = 0
                    while (i < javaPattern.length && javaPattern[i] == 'M') {
                        count++; i++
                    }
                    repeat(count) { out.append('m') }
                }
                'y', 'd', 'h', 's' -> {
                    out.append(ch)
                    i++
                }
                'H' -> {
                    out.append('h')
                    i++
                }
                'm' -> {
                    out.append('m')
                    i++
                }
                '-', '/' -> {
                    out.append('\\').append(ch)
                    i++
                }
                '\'' -> {
                    i++
                    out.append('"')
                    while (i < javaPattern.length && javaPattern[i] != '\'') {
                        out.append(javaPattern[i])
                        i++
                    }
                    out.append('"')
                    if (i < javaPattern.length) i++
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
