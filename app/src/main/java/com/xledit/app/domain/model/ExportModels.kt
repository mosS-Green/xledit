package com.xledit.app.domain.model

enum class ExportFormat {
    XLSX,
    CSV,
    PDF
}

enum class ExportScope {
    ALL_SHEETS,
    CURRENT_SHEET
}

enum class PdfOrientation {
    PORTRAIT,
    LANDSCAPE
}

data class PdfOptions(
    val orientation: PdfOrientation = PdfOrientation.PORTRAIT,
    val includeRowNumbers: Boolean = false,
    val repeatHeaderRow: Boolean = true,
    val fontSizePt: Float? = null, // null = Auto
    val includeHighlights: Boolean = true
)

data class ExportOptions(
    val format: ExportFormat,
    val scope: ExportScope,
    val applyFilterAndSort: Boolean = false,
    val csvIncludeBom: Boolean = true,
    val csvRawValues: Boolean = false,
    val pdfOptions: PdfOptions = PdfOptions()
)

data class GoogleUploadResult(
    val fileId: String,
    val webViewLink: String?,
    val updatedExisting: Boolean
)
