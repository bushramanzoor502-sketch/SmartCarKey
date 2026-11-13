package com.smartgarage

import kotlinx.serialization.Serializable

/**
 * Clean, app-facing DTOs returned by this backend to the Android app.
 * The phone never sees Smartcar's JSON:API envelopes or the access token.
 */

@Serializable
data class VehicleSummary(
    val id: String,
    val userId: String,
    val make: String? = null,
    val model: String? = null,
    val year: Int? = null,
    val powertrainType: String? = null,
    val mode: String? = null,
    val status: String? = null,
)

@Serializable
data class VehicleState(
    val id: String,
    val userId: String,
    val make: String? = null,
    val model: String? = null,
    val year: Int? = null,
    val powertrainType: String? = null,
    val vin: String? = null,
    val isLocked: Boolean? = null,
    val batteryPercent: Double? = null,
    val rangeKm: Double? = null,
    val isCharging: Boolean? = null,
    val chargeStatus: String? = null,
    val isPluggedIn: Boolean? = null,
    val chargeLimitPercent: Double? = null,
    val odometerKm: Double? = null,
    val fuelPercent: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val tires: List<TireReading> = emptyList(),
    // ---- Closures (open/ajar status; lock/unlock is the only remote door actuation) ----
    val doors: List<DoorState> = emptyList(),
    val windows: List<WindowState> = emptyList(),
    val frontTrunkOpen: Boolean? = null,
    val rearTrunkOpen: Boolean? = null,
    val sunroofOpen: Boolean? = null,
    /** Signal codes that failed to read, so the UI can show partial state honestly. */
    val unavailable: List<String> = emptyList(),
)

@Serializable
data class TireReading(
    val position: String,
    val pressureKpa: Double? = null,
)

@Serializable
data class DoorState(
    val position: String,
    val isOpen: Boolean? = null,
    val isLocked: Boolean? = null,
)

@Serializable
data class WindowState(
    val position: String,
    val isOpen: Boolean? = null,
)

@Serializable
data class CommandResult(
    val status: String,          // SUCCESS | PENDING | FAILURE
    val commandType: String? = null,
    val executionId: String? = null,
    val message: String? = null,
)

@Serializable
data class ChargeLimitRequest(val percent: Int)

@Serializable
data class ErrorResponse(
    val error: String,
    val code: String? = null,
    val detail: String? = null,
)
