package com.xledit.app.data.storage

import android.content.Context
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import com.xledit.app.domain.model.Project
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

class ProjectStore(private val context: Context) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val projectsDir: File
        get() = File(context.filesDir, "projects").apply { if (!exists()) mkdirs() }

    private val indexFile: File get() = File(projectsDir, "index.json")
    private val backupFile: File get() = File(projectsDir, "index.json.bak")

    suspend fun loadAll(): List<Project> = mutex.withLock {
        loadAllInternal()
    }

    suspend fun saveAll(projects: List<Project>): AppResult<Unit> = mutex.withLock {
        saveAllInternal(projects)
    }

    suspend fun update(transform: (List<Project>) -> List<Project>): AppResult<List<Project>> = mutex.withLock {
        val current = loadAllInternal()
        val next = transform(current)
        when (val res = saveAllInternal(next)) {
            is AppResult.Failure -> res
            is AppResult.Success -> AppResult.Success(next)
        }
    }

    fun deleteWorkingDirectory(projectId: String) {
        runCatching {
            File(projectsDir, projectId).deleteRecursively()
        }
    }

    private fun loadAllInternal(): List<Project> {
        parseIndexFile(indexFile)?.let { return it }
        parseIndexFile(backupFile)?.let { return it }
        return emptyList()
    }

    private fun parseIndexFile(file: File): List<Project>? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            val content = file.readText()
            json.decodeFromString<List<Project>>(content)
        }.getOrNull()
    }

    private fun saveAllInternal(projects: List<Project>): AppResult<Unit> {
        return try {
            val encoded = json.encodeToString(projects)
            val tmp = File(projectsDir, "index.json.tmp")
            FileOutputStream(tmp).use { fos ->
                fos.write(encoded.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (indexFile.exists()) {
                runCatching { indexFile.copyTo(backupFile, overwrite = true) }
            }
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(encoded)
                tmp.delete()
            }
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Io("Failed to save project list: ${t.message}", t.stackTraceToString()))
        }
    }
}
