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

class SettingsViewModel(private val store: SettingsStore, private val use: (String) -> Unit) : ViewModel() {

    val settings: StateFlow<AppSettings?> = store.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Saves the address; [then] runs once it is stored. */
    fun setBackendUrl(url: String, then: () -> Unit = {}) = viewModelScope.launch { store.setBackendUrl(url); use(url.trim()); then() }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { store.setThemeMode(mode) }

    companion object {
        val Factory = viewModelFactory {
            initializer { appContainer.let { SettingsViewModel(it.settingsStore, it::useBackend) } }
        }
    }
}
