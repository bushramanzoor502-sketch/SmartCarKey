package com.smartgarage.android.data.remote

import kotlinx.serialization.Serializable

/** What the backend answers with. Mirrors functions/src/models.ts. */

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
    /** Actions Smartcar offers for this vehicle: LOCK, UNLOCK, CHARGE_START, CHARGE_STOP, CHARGE_LIMIT. */
    val capabilities: List<String> = emptyList(),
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
    /** After SUCCESS: true when the vehicle's state confirms it (read-back), false when it doesn't, null when not reported. */
    val confirmed: Boolean? = null,
    val message: String? = null,
) {
    val isSuccess: Boolean get() = status.equals("SUCCESS", ignoreCase = true)
    val isPending: Boolean get() = status.equals("PENDING", ignoreCase = true)
}

/** A brand Smartcar supports in a market; `code` is what Connect's `make` takes (e.g. MERCEDES_BENZ). */
@Serializable
data class BrandDto(
    val code: String, val name: String, val lockUnlock: Boolean = false, val charging: Boolean = false,
    val modelCount: Int = 0, val powertrains: List<String> = emptyList(),
)

@Serializable
data class BrandsResponse(val region: String, val source: String = "", val brands: List<BrandDto> = emptyList())

/** A Smartcar-supported country and its market: US | CA | EUROPE. */
@Serializable
data class CountryDto(val code: String, val name: String, val region: String)

/** Single-use Smartcar Connect session issued by the backend (public values for the official SDK). */
@Serializable
data class ConnectSessionDto(
    val state: String, val externalId: String, val clientId: String, val redirectUri: String,
    val mode: String, val scopes: List<String> = emptyList(), val expiresAt: Long = 0,
    val make: String? = null, val country: String? = null,
)
