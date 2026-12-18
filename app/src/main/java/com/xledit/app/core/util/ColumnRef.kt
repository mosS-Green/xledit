package com.xledit.app.core.util

object ColumnRef {
    const val MAX_EXCEL_COLUMNS = 16_384
    const val MAX_EXCEL_ROWS = 1_048_576

    /** Converts a 0-based column index to Excel column letters (0 -> A, 25 -> Z, 26 -> AA). */
    fun indexToLetters(index: Int): String {
        if (index < 0) return ""
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    /** Converts Excel column letters (case-insensitive) to a 0-based index, or null if invalid. */
    fun lettersToIndex(letters: String): Int? {
        val trimmed = letters.trim().uppercase()
        if (trimmed.isEmpty() || trimmed.length > 4) return null
        var acc = 0L
        for (ch in trimmed) {
            if (ch !in 'A'..'Z') return null
            acc = acc * 26L + (ch.code - 'A'.code + 1)
        }
        val idx = acc - 1L
        return if (idx in 0L until MAX_EXCEL_COLUMNS.toLong()) idx.toInt() else null
    }

    /**
     * Parses either a 1-based column number ("3" -> 2) or column letters ("C" -> 2).
     * Returns 0-based index or null if invalid.
     */
    fun parseColInput(input: String): Int? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val asInt = trimmed.toIntOrNull()
        if (asInt != null) {
            return if (asInt in 1..MAX_EXCEL_COLUMNS) asInt - 1 else null
        }
        return lettersToIndex(trimmed)
    }

    /** Parses an Excel cell coordinate like "B7" into (rowIndex0Based, colIndex0Based), or null. */
    fun parseCellRef(ref: String): Pair<Int, Int>? {
        val trimmed = ref.trim()
        if (trimmed.isEmpty()) return null
        var split = 0
        while (split < trimmed.length && trimmed[split].isLetter()) {
            split++
        }
        if (split == 0 || split == trimmed.length) return null
        val colPart = trimmed.substring(0, split)
        val rowPart = trimmed.substring(split)
        val colIdx = lettersToIndex(colPart) ?: return null
        val rowNum = rowPart.toIntOrNull() ?: return null
        if (rowNum < 1 || rowNum > MAX_EXCEL_ROWS) return null
        return (rowNum - 1) to colIdx
    }

    fun formatCellRef(rowIndex: Int, colIndex: Int): String =
        "${indexToLetters(colIndex)}${rowIndex + 1}"
}

fun <T> List<T>.safeGet(index: Int): T? =
    if (index in indices) this[index] else null
