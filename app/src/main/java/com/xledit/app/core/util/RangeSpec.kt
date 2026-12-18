package com.xledit.app.core.util

sealed interface RangeParseResult {
    data class Valid(
        val indices: List<Int>,
        val clampedWarning: String? = null
    ) : RangeParseResult

    data class Invalid(val message: String) : RangeParseResult
}

object RangeSpec {
    /**
     * Parses row ranges (1-based numbers) or column ranges (1-based numbers or letters).
     * Supports: "5", "3-9", "3:9", "2,4,6-8", "C", "B:D", mixed lists.
     * Reversed ranges are normalised; out-of-bounds values are clamped with a warning.
     * Returned indices are sorted, distinct, 0-based.
     */
    fun parse(
        input: String,
        maxCount: Int,
        allowLetters: Boolean,
        itemLabel: String = if (allowLetters) "columns" else "rows"
    ): RangeParseResult {
        if (maxCount <= 0) {
            return RangeParseResult.Invalid("No $itemLabel available.")
        }
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return RangeParseResult.Invalid("Enter at least one ${if (allowLetters) "column" else "row"}.")
        }

        val tokens = trimmed.split(',')
        val collected = sortedSetOf<Int>()
        var clamped = false

        for (rawToken in tokens) {
            val token = rawToken.trim()
            if (token.isEmpty()) {
                return RangeParseResult.Invalid("Unexpected empty item in list.")
            }

            val sepIndex = token.indexOfFirst { it == '-' || it == ':' }
            if (sepIndex < 0) {
                val parsed = parseEndpoint(token, allowLetters)
                    ?: return RangeParseResult.Invalid("Invalid reference \"$token\".")
                if (parsed !in 0 until maxCount) {
                    clamped = true
                }
                val clampedIdx = parsed.coerceIn(0, maxCount - 1)
                collected.add(clampedIdx)
            } else {
                val secondSep = token.indexOfFirst { it == '-' || it == ':' }.let { first ->
                    token.substring(first + 1).indexOfFirst { it == '-' || it == ':' }
                }
                if (secondSep >= 0) {
                    return RangeParseResult.Invalid("Invalid range \"$token\".")
                }
                val leftRaw = token.substring(0, sepIndex).trim()
                val rightRaw = token.substring(sepIndex + 1).trim()
                if (leftRaw.isEmpty() || rightRaw.isEmpty()) {
                    return RangeParseResult.Invalid("Incomplete range \"$token\".")
                }
                val left = parseEndpoint(leftRaw, allowLetters)
                    ?: return RangeParseResult.Invalid("Invalid start \"$leftRaw\".")
                val right = parseEndpoint(rightRaw, allowLetters)
                    ?: return RangeParseResult.Invalid("Invalid end \"$rightRaw\".")

                val rawStart = minOf(left, right)
                val rawEnd = maxOf(left, right)
                if (rawStart < 0 || rawEnd >= maxCount) {
                    clamped = true
                }
                val clampedStart = rawStart.coerceIn(0, maxCount - 1)
                val clampedEnd = rawEnd.coerceIn(0, maxCount - 1)
                if (clampedStart <= clampedEnd) {
                    for (idx in clampedStart..clampedEnd) {
                        collected.add(idx)
                    }
                }
            }
        }

        if (collected.isEmpty()) {
            return RangeParseResult.Invalid("No valid $itemLabel matched.")
        }

        val warning = if (clamped) {
            "Out-of-bounds values were clamped to 1..$maxCount."
        } else {
            null
        }
        return RangeParseResult.Valid(collected.toList(), warning)
    }

    private fun parseEndpoint(raw: String, allowLetters: Boolean): Int? {
        val asInt = raw.toIntOrNull()
        if (asInt != null) {
            return if (asInt >= 1) asInt - 1 else -1
        }
        if (allowLetters) {
            return ColumnRef.lettersToIndex(raw)
        }
        return null
    }

    /** Formats sorted 0-based indices as compact 1-based summary, e.g. "rows 12–18 (7 rows)". */
    fun summarize(indices: List<Int>, isColumn: Boolean): String {
        if (indices.isEmpty()) return ""
        val sorted = indices.distinct().sorted()
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var prev = sorted[0]
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                parts.add(formatSpan(start, prev, isColumn))
                start = cur
                prev = cur
            }
        }
        parts.add(formatSpan(start, prev, isColumn))
        val noun = if (isColumn) {
            if (sorted.size == 1) "column" else "columns"
        } else {
            if (sorted.size == 1) "row" else "rows"
        }
        return "${parts.joinToString(", ")} (${sorted.size} $noun)"
    }

    private fun formatSpan(start: Int, end: Int, isColumn: Boolean): String {
        val a = if (isColumn) ColumnRef.indexToLetters(start) else "${start + 1}"
        val b = if (isColumn) ColumnRef.indexToLetters(end) else "${end + 1}"
        return if (start == end) a else "$a–$b"
    }
}
