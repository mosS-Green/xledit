package com.xledit.app.data.google

import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.data.xlsx.ImportLimits
import com.xledit.app.domain.model.GoogleUploadResult
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class DriveApi {
    companion object {
        private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        private const val SHEETS_MIME = "application/vnd.google-apps.spreadsheet"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    sealed interface DownloadOutcome {
        data class Downloaded(val file: File, val suggestedTitle: String?) : DownloadOutcome
        data object RequiresSignIn : DownloadOutcome
    }

    fun downloadPublicXlsx(fileId: String, tempFile: File): AppResult<DownloadOutcome> {
        val url = "https://docs.google.com/spreadsheets/d/$fileId/export?format=xlsx"
        val request = Request.Builder().url(url).get().build()
        return executeDownload(request, tempFile, treatAuthRedirectAsPrivate = true)
    }

    fun downloadPrivateXlsx(fileId: String, accessToken: String, tempFile: File): AppResult<DownloadOutcome> {
        val url = "https://www.googleapis.com/drive/v3/files/$fileId/export?mimeType=$XLSX_MIME"
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return executeDownload(request, tempFile, treatAuthRedirectAsPrivate = false)
    }

    fun fetchDriveFileTitle(fileId: String, accessToken: String): String? {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId?fields=name")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                json.optString("name").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    fun updateExistingSheet(fileId: String, accessToken: String, xlsxBytes: ByteArray): AppResult<GoogleUploadResult> {
        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media&fields=id,webViewLink")
            .addHeader("Authorization", "Bearer $accessToken")
            .patch(xlsxBytes.toRequestBody(XLSX_MIME.toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return AppResult.Failure(
                        AppError.Network("Drive update failed (HTTP ${resp.code}).", body)
                    )
                }
                val json = runCatching { JSONObject(body) }.getOrNull()
                val id = json?.optString("id")?.takeIf { it.isNotBlank() } ?: fileId
                val link = json?.optString("webViewLink")?.takeIf { it.isNotBlank() }
                    ?: "https://docs.google.com/spreadsheets/d/$id/edit"
                AppResult.Success(GoogleUploadResult(id, link, updatedExisting = true))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            AppResult.Failure(AppError.Network("Network error updating Google Sheet: ${io.message}"))
        }
    }

    fun createNewGoogleSheet(
        title: String,
        accessToken: String,
        xlsxBytes: ByteArray
    ): AppResult<GoogleUploadResult> {
        val metaJson = JSONObject()
            .put("name", title.ifBlank { "xledit export" })
            .put("mimeType", SHEETS_MIME)
            .toString()

        val multipartBody = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metaJson.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(xlsxBytes.toRequestBody(XLSX_MIME.toMediaType()))
            .build()

        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,webViewLink")
            .addHeader("Authorization", "Bearer $accessToken")
            .post(multipartBody)
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return AppResult.Failure(
                        AppError.Network("Upload to Google Sheets failed (HTTP ${resp.code}).", body)
                    )
                }
                val json = runCatching { JSONObject(body) }.getOrNull()
                val id = json?.optString("id")?.takeIf { it.isNotBlank() }
                    ?: return AppResult.Failure(AppError.Network("Drive did not return a file ID."))
                val link = json.optString("webViewLink").takeIf { it.isNotBlank() }
                    ?: "https://docs.google.com/spreadsheets/d/$id/edit"
                AppResult.Success(GoogleUploadResult(id, link, updatedExisting = false))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            AppResult.Failure(AppError.Network("Network error uploading to Google Sheets: ${io.message}"))
        }
    }

    private fun executeDownload(
        request: Request,
        tempFile: File,
        treatAuthRedirectAsPrivate: Boolean
    ): AppResult<DownloadOutcome> {
        return try {
            client.newCall(request).execute().use { resp ->
                val finalHost = resp.request.url.host.lowercase()
                if (treatAuthRedirectAsPrivate &&
                    (finalHost.contains("accounts.google.com") || resp.code == 401 || resp.code == 403)
                ) {
                    return AppResult.Success(DownloadOutcome.RequiresSignIn)
                }
                if (resp.code == 404) {
                    return AppResult.Failure(AppError.NotFound("Google Sheet not found or deleted."))
                }
                if (resp.code == 401 || resp.code == 403) {
                    return AppResult.Failure(AppError.AuthRequired("Access denied by Google Drive (HTTP ${resp.code})."))
                }
                if (!resp.isSuccessful) {
                    return AppResult.Failure(AppError.Network("Download failed (HTTP ${resp.code})."))
                }

                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("text/html")) {
                    return if (treatAuthRedirectAsPrivate) {
                        AppResult.Success(DownloadOutcome.RequiresSignIn)
                    } else {
                        AppResult.Failure(AppError.Network("Google returned an HTML page instead of a spreadsheet."))
                    }
                }

                val body = resp.body ?: return AppResult.Failure(AppError.Network("Empty response from Google."))
                val contentLen = body.contentLength()
                if (contentLen > ImportLimits.MAX_FILE_BYTES) {
                    return AppResult.Failure(AppError.FileTooLarge("Spreadsheet exceeds the 100 MB limit."))
                }

                val disposition = resp.header("Content-Disposition").orEmpty()
                val title = parseFilenameFromDisposition(disposition)

                body.byteStream().use { input ->
                    val headerBuf = ByteArray(4)
                    val headerRead = input.read(headerBuf)
                    if (headerRead < 2 || headerBuf[0] != 'P'.code.toByte() || headerBuf[1] != 'K'.code.toByte()) {
                        return if (treatAuthRedirectAsPrivate) {
                            AppResult.Success(DownloadOutcome.RequiresSignIn)
                        } else {
                            AppResult.Failure(AppError.Parse("Downloaded response was not a valid .xlsx file."))
                        }
                    }

                    FileOutputStream(tempFile).use { out ->
                        out.write(headerBuf, 0, headerRead)
                        var total = headerRead.toLong()
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > ImportLimits.MAX_FILE_BYTES) {
                                return AppResult.Failure(AppError.FileTooLarge("Spreadsheet exceeds the 100 MB limit."))
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }

                AppResult.Success(DownloadOutcome.Downloaded(tempFile, title))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            AppResult.Failure(AppError.Network("Could not reach Google Sheets: ${io.message}"))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Network("Failed to download Google Sheet: ${t.message}", t.stackTraceToString()))
        }
    }

    private fun parseFilenameFromDisposition(disposition: String): String? {
        if (disposition.isBlank()) return null
        val utf8Match = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(disposition)
        if (utf8Match != null) {
            return runCatching {
                java.net.URLDecoder.decode(utf8Match.groupValues[1], "UTF-8")
                    .removeSuffix(".xlsx")
            }.getOrNull()
        }
        val simpleMatch = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(disposition)
        return simpleMatch?.groupValues?.getOrNull(1)?.removeSuffix(".xlsx")?.trim()?.takeIf { it.isNotBlank() }
    }
}
