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
    /**
     * Actions Smartcar offers for THIS vehicle (owner's grants + powertrain): LOCK, UNLOCK,
     * CHARGE_START, CHARGE_STOP, CHARGE_LIMIT. Windows, sunroof and trunk have no Smartcar command.
     */
    val capabilities: List<String> = emptyList(),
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
    val status: String,          // SUCCESS | PENDING | FAILURE | EXPIRED (Smartcar execution status)
    val commandType: String? = null,
    val executionId: String? = null,
    val message: String? = null,
    /** After SUCCESS: true when a read-back of the vehicle's state confirms the effect, false when it contradicts it, null when not reported. */
    val confirmed: Boolean? = null,
)

/** A signed-in device session for an email + password account. */
@Serializable
data class SessionDto(val accessToken: String, val refreshToken: String, val expiresInSeconds: Long, val email: String? = null)

@Serializable
data class SignupRequest(val email: String, val password: String)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class PasswordConfirmRequest(val password: String)

@Serializable
data class ForgotPasswordRequest(val email: String)

@Serializable
data class ResetPasswordRequest(val email: String, val code: String, val newPassword: String)

@Serializable
data class AccountDto(val email: String)

/** Public feature switches the app reads before sign-in. */
@Serializable
data class AppConfigDto(val passwordReset: Boolean, val connectMode: String)

/** One car brand Smartcar supports in a market. `code` is what Connect's `make` takes (e.g. MERCEDES_BENZ). */
@Serializable
data class BrandDto(
    val code: String, val name: String, val lockUnlock: Boolean, val charging: Boolean,
    val modelCount: Int, val powertrains: List<String> = emptyList(),
)

/** `source` is "smartcar" (live Compatibility API, cached 24 h) or "bundled" (built-in snapshot). */
@Serializable
data class BrandsResponse(val region: String, val source: String, val brands: List<BrandDto>)

/** A Smartcar-supported country and the market (US | CA | EUROPE) its brand list comes from. */
@Serializable
data class CountryDto(val code: String, val name: String, val region: String)

/** Optional pre-selection for Smartcar Connect: brand code and ISO country. */
@Serializable
data class ConnectRequest(val make: String? = null, val country: String? = null)

@Serializable
data class RefreshRequest(val refreshToken: String)

/** Single-use Smartcar Connect session: everything the official SDK needs (public values only). */
@Serializable
data class ConnectSessionDto(
    val state: String, val externalId: String, val clientId: String, val redirectUri: String,
    val mode: String, val scopes: List<String>, val expiresAt: Long,
    val make: String? = null, val country: String? = null,
)

/** Connect finished (or failed): `state` from the session, `error` as the SDK returned it. */
@Serializable
data class ConnectCompleteRequest(val state: String, val error: String? = null, val errorDescription: String? = null)

/** A clean API error with an HTTP status; never carries Smartcar's raw payload. */
class ApiException(val status: Int, val code: String, message: String, val retryAfterSeconds: Long? = null) : RuntimeException(message)

@Serializable
data class ChargeLimitRequest(val percent: Int)

@Serializable
data class ErrorResponse(
    val error: String,
    val code: String? = null,
    val detail: String? = null,
)
