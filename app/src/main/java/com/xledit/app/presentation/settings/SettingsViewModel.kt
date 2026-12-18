package com.xledit.app.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xledit.app.domain.model.AppSettings
import com.xledit.app.domain.model.ThemePreference
import com.xledit.app.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val handler = CoroutineExceptionHandler { _, _ -> }

    val settings: StateFlow<AppSettings> = settingsRepository.observeSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), AppSettings())

    fun setTheme(theme: ThemePreference) {
        viewModelScope.launch(handler) {
            settingsRepository.setTheme(theme)
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch(handler) {
            settingsRepository.setDynamicColor(enabled)
        }
    }

    fun setCsvUtf8BomDefault(enabled: Boolean) {
        viewModelScope.launch(handler) {
            settingsRepository.setCsvUtf8BomDefault(enabled)
        }
    }
}
