package com.xledit.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.data.csv.CsvWriter
import com.xledit.app.data.pdf.PdfExporter
import com.xledit.app.data.storage.SafAccess
import com.xledit.app.data.xlsx.XlsxWriter
import com.xledit.app.domain.model.ExportFormat
import com.xledit.app.domain.model.ExportOptions
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.repository.ExportRepository
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.io.OutputStream

class ExportRepositoryImpl(
    private val context: Context,
    private val safAccess: SafAccess,
    private val dispatchers: AppDispatchers
) : ExportRepository {

    override suspend fun exportToUri(
        project: Project,
        workbook: Workbook,
        options: ExportOptions,
        destinationUriString: String
    ): AppResult<Unit> = withContext(dispatchers.io) {
        val uri = runCatching { Uri.parse(destinationUriString) }.getOrNull()
            ?: return@withContext AppResult.Failure(AppError.Validation("Invalid destination URI."))
        return@withContext try {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext AppResult.Failure(AppError.PermissionDenied("Could not open destination for writing."))
            out.use { stream ->
                writeToStream(project, workbook, options, stream)
            }
        } catch (se: SecurityException) {
            AppResult.Failure(AppError.PermissionDenied("Permission lost while saving file.", se.message))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Export failed: ${t.message}", t.stackTraceToString()))
        }
    }

    override suspend fun exportToShareCache(
        project: Project,
        workbook: Workbook,
        options: ExportOptions
    ): AppResult<String> = withContext(dispatchers.io) {
        val ext = when (options.format) {
            ExportFormat.XLSX -> "xlsx"
            ExportFormat.CSV -> "csv"
            ExportFormat.PDF -> "pdf"
        }
        val file = safAccess.createExportCacheFile("${project.name}.$ext")
        val writeRes = try {
            FileOutputStream(file).use { fos ->
                writeToStream(project, workbook, options, fos)
            }
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Failed to write share file: ${t.message}", t.stackTraceToString()))
        }
        if (writeRes is AppResult.Failure) return@withContext writeRes

        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        AppResult.Success(shareUri.toString())
    }

    private suspend fun writeToStream(
        project: Project,
        workbook: Workbook,
        options: ExportOptions,
        stream: OutputStream
    ): AppResult<Unit> = when (options.format) {
        ExportFormat.XLSX -> XlsxWriter.write(
            workbook = workbook,
            scope = options.scope,
            applyFilterAndSort = options.applyFilterAndSort,
            outputStream = stream
        )
        ExportFormat.CSV -> {
            val sheet = workbook.sheets.getOrNull(workbook.activeSheetIndex)
                ?: return AppResult.Failure(AppError.Validation("No sheet available to export."))
            CsvWriter.write(
                sheet = sheet,
                date1904 = workbook.date1904,
                applyFilterAndSort = options.applyFilterAndSort,
                includeBom = options.csvIncludeBom,
                rawValues = options.csvRawValues,
                outputStream = stream
            )
        }
        ExportFormat.PDF -> PdfExporter.export(
            projectName = project.name,
            workbook = workbook,
            scope = options.scope,
            applyFilterAndSort = options.applyFilterAndSort,
            options = options.pdfOptions,
            outputStream = stream
        )
    }
}
