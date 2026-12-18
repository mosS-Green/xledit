package com.xledit.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
sealed interface CellValue {
    @Serializable
    data object Empty : CellValue

    @Serializable
    data class Text(val s: String) : CellValue

    @Serializable
    data class Num(val d: Double) : CellValue

    @Serializable
    data class Bool(val b: Boolean) : CellValue

    @Serializable
    data class Err(val code: String) : CellValue
}

@Serializable
data class Cell(
    val value: CellValue = CellValue.Empty,
    val formula: String? = null
)

@Serializable
data class Row(
    val id: Long,
    val cells: List<Cell>
)

@Serializable
data class CellRange(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int
)

@Serializable
data class HeaderConfig(
    val headRowIndex: Int,
    val headStartCol: Int,
    val headEndCol: Int,
    val titleCol: Int = 0
)

@Serializable
enum class FormatType {
    AUTO,
    TEXT,
    INTEGER,
    DATE,
    CUSTOM
}

@Serializable
data class ColumnFormat(
    val type: FormatType = FormatType.AUTO,
    val datePattern: String = "dd-MMM-yy",
    val customPattern: String? = null,
    val useThousandsSeparator: Boolean = false,
    val textColorArgb: Int? = null,
    val highlightArgb: Int? = null
)

@Serializable
data class Sheet(
    val name: String,
    val rows: List<Row>,
    val colCount: Int,
    val colWidths: List<Float?> = emptyList(),
    val merges: List<CellRange> = emptyList(),
    val header: HeaderConfig? = null,
    val columnFormats: Map<Int, ColumnFormat> = emptyMap(),
    val filters: Map<Int, FilterSpec> = emptyMap(),
    val sort: SortSpec? = null,
    val isHidden: Boolean = false,
    val nextRowId: Long = (rows.maxOfOrNull { it.id } ?: 0L) + 1L
)

@Serializable
data class Workbook(
    val sheets: List<Sheet>,
    val activeSheetIndex: Int = 0,
    val date1904: Boolean = false
)
