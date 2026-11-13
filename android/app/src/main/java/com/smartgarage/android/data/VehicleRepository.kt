package com.smartgarage.android.data

import com.smartgarage.android.data.remote.BackendApi
import com.smartgarage.android.data.remote.CommandResult
import com.smartgarage.android.data.remote.VehicleState
import com.smartgarage.android.data.remote.VehicleSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Single injection point for vehicle data/commands; delegates to the backend API off the main thread. */
class VehicleRepository(private val api: BackendApi) {

    suspend fun listVehicles(): List<VehicleSummary> = withContext(Dispatchers.IO) { api.listVehicles() }

    suspend fun getState(vehicleId: String): VehicleState = withContext(Dispatchers.IO) { api.getState(vehicleId) }

    suspend fun lock(vehicleId: String): CommandResult = withContext(Dispatchers.IO) { api.lock(vehicleId) }

    suspend fun unlock(vehicleId: String): CommandResult = withContext(Dispatchers.IO) { api.unlock(vehicleId) }

    suspend fun startCharge(vehicleId: String): CommandResult = withContext(Dispatchers.IO) { api.startCharge(vehicleId) }

    suspend fun stopCharge(vehicleId: String): CommandResult = withContext(Dispatchers.IO) { api.stopCharge(vehicleId) }

    suspend fun setChargeLimit(vehicleId: String, percent: Int): CommandResult =
        withContext(Dispatchers.IO) { api.setChargeLimit(vehicleId, percent) }
}
