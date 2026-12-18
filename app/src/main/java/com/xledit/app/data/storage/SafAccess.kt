package com.xledit.app.data.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.data.xlsx.ImportLimits
import java.io.File
import java.io.FileOutputStream

data class UriMeta(
    val displayName: String,
    val mimeType: String,
    val canWrite: Boolean
)

class SafAccess(private val context: Context) {

    fun takePersistablePermission(uri: Uri): Boolean {
        val resolver = context.contentResolver
        return try {
            val writeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.takePersistableUriPermission(uri, writeFlags)
            true
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Throwable) {
                // Non-persistable URI (e.g. from external share intent)
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun inspectUri(uri: Uri, fallbackName: String? = null): UriMeta {
        val resolver = context.contentResolver
        val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        var name = fallbackName
        if (name.isNullOrBlank()) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) name = cursor.getString(idx)
                    }
                }
            }
        }
        val cleanName = name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Spreadsheet"

        val canWrite = isUriWritable(uri)
        return UriMeta(displayName = cleanName, mimeType = mime, canWrite = canWrite)
    }

    fun isUriAccessible(uriString: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return try {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun isUriWritable(uri: Uri): Boolean {
        val persisted = context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri }
        if (persisted != null) return persisted.isWritePermission
        return false
    }

    fun copyToTempFile(uri: Uri): AppResult<File> {
        val resolver = context.contentResolver
        val tempFile = File.createTempFile("xledit_import_", ".tmp", context.cacheDir)
        return try {
            val input = resolver.openInputStream(uri)
                ?: return AppResult.Failure(AppError.PermissionDenied("Unable to open the selected file."))
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > ImportLimits.MAX_FILE_BYTES) {
                            tempFile.delete()
                            return AppResult.Failure(AppError.FileTooLarge("File exceeds the 100 MB size limit."))
                        }
                        dst.write(buf, 0, n)
                    }
                }
            }
            AppResult.Success(tempFile)
        } catch (se: SecurityException) {
            tempFile.delete()
            AppResult.Failure(AppError.PermissionDenied("Permission denied reading file.", se.message))
        } catch (t: Throwable) {
            tempFile.delete()
            AppResult.Failure(AppError.Io("Failed to read file: ${t.message}", t.stackTraceToString()))
        }
    }

    fun createExportCacheFile(fileName: String): File {
        val dir = File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "export" }
        return File(dir, safeName)
    }

    fun purgeOldExportCache() {
        runCatching {
            val dir = File(context.cacheDir, "exports")
            if (!dir.exists()) return
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            dir.listFiles()?.forEach { f ->
                if (f.lastModified() < cutoff) f.delete()
            }
        }
    }
}
