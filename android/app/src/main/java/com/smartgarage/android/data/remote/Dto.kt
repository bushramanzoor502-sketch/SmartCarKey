package com.smartgarage.android.data.remote

import kotlinx.serialization.Serializable

/** Mirrors the backend's app-facing DTOs (com.smartgarage.ApiModels). */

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
) {
    val displayName: String
        get() = listOfNotNull(year?.toString(), make, model)
            .joinToString(" ")
            .ifBlank { "Vehicle ${id.take(6)}" }

    val isEv: Boolean
        get() = powertrainType?.uppercase()?.let { it == "BEV" || it == "PHEV" || it == "HEV" } ?: false
}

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
    val doors: List<DoorState> = emptyList(),
    val windows: List<WindowState> = emptyList(),
    val frontTrunkOpen: Boolean? = null,
    val rearTrunkOpen: Boolean? = null,
    val sunroofOpen: Boolean? = null,
    val unavailable: List<String> = emptyList(),
) {
    val displayName: String
        get() = listOfNotNull(year?.toString(), make, model)
            .joinToString(" ")
            .ifBlank { "Vehicle ${id.take(6)}" }

    val isEv: Boolean
        get() = powertrainType?.uppercase()?.let { it == "BEV" || it == "PHEV" || it == "HEV" } ?: (batteryPercent != null)

    val hasLocation: Boolean get() = latitude != null && longitude != null

    /** Whether the car reports any open/closed closure status at all. */
    val hasClosureInfo: Boolean
        get() = doors.isNotEmpty() || windows.isNotEmpty() ||
            frontTrunkOpen != null || rearTrunkOpen != null || sunroofOpen != null

    /** Human-readable list of everything currently open (doors, windows, trunk, sunroof). */
    val openClosures: List<String>
        get() = buildList {
            doors.filter { it.isOpen == true }.forEach { add(it.position) }
            windows.filter { it.isOpen == true }.forEach { add(it.position) }
            if (frontTrunkOpen == true) add("Front trunk")
            if (rearTrunkOpen == true) add("Trunk")
            if (sunroofOpen == true) add("Sunroof")
        }
}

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
    val status: String,
    val commandType: String? = null,
    val executionId: String? = null,
    val message: String? = null,
) {
    val isSuccess: Boolean get() = status.equals("SUCCESS", ignoreCase = true)
    val isPending: Boolean get() = status.equals("PENDING", ignoreCase = true)
}

@Serializable
data class ChargeLimitRequest(val percent: Int)

@Serializable
data class ErrorResponse(
    val error: String,
    val code: String? = null,
    val detail: String? = null,
)
