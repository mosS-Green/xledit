package com.xledit.app.data.repository

import android.content.Context
import com.xledit.app.core.dispatchers.AppDispatchers
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.data.google.DriveApi
import com.xledit.app.data.google.GoogleAuthClient
import com.xledit.app.data.google.SheetsLinkParser
import com.xledit.app.data.storage.WorkingCopyStore
import com.xledit.app.data.xlsx.XlsxReader
import com.xledit.app.data.xlsx.XlsxWriter
import com.xledit.app.domain.model.ExportScope
import com.xledit.app.domain.model.GoogleUploadResult
import com.xledit.app.domain.model.Project
import com.xledit.app.domain.model.SourceRef
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.repository.GoogleSheetsRepository
import com.xledit.app.domain.repository.ProjectRepository
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class GoogleSheetsRepositoryImpl(
    private val context: Context,
    private val driveApi: DriveApi,
    private val googleAuthClient: GoogleAuthClient,
    private val workingCopyStore: WorkingCopyStore,
    private val projectRepository: ProjectRepository,
    private val dispatchers: AppDispatchers
) : GoogleSheetsRepository {

    override suspend fun importFromLink(urlOrId: String): AppResult<Pair<Project, Workbook>> =
        withContext(dispatchers.io) {
            val parsed = SheetsLinkParser.parse(urlOrId)
                ?: return@withContext AppResult.Failure(
                    AppError.Validation("Not a valid Google Sheets link or spreadsheet ID.")
                )

            val tempFile = File.createTempFile("xledit_gs_", ".xlsx", context.cacheDir)
            try {
                val publicRes = driveApi.downloadPublicXlsx(parsed.fileId, tempFile)
                var fetchedTitle: String? = null

                when (publicRes) {
                    is AppResult.Failure -> return@withContext publicRes
                    is AppResult.Success -> when (val outcome = publicRes.data) {
                        is DriveApi.DownloadOutcome.Downloaded -> {
                            fetchedTitle = outcome.suggestedTitle
                        }
                        DriveApi.DownloadOutcome.RequiresSignIn -> {
                            val tokenRes = googleAuthClient.requestDriveAccessToken()
                            if (tokenRes is AppResult.Failure) return@withContext tokenRes
                            val token = (tokenRes as AppResult.Success).data
                            val privateRes = driveApi.downloadPrivateXlsx(parsed.fileId, token, tempFile)
                            when (privateRes) {
                                is AppResult.Failure -> return@withContext privateRes
                                is AppResult.Success -> when (val privOutcome = privateRes.data) {
                                    is DriveApi.DownloadOutcome.Downloaded -> {
                                        fetchedTitle = privOutcome.suggestedTitle
                                            ?: driveApi.fetchDriveFileTitle(parsed.fileId, token)
                                    }
                                    DriveApi.DownloadOutcome.RequiresSignIn -> {
                                        return@withContext AppResult.Failure(AppError.AuthRequired())
                                    }
                                }
                            }
                        }
                    }
                }

                val parsedWb = XlsxReader.read(tempFile)
                if (parsedWb is AppResult.Failure) return@withContext parsedWb
                val wbSuccess = parsedWb as AppResult.Success

                val projectId = UUID.randomUUID().toString()
                val saveRes = workingCopyStore.save(projectId, wbSuccess.data, 1L)
                if (saveRes is AppResult.Failure) return@withContext saveRes

                val firstSheet = wbSuccess.data.sheets.firstOrNull()
                val project = Project(
                    id = projectId,
                    name = fetchedTitle ?: firstSheet?.name ?: "Google Sheet",
                    source = SourceRef.GoogleSheet(
                        fileId = parsed.fileId,
                        url = parsed.canonicalUrl,
                        gid = parsed.gid
                    ),
                    workingFileName = "working.json.gz",
                    lastOpenedAt = System.currentTimeMillis(),
                    rowCount = firstSheet?.rows?.size ?: 0,
                    colCount = firstSheet?.colCount ?: 0,
                    pinned = false,
                    workingRevision = 1L,
                    savedRevision = 1L
                )
                val upsert = projectRepository.upsertProject(project)
                if (upsert is AppResult.Failure) return@withContext upsert

                AppResult.Success(project to wbSuccess.data, warnings = wbSuccess.warnings)
            } finally {
                runCatching { tempFile.delete() }
            }
        }

    override suspend fun refreshGoogleProject(project: Project): AppResult<Workbook> =
        withContext(dispatchers.io) {
            val src = project.source as? SourceRef.GoogleSheet
                ?: return@withContext AppResult.Failure(AppError.Validation("This project is not linked to Google Sheets."))
            val tempFile = File.createTempFile("xledit_gs_refresh_", ".xlsx", context.cacheDir)
            try {
                val publicRes = driveApi.downloadPublicXlsx(src.fileId, tempFile)
                when (publicRes) {
                    is AppResult.Failure -> return@withContext publicRes
                    is AppResult.Success -> if (publicRes.data is DriveApi.DownloadOutcome.RequiresSignIn) {
                        val tokenRes = googleAuthClient.requestDriveAccessToken()
                        if (tokenRes is AppResult.Failure) return@withContext tokenRes
                        val token = (tokenRes as AppResult.Success).data
                        val privRes = driveApi.downloadPrivateXlsx(src.fileId, token, tempFile)
                        if (privRes is AppResult.Failure) return@withContext privRes
                    }
                }
                XlsxReader.read(tempFile)
            } finally {
                runCatching { tempFile.delete() }
            }
        }

    override suspend fun uploadToGoogleSheets(
        project: Project,
        workbook: Workbook,
        applyFilterAndSort: Boolean
    ): AppResult<GoogleUploadResult> = withContext(dispatchers.io) {
        val tokenRes = googleAuthClient.requestDriveAccessToken()
        if (tokenRes is AppResult.Failure) return@withContext tokenRes
        val token = (tokenRes as AppResult.Success).data

        val buffer = ByteArrayOutputStream()
        val writeRes = XlsxWriter.write(
            workbook = workbook,
            scope = ExportScope.ALL_SHEETS,
            applyFilterAndSort = applyFilterAndSort,
            outputStream = buffer
        )
        if (writeRes is AppResult.Failure) return@withContext writeRes
        val bytes = buffer.toByteArray()

        val googleSrc = project.source as? SourceRef.GoogleSheet
        if (googleSrc != null) {
            val patchRes = driveApi.updateExistingSheet(googleSrc.fileId, token, bytes)
            if (patchRes is AppResult.Success) {
                return@withContext patchRes
            }
        }
        driveApi.createNewGoogleSheet(project.name, token, bytes)
    }
}
