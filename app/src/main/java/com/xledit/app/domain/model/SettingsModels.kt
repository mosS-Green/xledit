package com.xledit.app.domain.model

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK
}

data class AppSettings(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val dynamicColor: Boolean = true,
    val csvUtf8BomDefault: Boolean = true
)
