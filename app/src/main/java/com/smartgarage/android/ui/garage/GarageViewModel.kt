package com.smartgarage.android.ui.garage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smartgarage.android.data.VehicleRepository
import com.smartgarage.android.data.remote.VehicleSummary
import com.smartgarage.android.ui.appContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GarageUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val vehicles: List<VehicleSummary> = emptyList(),
    val error: String? = null,
)

class GarageViewModel(private val repository: VehicleRepository) : ViewModel() {

    private val _state = MutableStateFlow(GarageUiState())
    val state: StateFlow<GarageUiState> = _state.asStateFlow()

    init { load(initial = true) }

    fun refresh() = load(initial = false)

    /** Signed out: forget the previous account's cars. */
    fun clear() { _state.value = GarageUiState(loading = false) }

    private fun load(initial: Boolean) {
        _state.update { it.copy(loading = initial, refreshing = !initial, error = null) }
        viewModelScope.launch {
            try {
                val vehicles = repository.listVehicles()
                _state.update { it.copy(loading = false, refreshing = false, vehicles = vehicles, error = null) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, refreshing = false, error = e.message ?: "Could not reach the backend") }
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { GarageViewModel(appContainer.repository) }
        }
    }
}
