package com.smartgarage.android.ui.vehicle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smartgarage.android.data.VehicleRepository
import com.smartgarage.android.data.remote.CommandResult
import com.smartgarage.android.data.remote.VehicleState
import com.smartgarage.android.ui.appContainer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VehicleUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val state: VehicleState? = null,
    val error: String? = null,
    val commandInProgress: String? = null,
    /** Result of the most recent command, for the Sending / Success / Failed screens. */
    val outcome: CommandOutcome? = null,
    val updatedAt: Long? = null,
)

data class CommandOutcome(val tag: String, val kind: Kind, val message: String) {
    enum class Kind { SUCCESS, PENDING, FAILED }
}

class VehicleViewModel(private val repository: VehicleRepository) : ViewModel() {

    private val _ui = MutableStateFlow(VehicleUiState())
    val ui: StateFlow<VehicleUiState> = _ui.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var vehicleId: String? = null

    fun bind(id: String) {
        if (vehicleId == id && _ui.value.state != null) return
        vehicleId = id
        load(initial = true)
    }

    fun refresh() = load(initial = false)

    private fun load(initial: Boolean) {
        val id = vehicleId ?: return
        _ui.update { it.copy(loading = initial && it.state == null, refreshing = !initial, error = null) }
        viewModelScope.launch {
            try {
                val state = repository.getState(id)
                _ui.update { it.copy(loading = false, refreshing = false, state = state, error = null, updatedAt = System.currentTimeMillis()) }
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, refreshing = false, error = e.message ?: "Could not read vehicle state") }
            }
        }
    }

    fun lock() = runCommand("lock") { repository.lock(it) }
    fun unlock() = runCommand("unlock") { repository.unlock(it) }
    fun startCharge() = runCommand("charge-start") { repository.startCharge(it) }
    fun stopCharge() = runCommand("charge-stop") { repository.stopCharge(it) }
    fun setChargeLimit(percent: Int) = runCommand("charge-limit") { repository.setChargeLimit(it, percent) }

    private fun runCommand(tag: String, block: suspend (String) -> CommandResult) {
        val id = vehicleId ?: return
        if (_ui.value.commandInProgress != null) return
        _ui.update { it.copy(commandInProgress = tag, outcome = null) }
        viewModelScope.launch {
            try {
                val result = block(id)
                val text = result.message ?: friendly(tag, result)
                _messages.emit(text)
                // Reflect the new state after a command.
                val state = runCatching { repository.getState(id) }.getOrNull()
                val kind = when {
                    // Success only when the vehicle confirmed it (read-back), never on a bare "accepted".
                    result.isSuccess && result.confirmed != false -> CommandOutcome.Kind.SUCCESS
                    result.isPending || (result.isSuccess && result.confirmed == false) -> CommandOutcome.Kind.PENDING
                    else -> CommandOutcome.Kind.FAILED
                }
                _ui.update {
                    it.copy(commandInProgress = null, state = state ?: it.state, outcome = CommandOutcome(tag, kind, text),
                        updatedAt = if (state != null) System.currentTimeMillis() else it.updatedAt)
                }
            } catch (e: Exception) {
                val text = e.message ?: "Command failed"
                _messages.emit(text)
                _ui.update { it.copy(commandInProgress = null, outcome = CommandOutcome(tag, CommandOutcome.Kind.FAILED, text)) }
            }
        }
    }

    fun clearOutcome() = _ui.update { it.copy(outcome = null) }

    private fun friendly(tag: String, r: CommandResult): String = when {
        r.isPending -> "Command sent — still in progress"
        r.isSuccess -> "Done"
        else -> "Finished: ${r.status}"
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { VehicleViewModel(appContainer.repository) }
        }
    }
}
