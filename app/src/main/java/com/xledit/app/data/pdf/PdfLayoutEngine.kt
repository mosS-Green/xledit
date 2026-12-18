package com.xledit.app.data.pdf

import android.graphics.Paint
import android.text.TextPaint
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.PdfOrientation
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet

data class PdfTableLayout(
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val marginPt: Float,
    val fontSizePt: Float,
    val colWidthsPt: List<Float>,
    val includeRowNumberCol: Boolean,
    val rowNumberColWidthPt: Float
)

object PdfLayoutEngine {
    const val A4_SHORT_PT = 595f
    const val A4_LONG_PT = 842f
    const val MARGIN_PT = 24f
    const val FOOTER_HEIGHT_PT = 18f
    const val CELL_PAD_H_PT = 3f
    const val CELL_PAD_V_PT = 3f

    fun computeLayout(
        sheet: Sheet,
        rows: List<Row>,
        orientation: PdfOrientation,
        includeRowNumbers: Boolean,
        requestedFontSizePt: Float?,
        date1904: Boolean
    ): PdfTableLayout {
        val pageWidth = if (orientation == PdfOrientation.PORTRAIT) A4_SHORT_PT else A4_LONG_PT
        val pageHeight = if (orientation == PdfOrientation.PORTRAIT) A4_LONG_PT else A4_SHORT_PT

        val colCount = maxOf(sheet.colCount, rows.maxOfOrNull { it.cells.size } ?: 0).coerceAtLeast(1)
        val rowNumWidth = if (includeRowNumbers) {
            val digits = rows.size.coerceAtLeast(10).toString().length
            (digits * 6f + 12f).coerceIn(24f, 48f)
        } else 0f

        val availableForCols = (pageWidth - 2f * MARGIN_PT - rowNumWidth).coerceAtLeast(60f)
        val headIdx = sheet.header?.headRowIndex ?: -1

        var fontSize = requestedFontSizePt ?: 9f
        val minFontSize = 5f
        val sampleLimit = 500
        var finalWidths = List(colCount) { availableForCols / colCount }

        while (true) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = fontSize }
            val naturals = FloatArray(colCount)
            val mins = FloatArray(colCount)

            for (c in 0 until colCount) {
                var maxTextW = 0f
                var maxWordW = 0f

                // Sample header + up to 500 rows
                var sampled = 0
                if (headIdx in rows.indices) {
                    val hCell = rows[headIdx].cells.safeGet(c) ?: Cell()
                    val hText = CellFormatter.formatCell(hCell, null, isDataRow = false, date1904 = date1904).text
                    maxTextW = maxOf(maxTextW, paint.measureText(hText))
                    maxWordW = maxOf(maxWordW, measureLongestWord(hText, paint))
                }
                for (rIdx in rows.indices) {
                    if (rIdx == headIdx) continue
                    val cell = rows[rIdx].cells.safeGet(c) ?: Cell()
                    val text = CellFormatter.formatCell(
                        cell = cell,
                        format = sheet.columnFormats[c],
                        isDataRow = headIdx < 0 || rIdx > headIdx,
                        date1904 = date1904
                    ).text
                    if (text.isNotEmpty()) {
                        maxTextW = maxOf(maxTextW, paint.measureText(text))
                        maxWordW = maxOf(maxWordW, measureLongestWord(text, paint))
                        sampled++
                        if (sampled >= sampleLimit) break
                    }
                }

                naturals[c] = maxTextW.coerceIn(24f, 400f) + 6f
                mins[c] = maxOf(28f, maxWordW.coerceAtMost(90f)) + 4f
                if (mins[c] > naturals[c]) mins[c] = naturals[c]
            }

            val sumNatural = naturals.sum()
            if (sumNatural <= availableForCols) {
                val scale = (availableForCols / sumNatural.coerceAtLeast(1f)).coerceAtMost(1.6f)
                finalWidths = naturals.map { it * scale }
                break
            }

            val sumMin = mins.sum()
            if (sumMin <= availableForCols) {
                val extra = availableForCols - sumMin
                val flexSum = (0 until colCount).sumOf { (naturals[it] - mins[it]).coerceAtLeast(0f).toDouble() }.toFloat()
                finalWidths = (0 until colCount).map { c ->
                    if (flexSum <= 0.01f) {
                        mins[c] + extra / colCount
                    } else {
                        val flex = (naturals[c] - mins[c]).coerceAtLeast(0f)
                        mins[c] + extra * (flex / flexSum)
                    }
                }
                break
            }

            if (requestedFontSizePt == null && fontSize > minFontSize) {
                fontSize = (fontSize - 0.5f).coerceAtLeast(minFontSize)
            } else {
                // Uniform scale to fit page width
                val scale = availableForCols / sumMin.coerceAtLeast(1f)
                finalWidths = mins.map { it * scale }
                break
            }
        }

        return PdfTableLayout(
            pageWidthPt = pageWidth,
            pageHeightPt = pageHeight,
            marginPt = MARGIN_PT,
            fontSizePt = fontSize,
            colWidthsPt = finalWidths,
            includeRowNumberCol = includeRowNumbers,
            rowNumberColWidthPt = rowNumWidth
        )
    }

    private fun measureLongestWord(text: String, paint: TextPaint): Float {
        if (text.isEmpty()) return 0f
        var maxW = 0f
        for (token in text.split(' ', '\n', '\t')) {
            if (token.isNotEmpty()) {
                val w = paint.measureText(token)
                if (w > maxW) maxW = w
            }
        }
        return maxW
    }
}
