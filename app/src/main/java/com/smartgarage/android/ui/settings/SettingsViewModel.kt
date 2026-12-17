package com.smartgarage.android.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smartgarage.android.data.settings.AppSettings
import com.smartgarage.android.data.settings.SettingsStore
import com.smartgarage.android.data.settings.ThemeMode
import com.smartgarage.android.ui.appContainer
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val store: SettingsStore) : ViewModel() {

    val settings: StateFlow<AppSettings?> = store.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setBackendUrl(url: String) = viewModelScope.launch { store.setBackendUrl(url) }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { store.setThemeMode(mode) }

    companion object {
        val Factory = viewModelFactory {
            initializer { SettingsViewModel(appContainer.settingsStore) }
        }
    }
}
