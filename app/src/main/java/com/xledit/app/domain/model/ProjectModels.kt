package com.xledit.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
sealed interface SourceRef {
    @Serializable
    data class LocalUri(
        val uriString: String,
        val mime: String,
        val canWrite: Boolean
    ) : SourceRef

    @Serializable
    data class GoogleSheet(
        val fileId: String,
        val url: String,
        val gid: String? = null
    ) : SourceRef

    @Serializable
    data object None : SourceRef
}

@Serializable
enum class WorkbookViewMode {
    TABLE,
    FORM
}

@Serializable
data class ProjectUiState(
    val viewMode: WorkbookViewMode = WorkbookViewMode.TABLE,
    val activeSheetIndex: Int = 0,
    val scrollRowIdsBySheet: Map<Int, Long> = emptyMap()
)

@Serializable
data class Project(
    val id: String,
    val name: String,
    val source: SourceRef,
    val workingFileName: String,
    val lastOpenedAt: Long,
    val rowCount: Int,
    val colCount: Int,
    val pinned: Boolean = false,
    val workingRevision: Long = 1L,
    val savedRevision: Long = 1L,
    val lossySaveAcknowledged: Boolean = false,
    val sourceUnavailable: Boolean = false,
    val uiState: ProjectUiState = ProjectUiState()
) {
    val isModified: Boolean get() = workingRevision != savedRevision
}

enum class ProjectSortOrder {
    RECENT,
    NAME,
    PINNED
}

data class WorkingCopy(
    val workbook: Workbook,
    val revision: Long
)
