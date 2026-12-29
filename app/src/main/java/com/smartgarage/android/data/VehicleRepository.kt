package com.smartgarage.android.data

import com.smartgarage.android.data.remote.BackendApi
import com.smartgarage.android.data.remote.CommandResult
import com.smartgarage.android.data.remote.ConnectSessionDto
import kotlinx.coroutines.delay
import com.smartgarage.android.data.remote.Reach
import com.smartgarage.android.data.remote.VehicleState
import com.smartgarage.android.data.remote.VehicleSummary

/** Single injection point for vehicle data/commands; delegates to the backend API off the main thread. */
class VehicleRepository(private val api: BackendApi, private val reach: Reach) {

    suspend fun listVehicles(): List<VehicleSummary> = reach { api.listVehicles() }

    suspend fun getState(vehicleId: String): VehicleState = reach { api.getState(vehicleId) }

    suspend fun lock(vehicleId: String): CommandResult = track(vehicleId) { api.lock(vehicleId) }

    suspend fun unlock(vehicleId: String): CommandResult = track(vehicleId) { api.unlock(vehicleId) }

    suspend fun startCharge(vehicleId: String): CommandResult = track(vehicleId) { api.startCharge(vehicleId) }

    suspend fun stopCharge(vehicleId: String): CommandResult = track(vehicleId) { api.stopCharge(vehicleId) }

    suspend fun setChargeLimit(vehicleId: String, percent: Int): CommandResult =
        track(vehicleId) { api.setChargeLimit(vehicleId, percent) }

    /** Revokes Smartcar access and removes the vehicle (backend: DELETE /api/vehicles/{id}). */
    suspend fun disconnect(vehicleId: String) = reach { api.disconnect(vehicleId) }

    suspend fun connectSession(make: String? = null, country: String? = null): ConnectSessionDto =
        reach { api.connectSession(make, country) }

    suspend fun completeConnect(state: String, error: String?, errorDescription: String?): List<VehicleSummary> =
        reach { api.completeConnect(state, error, errorDescription) }

    /**
     * Sends once (never resends), then follows a PENDING execution by its id for up to ~30 s.
     * Smartcar's EXPIRED (outcome unknown) is returned as-is, never turned into success.
     */
    private suspend fun track(vehicleId: String, send: suspend () -> CommandResult): CommandResult = reach {
        var r = send()
        var tries = 0
        while (r.status == "PENDING" && r.executionId != null && tries++ < 10) {
            delay(3_000)
            // The command is already on its way: losing the network here must not look like a failed command.
            r = try { api.commandStatus(vehicleId, r.executionId!!) } catch (e: java.io.IOException) { r }
        }
        r
    }
}
