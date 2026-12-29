package com.smartgarage.android.ui.garage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smartgarage.android.data.VehicleRepository
import com.smartgarage.android.data.remote.VehicleSummary
import com.smartgarage.android.ui.appContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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

class GarageViewModel(private val repository: VehicleRepository, signedIn: Boolean) : ViewModel() {

    private val _state = MutableStateFlow(GarageUiState())
    val state: StateFlow<GarageUiState> = _state.asStateFlow()

    private var job: Job? = null

    // Signed out there is nothing to ask the backend for.
    init { if (signedIn) load(initial = true) else clear() }

    fun refresh() = load(initial = false)

    /** Signed out: forget the previous account's cars. */
    fun clear() { job?.cancel(); _state.value = GarageUiState(loading = false) }

    private fun load(initial: Boolean) {
        _state.update { it.copy(loading = initial, refreshing = !initial, error = null) }
        job?.cancel() // Only the latest answer counts.
        job = viewModelScope.launch {
            try {
                val vehicles = repository.listVehicles()
                _state.update { it.copy(loading = false, refreshing = false, vehicles = vehicles, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, refreshing = false, error = e.message ?: "Could not reach the backend") }
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { GarageViewModel(appContainer.repository, appContainer.accounts.account.value != null) }
        }
    }
}
