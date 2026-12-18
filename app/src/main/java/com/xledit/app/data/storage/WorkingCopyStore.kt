package com.xledit.app.data.storage

import android.content.Context
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.domain.model.Workbook
import com.xledit.app.domain.model.WorkingCopy
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
private data class WorkingCopyEnvelope(
    val revision: Long,
    val workbook: Workbook
)

class WorkingCopyStore(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()

    private fun projectDir(projectId: String): File =
        File(File(context.filesDir, "projects"), projectId).apply { if (!exists()) mkdirs() }

    private fun workingFile(projectId: String): File =
        File(projectDir(projectId), "working.json.gz")

    private fun backupFile(projectId: String): File =
        File(projectDir(projectId), "working.json.gz.bak")

    fun save(projectId: String, workbook: Workbook, revision: Long): AppResult<Unit> = synchronized(lock) {
        return try {
            val dir = projectDir(projectId)
            val target = workingFile(projectId)
            val bak = backupFile(projectId)
            val tmp = File(dir, "working.json.gz.tmp")

            val payload = json.encodeToString(WorkingCopyEnvelope(revision = revision, workbook = workbook))
            FileOutputStream(tmp).use { fos ->
                val gzip = GZIPOutputStream(fos)
                try {
                    gzip.write(payload.toByteArray(Charsets.UTF_8))
                    gzip.finish()
                    gzip.flush()
                    fos.flush()
                    runCatching { fos.fd.sync() }
                } finally {
                    gzip.close()
                }
            }
            if (target.exists()) {
                runCatching { target.copyTo(bak, overwrite = true) }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            AppResult.Success(Unit)
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(AppError.FileTooLarge("Not enough memory to save working copy."))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Failed to save working copy: ${t.message}", t.stackTraceToString()))
        }
    }

    fun load(projectId: String): AppResult<WorkingCopy> = synchronized(lock) {
        val target = workingFile(projectId)
        val bak = backupFile(projectId)
        readEnvelope(target)?.let { env ->
            return AppResult.Success(WorkingCopy(env.workbook, env.revision))
        }
        readEnvelope(bak)?.let { env ->
            return AppResult.Success(
                WorkingCopy(env.workbook, env.revision),
                warnings = listOf("Recovered working copy from backup.")
            )
        }
        return AppResult.Failure(AppError.NotFound("Working copy is missing or unreadable."))
    }

    fun duplicate(fromProjectId: String, toProjectId: String): AppResult<Unit> = synchronized(lock) {
        return when (val loaded = load(fromProjectId)) {
            is AppResult.Failure -> loaded
            is AppResult.Success -> save(toProjectId, loaded.data.workbook, 1L)
        }
    }

    private fun readEnvelope(file: File): WorkingCopyEnvelope? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            GZIPInputStream(FileInputStream(file)).use { gzip ->
                val text = gzip.readBytes().toString(Charsets.UTF_8)
                json.decodeFromString<WorkingCopyEnvelope>(text)
            }
        }.getOrNull()
    }
}
