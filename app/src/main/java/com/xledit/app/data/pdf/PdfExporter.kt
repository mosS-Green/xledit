package com.xledit.app.data.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.safeGet
import com.xledit.app.domain.engine.FilterSortEngine
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.ExportScope
import com.xledit.app.domain.model.PdfOptions
import com.xledit.app.domain.model.Row
import com.xledit.app.domain.model.Sheet
import com.xledit.app.domain.model.Workbook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil

object PdfExporter {
    private const val MAX_PAGES = 5_000

    private data class PagePlan(
        val sheetIndex: Int,
        val sheetName: String,
        val layout: PdfTableLayout,
        val headRow: Row?,
        val headRowOriginalNum: Int?,
        val headRowHeight: Float,
        val dataRows: List<Triple<Row, Int, Float>>
    )

    suspend fun export(
        projectName: String,
        workbook: Workbook,
        scope: ExportScope,
        applyFilterAndSort: Boolean,
        options: PdfOptions,
        outputStream: OutputStream
    ): AppResult<Unit> {
        val sheets = when (scope) {
            ExportScope.ALL_SHEETS -> workbook.sheets
            ExportScope.CURRENT_SHEET -> listOfNotNull(workbook.sheets.getOrNull(workbook.activeSheetIndex))
        }.ifEmpty {
            return AppResult.Failure(AppError.Validation("No sheet to export."))
        }

        val document = PdfDocument()
        return try {
            val pages = mutableListOf<PagePlan>()

            for ((sIdx, sheet) in sheets.withIndex()) {
                coroutineContext.ensureActive()
                val visibleRows = resolveRows(sheet, workbook.date1904, applyFilterAndSort)
                if (visibleRows.isEmpty()) continue

                val layout = PdfLayoutEngine.computeLayout(
                    sheet = sheet,
                    rows = visibleRows.map { it.first },
                    orientation = options.orientation,
                    includeRowNumbers = options.includeRowNumbers,
                    requestedFontSizePt = options.fontSizePt,
                    date1904 = workbook.date1904
                )

                val bodyPaint = createTextPaint(layout.fontSizePt, bold = false)
                val headerPaint = createTextPaint(layout.fontSizePt, bold = true)

                val headIdx = sheet.header?.headRowIndex ?: -1
                val repeatHeader = options.repeatHeaderRow && headIdx >= 0
                val headerEntry = if (repeatHeader) visibleRows.firstOrNull { it.second == headIdx + 1 } else null
                val headerHeight = if (headerEntry != null) {
                    measureRowHeight(
                        sheet = sheet,
                        row = headerEntry.first,
                        isHeaderRow = true,
                        isDataRow = false,
                        layout = layout,
                        paint = headerPaint,
                        date1904 = workbook.date1904
                    )
                } else 0f

                val contentHeight = layout.pageHeightPt - 2f * layout.marginPt - PdfLayoutEngine.FOOTER_HEIGHT_PT
                var currentRows = mutableListOf<Triple<Row, Int, Float>>()
                var usedHeight = if (headerEntry != null) headerHeight else 0f

                for ((row, origRowNum) in visibleRows) {
                    coroutineContext.ensureActive()
                    if (headerEntry != null && origRowNum == headerEntry.second) continue

                    val isHeader = origRowNum == headIdx + 1
                    val isData = headIdx < 0 || origRowNum > headIdx + 1
                    val rowH = measureRowHeight(
                        sheet = sheet,
                        row = row,
                        isHeaderRow = isHeader,
                        isDataRow = isData,
                        layout = layout,
                        paint = if (isHeader) headerPaint else bodyPaint,
                        date1904 = workbook.date1904
                    )

                    val maxRowH = (contentHeight - if (headerEntry != null) headerHeight else 0f).coerceAtLeast(16f)
                    val clampedRowH = rowH.coerceAtMost(maxRowH)

                    if (currentRows.isNotEmpty() && usedHeight + clampedRowH > contentHeight) {
                        pages.add(
                            PagePlan(
                                sheetIndex = sIdx,
                                sheetName = sheet.name,
                                layout = layout,
                                headRow = headerEntry?.first,
                                headRowOriginalNum = headerEntry?.second,
                                headRowHeight = headerHeight,
                                dataRows = currentRows
                            )
                        )
                        if (pages.size >= MAX_PAGES) {
                            return AppResult.Failure(AppError.FileTooLarge("PDF exceeds the 5,000-page limit. Filter rows or narrow scope."))
                        }
                        currentRows = mutableListOf()
                        usedHeight = if (headerEntry != null) headerHeight else 0f
                    }

                    currentRows.add(Triple(row, origRowNum, clampedRowH))
                    usedHeight += clampedRowH
                }

                if (currentRows.isNotEmpty() || headerEntry != null) {
                    pages.add(
                        PagePlan(
                            sheetIndex = sIdx,
                            sheetName = sheet.name,
                            layout = layout,
                            headRow = headerEntry?.first,
                            headRowOriginalNum = headerEntry?.second,
                            headRowHeight = headerHeight,
                            dataRows = currentRows
                        )
                    )
                    if (pages.size >= MAX_PAGES) {
                        return AppResult.Failure(AppError.FileTooLarge("PDF exceeds the 5,000-page limit."))
                    }
                }
            }

            if (pages.isEmpty()) {
                // Single empty page notice
                val pageInfo = PdfDocument.PageInfo.Builder(
                    PdfLayoutEngine.A4_SHORT_PT.toInt(),
                    PdfLayoutEngine.A4_LONG_PT.toInt(),
                    1
                ).create()
                val page = document.startPage(pageInfo)
                val p = createTextPaint(10f, bold = false)
                page.canvas.drawText("$projectName — No rows to export", 24f, 48f, p)
                document.finishPage(page)
            } else {
                val totalPages = pages.size
                val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.LTGRAY
                    strokeWidth = 0.4f
                    style = Paint.Style.STROKE
                }
                val bgPaint = Paint().apply { style = Paint.Style.FILL }
                val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 7f
                    color = Color.DKGRAY
                }

                for ((pageIdx, plan) in pages.withIndex()) {
                    coroutineContext.ensureActive()
                    val sheet = sheets[plan.sheetIndex]
                    val headIdx = sheet.header?.headRowIndex ?: -1
                    val info = PdfDocument.PageInfo.Builder(
                        plan.layout.pageWidthPt.toInt(),
                        plan.layout.pageHeightPt.toInt(),
                        pageIdx + 1
                    ).create()
                    val page = document.startPage(info)
                    try {
                        val canvas = page.canvas
                        var y = plan.layout.marginPt
                        val bodyPaint = createTextPaint(plan.layout.fontSizePt, bold = false)
                        val headerPaint = createTextPaint(plan.layout.fontSizePt, bold = true)

                        if (plan.headRow != null && plan.headRowOriginalNum != null) {
                            drawRow(
                                canvas = canvas,
                                sheet = sheet,
                                row = plan.headRow,
                                origRowNum = plan.headRowOriginalNum,
                                rowHeight = plan.headRowHeight,
                                yTop = y,
                                isHeader = true,
                                isData = false,
                                layout = plan.layout,
                                basePaint = headerPaint,
                                bgPaint = bgPaint,
                                gridPaint = gridPaint,
                                includeHighlights = options.includeHighlights,
                                date1904 = workbook.date1904
                            )
                            y += plan.headRowHeight
                        }

                        for ((row, origRowNum, rowH) in plan.dataRows) {
                            val isHeader = origRowNum == headIdx + 1
                            val isData = headIdx < 0 || origRowNum > headIdx + 1
                            drawRow(
                                canvas = canvas,
                                sheet = sheet,
                                row = row,
                                origRowNum = origRowNum,
                                rowHeight = rowH,
                                yTop = y,
                                isHeader = isHeader,
                                isData = isData,
                                layout = plan.layout,
                                basePaint = if (isHeader) headerPaint else bodyPaint,
                                bgPaint = bgPaint,
                                gridPaint = gridPaint,
                                includeHighlights = options.includeHighlights,
                                date1904 = workbook.date1904
                            )
                            y += rowH
                        }

                        // Footer
                        val footerY = plan.layout.pageHeightPt - plan.layout.marginPt + 10f
                        val label = if (sheets.size > 1) "$projectName · ${plan.sheetName}" else projectName
                        canvas.drawText(label, plan.layout.marginPt, footerY, footerPaint)
                        val pageText = "page ${pageIdx + 1} of $totalPages"
                        val textW = footerPaint.measureText(pageText)
                        canvas.drawText(
                            pageText,
                            plan.layout.pageWidthPt - plan.layout.marginPt - textW,
                            footerY,
                            footerPaint
                        )
                    } finally {
                        document.finishPage(page)
                    }
                }
            }

            document.writeTo(outputStream)
            AppResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(AppError.FileTooLarge("PDF export ran out of memory."))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Failed to export PDF: ${t.message}", t.stackTraceToString()))
        } finally {
            runCatching { document.close() }
        }
    }

    private fun resolveRows(
        sheet: Sheet,
        date1904: Boolean,
        applyFilterAndSort: Boolean
    ): List<Pair<Row, Int>> {
        val idToOrigNum = HashMap<Long, Int>(sheet.rows.size)
        sheet.rows.forEachIndexed { idx, row -> idToOrigNum[row.id] = idx + 1 }
        return if (applyFilterAndSort) {
            val eval = FilterSortEngine.evaluate(sheet, date1904)
            eval.tableVisibleRowIds.mapNotNull { id ->
                eval.idToIndex[id]?.let { idx -> sheet.rows[idx] to (idToOrigNum[id] ?: (idx + 1)) }
            }
        } else {
            sheet.rows.mapIndexed { idx, row -> row to (idx + 1) }
        }
    }

    private fun createTextPaint(sizePt: Float, bold: Boolean): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePt
            color = Color.BLACK
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun measureRowHeight(
        sheet: Sheet,
        row: Row,
        isHeaderRow: Boolean,
        isDataRow: Boolean,
        layout: PdfTableLayout,
        paint: TextPaint,
        date1904: Boolean
    ): Float {
        var maxH = layout.fontSizePt + PdfLayoutEngine.CELL_PAD_V_PT * 2f + 2f
        for (c in layout.colWidthsPt.indices) {
            val colW = (layout.colWidthsPt[c] - PdfLayoutEngine.CELL_PAD_H_PT * 2f).coerceAtLeast(8f)
            val cell = row.cells.safeGet(c) ?: Cell()
            val text = CellFormatter.formatCell(
                cell = cell,
                format = if (isHeaderRow) null else sheet.columnFormats[c],
                isDataRow = isDataRow,
                date1904 = date1904
            ).text
            if (text.isNotEmpty()) {
                val sl = buildStaticLayout(text, paint, ceil(colW).toInt())
                val h = sl.height.toFloat() + PdfLayoutEngine.CELL_PAD_V_PT * 2f
                if (h > maxH) maxH = h
            }
        }
        return maxH
    }

    private fun drawRow(
        canvas: Canvas,
        sheet: Sheet,
        row: Row,
        origRowNum: Int,
        rowHeight: Float,
        yTop: Float,
        isHeader: Boolean,
        isData: Boolean,
        layout: PdfTableLayout,
        basePaint: TextPaint,
        bgPaint: Paint,
        gridPaint: Paint,
        includeHighlights: Boolean,
        date1904: Boolean
    ) {
        var x = layout.marginPt
        val yBottom = yTop + rowHeight

        if (layout.includeRowNumberCol) {
            val w = layout.rowNumberColWidthPt
            bgPaint.color = Color.rgb(240, 244, 241)
            canvas.drawRect(x, yTop, x + w, yBottom, bgPaint)
            canvas.drawRect(x, yTop, x + w, yBottom, gridPaint)
            val numLayout = buildStaticLayout(
                origRowNum.toString(),
                basePaint,
                (w - PdfLayoutEngine.CELL_PAD_H_PT * 2f).coerceAtLeast(4f).toInt()
            )
            canvas.save()
            canvas.translate(x + PdfLayoutEngine.CELL_PAD_H_PT, yTop + PdfLayoutEngine.CELL_PAD_V_PT)
            numLayout.draw(canvas)
            canvas.restore()
            x += w
        }

        for (c in layout.colWidthsPt.indices) {
            val w = layout.colWidthsPt[c]
            val fmt = if (isData) sheet.columnFormats[c] else null
            val bgColor = when {
                isHeader -> Color.rgb(232, 238, 234)
                includeHighlights && fmt?.highlightArgb != null -> fmt.highlightArgb
                else -> null
            }
            if (bgColor != null) {
                bgPaint.color = bgColor
                canvas.drawRect(x, yTop, x + w, yBottom, bgPaint)
            }
            canvas.drawRect(x, yTop, x + w, yBottom, gridPaint)

            val cell = row.cells.safeGet(c) ?: Cell()
            val text = CellFormatter.formatCell(
                cell = cell,
                format = if (isHeader) null else fmt,
                isDataRow = isData,
                date1904 = date1904
            ).text

            if (text.isNotEmpty()) {
                val cellPaint = TextPaint(basePaint)
                if (!isHeader && includeHighlights && fmt?.textColorArgb != null) {
                    cellPaint.color = fmt.textColorArgb
                }
                val textW = (w - PdfLayoutEngine.CELL_PAD_H_PT * 2f).coerceAtLeast(4f).toInt()
                val sl = buildStaticLayout(text, cellPaint, textW)
                canvas.save()
                canvas.clipRect(x + 1f, yTop + 1f, x + w - 1f, yBottom - 1f)
                canvas.translate(x + PdfLayoutEngine.CELL_PAD_H_PT, yTop + PdfLayoutEngine.CELL_PAD_V_PT)
                sl.draw(canvas)
                canvas.restore()
            }
            x += w
        }
    }

    private fun buildStaticLayout(text: String, paint: TextPaint, widthPx: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(4))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
}
