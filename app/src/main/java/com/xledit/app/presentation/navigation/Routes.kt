package com.xledit.app.presentation.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class WorkbookRoute(val projectId: String)

@Serializable
data class FormDetailRoute(
    val projectId: String,
    val sheetIndex: Int,
    val rowId: Long
)

@Serializable
data object SettingsRoute

@Serializable
data object CrashLogRoute
