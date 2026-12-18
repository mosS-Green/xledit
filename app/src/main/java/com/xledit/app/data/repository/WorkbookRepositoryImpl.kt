package com.xledit.app.data.repository

import android.content.Context
import android.net.Uri
import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.data.csv.CsvReader
import com.xledit.app.data.csv.CsvWriter
import com.xledit.app.data.storage.SafAccess
import com.xledit.app.data.storage.WorkingCopyStore
import com.xledit.app.data.xlsx.XlsxReader
import com.xledit.app.data.xlsx.XlsxWriter
import com.xledit.app.domain.model.ExportScope
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.SourceRef
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.model.WorkingCopy
import com.xledit.app.domain.repository.ProjectRepository
import com.xledit.app.domain.repository.WorkbookRepository
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.util.UUID

class WorkbookRepositoryImpl(
    private val context: Context,
    private val safAccess: SafAccess,
    private val workingCopyStore: WorkingCopyStore,
    private val projectRepository: ProjectRepository,
    private val dispatchers: AppDispatchers
) : WorkbookRepository {

    override suspend fun loadWorkingCopy(project: Project): AppResult<WorkingCopy> = withContext(dispatchers.io) {
        workingCopyStore.load(project.id)
    }

    override suspend fun saveWorkingCopy(
        projectId: String,
        workbook: Workbook,
        revision: Long
    ): AppResult<Unit> = withContext(dispatchers.io) {
        workingCopyStore.save(projectId, workbook, revision)
    }

    override fun saveWorkingCopySync(projectId: String, workbook: Workbook, revision: Long) {
        workingCopyStore.save(projectId, workbook, revision)
    }

    override suspend fun importFromUri(
        uriString: String,
        suggestedName: String?
    ): AppResult<Pair<Project, Workbook>> = withContext(dispatchers.io) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            ?: return@withContext AppResult.Failure(AppError.Validation("Invalid file URI."))

        val canWrite = safAccess.takePersistablePermission(uri)
        val meta = safAccess.inspectUri(uri, suggestedName)
        val tempRes = safAccess.copyToTempFile(uri)
        if (tempRes is AppResult.Failure) return@withContext tempRes
        val tempFile = (tempRes as AppResult.Success).data

        try {
            val isZipMagic = runCatching {
                FileInputStream(tempFile).use { fis ->
                    val b0 = fis.read()
                    val b1 = fis.read()
                    b0 == 'P'.code && b1 == 'K'.code
                }
            }.getOrDefault(false)

            val lowerName = meta.displayName.lowercase()
            val lowerMime = meta.mimeType.lowercase()
            val isCsv = !isZipMagic && (
                lowerName.endsWith(".csv") ||
                    lowerMime.contains("csv") ||
                    lowerMime == "text/plain"
                )
            val isXlsx = isZipMagic || lowerName.endsWith(".xlsx") || lowerMime.contains("spreadsheetml")

            val parseResult: AppResult<Workbook> = when {
                isCsv -> CsvReader.read(tempFile, meta.displayName.substringBeforeLast('.'))
                isXlsx -> XlsxReader.read(tempFile)
                else -> CsvReader.read(tempFile, meta.displayName.substringBeforeLast('.'))
            }

            if (parseResult is AppResult.Failure) return@withContext parseResult
            val parsed = parseResult as AppResult.Success

            val projectId = UUID.randomUUID().toString()
            val saveWc = workingCopyStore.save(projectId, parsed.data, 1L)
            if (saveWc is AppResult.Failure) return@withContext saveWc

            val firstSheet = parsed.data.sheets.firstOrNull()
            val cleanTitle = meta.displayName
                .removeSuffix(".xlsx")
                .removeSuffix(".XLSX")
                .removeSuffix(".csv")
                .removeSuffix(".CSV")
                .ifBlank { "Spreadsheet" }

            val mimeForSource = when {
                isCsv -> "text/csv"
                else -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            }

            val project = Project(
                id = projectId,
                name = cleanTitle,
                source = SourceRef.LocalUri(uriString = uriString, mime = mimeForSource, canWrite = canWrite),
                workingFileName = "working.json.gz",
                lastOpenedAt = System.currentTimeMillis(),
                rowCount = firstSheet?.rows?.size ?: 0,
                colCount = firstSheet?.colCount ?: 0,
                pinned = false,
                workingRevision = 1L,
                savedRevision = 1L
            )
            val upsertRes = projectRepository.upsertProject(project)
            if (upsertRes is AppResult.Failure) return@withContext upsertRes

            AppResult.Success(project to parsed.data, warnings = parsed.warnings)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    override suspend fun saveToOriginalSource(
        project: Project,
        workbook: Workbook
    ): AppResult<Project> = withContext(dispatchers.io) {
        val src = project.source as? SourceRef.LocalUri
            ?: return@withContext AppResult.Failure(AppError.PermissionDenied("This project has no writable local file."))

        if (!src.canWrite) {
            return@withContext AppResult.Failure(AppError.PermissionDenied("Write permission was not granted for the original file. Use Save as… instead."))
        }

        val uri = runCatching { Uri.parse(src.uriString) }.getOrNull()
            ?: return@withContext AppResult.Failure(AppError.PermissionDenied("Original file URI is invalid."))

        val isCsv = src.mime.contains("csv", ignoreCase = true) || project.name.endsWith(".csv", ignoreCase = true)
        val buffer = ByteArrayOutputStream()
        val writeRes = if (isCsv) {
            val sheet = workbook.sheets.getOrNull(workbook.activeSheetIndex)
                ?: return@withContext AppResult.Failure(AppError.Validation("No sheet to save."))
            CsvWriter.write(
                sheet = sheet,
                date1904 = workbook.date1904,
                applyFilterAndSort = false,
                includeBom = true,
                rawValues = false,
                outputStream = buffer
            )
        } else {
            XlsxWriter.write(
                workbook = workbook,
                scope = ExportScope.ALL_SHEETS,
                applyFilterAndSort = false,
                outputStream = buffer
            )
        }
        if (writeRes is AppResult.Failure) return@withContext writeRes

        try {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext AppResult.Failure(
                    AppError.PermissionDenied("Original file can no longer be written. Use Save as… instead.")
                )
            out.use { stream ->
                stream.write(buffer.toByteArray())
                stream.flush()
            }
            val updated = project.copy(
                savedRevision = project.workingRevision,
                lossySaveAcknowledged = true,
                sourceUnavailable = false
            )
            projectRepository.upsertProject(updated)
            AppResult.Success(updated)
        } catch (se: SecurityException) {
            projectRepository.updateProject(project.id) {
                it.copy(source = src.copy(canWrite = false))
            }
            AppResult.Failure(AppError.PermissionDenied("Write permission was revoked. Use Save as… instead.", se.message))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Failed to save to original file: ${t.message}", t.stackTraceToString()))
        }
    }

    override suspend fun replaceFromWorkbook(projectId: String, workbook: Workbook): AppResult<Project> =
        withContext(dispatchers.io) {
            val current = projectRepository.getProject(projectId)
                ?: return@withContext AppResult.Failure(AppError.NotFound("Project not found."))
            val newRev = current.workingRevision + 1L
            val saveRes = workingCopyStore.save(projectId, workbook, newRev)
            if (saveRes is AppResult.Failure) return@withContext saveRes
            val firstSheet = workbook.sheets.firstOrNull()
            projectRepository.updateProject(projectId) {
                it.copy(
                    workingRevision = newRev,
                    savedRevision = newRev,
                    rowCount = firstSheet?.rows?.size ?: 0,
                    colCount = firstSheet?.colCount ?: 0,
                    lastOpenedAt = System.currentTimeMillis()
                )
            }
        }
}
