package com.smartgarage.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smartgarage.android.data.local.LocalState
import com.smartgarage.android.data.local.LocalStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Exposes on-device profile/preferences/records; `null` until DataStore has loaded once. */
class LocalViewModel(val store: LocalStore) : ViewModel() {
    val state: StateFlow<LocalState?> = store.state.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun run(block: suspend LocalStore.() -> Unit) { viewModelScope.launch { store.block() } }

    companion object {
        val Factory = viewModelFactory { initializer { LocalViewModel(appContainer.localStore) } }
    }
}
