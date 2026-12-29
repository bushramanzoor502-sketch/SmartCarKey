package com.smartgarage.android.data.remote

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import com.smartgarage.android.BuildConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

class BackendException(message: String, val code: String? = null) : RuntimeException(message)

/**
 * Talks to the SmartGarage backend over HTTP. The backend holds the Smartcar secret and
 * proxies the Vehicle API, so this client only ever sees clean DTOs.
 */
class BackendApi(private val baseUrlProvider: () -> String, private val vault: SessionVault? = null) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    // Built on first use: calls run on the IO dispatcher, so starting the app doesn't wait for it.
    private val client by lazy { HttpClient(OkHttp) {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
        // A sleeping free-tier host takes ~30-50s to wake, and car commands can wait up to 60s: that's
        // the request/socket timeouts. The connect timeout stays short, because it applies to each IP
        // address: a host behind a CDN has several, and some networks can't reach all of them. OkHttp
        // then moves on to the next address instead of hanging on a dead one.
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            requestTimeoutMillis = 120_000
            socketTimeoutMillis = 120_000
        }
        defaultRequest {
            if (BuildConfig.APP_API_KEY.isNotBlank()) header("X-App-Key", BuildConfig.APP_API_KEY)
        }
    } }

    private fun base(): String = baseUrlProvider().trimEnd('/')

    // ---- Account session: tokens from sign-in/sign-up, refreshed on expiry, kept in the Keystore-backed vault ----
    private val sessionLock = Mutex()
    @Volatile private var access: String? = null

    /** The signed-in account's email, or null when signed out. Screens route to Sign in when this turns null. */
    private val _account = MutableStateFlow(signedInEmail())
    val account: StateFlow<String?> = _account.asStateFlow()

    /** A vault from the old anonymous-install version has tokens but no email: that session no longer exists. */
    private fun signedInEmail(): String? {
        val v = vault ?: return null
        if (!v.hasSession()) return null
        return v.email() ?: run { v.clear(); null }
    }

    /** Opens the stored session once, off the main thread (the Keystore can be slow). One that can't be read signs out. */
    suspend fun checkSession() = sessionLock.withLock {
        if (_account.value != null && access == null) vault?.read()?.let { access = it.first } ?: signedOut()
    }

    private fun store(s: SessionDto, email: String) {
        vault?.write(s.accessToken, s.refreshToken)
        val e = s.email ?: email.trim().lowercase()
        vault?.setEmail(e)
        access = s.accessToken
        _account.value = e
    }

    private fun signedOut() {
        vault?.clear(); access = null
        _account.value = null
    }

    private fun expired() = BackendException("Your session expired. Log in again.", "session_expired")

    private suspend fun token(): String = access ?: sessionLock.withLock {
        access ?: vault?.read()?.first?.also { access = it } ?: run { signedOut(); throw expired() }
    }

    /** Refreshes after a 401. A refresh token that no longer works signs the user out. */
    private suspend fun renew(stale: String) = sessionLock.withLock {
        if (access != null && access != stale) return@withLock
        val refresh = vault?.read()?.second ?: run { signedOut(); throw expired() }
        val r = client.post("${base()}/api/auth/refresh") { contentType(ContentType.Application.Json); setBody(RefreshRequest(refresh)) }
        if (r.status.isSuccess()) {
            val s: SessionDto = r.body()
            store(s, s.email ?: _account.value.orEmpty())
        } else if (r.status.value == 401) {
            signedOut(); throw expired()
        } else {
            r.decodeOrThrow<SessionDto>() // server or network trouble: keep the session, surface the error
        }
    }

    /** Sends with the account token; on a 401 renews the session once and repeats (the request never reached a car). */
    private suspend fun authed(send: suspend (String) -> HttpResponse): HttpResponse {
        val t = token()
        val first = send(t)
        if (first.status.value != 401) return first
        val body = runCatching { first.bodyAsText() }.getOrDefault("")
        if (!body.contains("session_expired")) return first // e.g. the app key: not a session problem
        renew(t)
        return send(token())
    }

    // ---- Accounts ----

    suspend fun config(): AppConfigDto = client.get("${base()}/api/config").decodeOrThrow()

    suspend fun signUp(email: String, password: String) {
        val s: SessionDto = client.post("${base()}/api/auth/signup") {
            contentType(ContentType.Application.Json); setBody(SignupRequest(email.trim(), password))
        }.decodeOrThrow()
        sessionLock.withLock { store(s, email) }
    }

    suspend fun logIn(email: String, password: String) {
        val s: SessionDto = client.post("${base()}/api/auth/login") {
            contentType(ContentType.Application.Json); setBody(LoginRequest(email.trim(), password))
        }.decodeOrThrow()
        sessionLock.withLock { store(s, email) }
    }

    /** Ends this device's session on the server (best effort) and forgets it locally. */
    suspend fun logOut() {
        runCatching { authed { t -> client.post("${base()}/api/auth/logout") { bearerAuth(t) } } }
        sessionLock.withLock { signedOut() }
    }

    /** Signs out every other device; this one stays signed in. */
    suspend fun changePassword(current: String, new: String) {
        val r = authed { t ->
            client.post("${base()}/api/auth/password/change") {
                bearerAuth(t); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest(current, new))
            }
        }
        if (!r.status.isSuccess()) r.decodeOrThrow<ErrorResponse>()
    }

    /** Deletes the account: revokes Smartcar access to its cars and removes all server data. */
    suspend fun deleteAccount(password: String) {
        val r = authed { t ->
            client.delete("${base()}/api/account") {
                bearerAuth(t); contentType(ContentType.Application.Json); setBody(PasswordConfirmRequest(password))
            }
        }
        if (!r.status.isSuccess()) r.decodeOrThrow<ErrorResponse>()
        sessionLock.withLock { signedOut() }
    }

    suspend fun forgotPassword(email: String) {
        val r = client.post("${base()}/api/auth/password/forgot") { contentType(ContentType.Application.Json); setBody(ForgotPasswordRequest(email.trim())) }
        if (!r.status.isSuccess()) r.decodeOrThrow<ErrorResponse>()
    }

    suspend fun resetPassword(email: String, code: String, newPassword: String) {
        val s: SessionDto = client.post("${base()}/api/auth/password/reset") {
            contentType(ContentType.Application.Json); setBody(ResetPasswordRequest(email.trim(), code.trim(), newPassword))
        }.decodeOrThrow()
        sessionLock.withLock { store(s, email) }
    }

    // ---- Supported brands / countries (public) ----

    suspend fun brands(region: String): BrandsResponse = client.get("${base()}/api/brands") { parameter("region", region) }.decodeOrThrow()

    suspend fun countries(): List<CountryDto> = client.get("${base()}/api/countries").decodeOrThrow()

    suspend fun listVehicles(): List<VehicleSummary> =
        authed { t -> client.get("${base()}/api/vehicles") { bearerAuth(t) } }.decodeOrThrow()

    suspend fun getState(vehicleId: String): VehicleState =
        authed { t -> client.get("${base()}/api/vehicles/$vehicleId/state") { bearerAuth(t) } }.decodeOrThrow()

    suspend fun lock(vehicleId: String): CommandResult =
        authed { t -> client.post("${base()}/api/vehicles/$vehicleId/lock") { bearerAuth(t) } }.decodeOrThrow()

    suspend fun unlock(vehicleId: String): CommandResult =
        authed { t -> client.post("${base()}/api/vehicles/$vehicleId/unlock") { bearerAuth(t) } }.decodeOrThrow()

    suspend fun startCharge(vehicleId: String): CommandResult =
        authed { t -> client.post("${base()}/api/vehicles/$vehicleId/charge/start") { bearerAuth(t) } }.decodeOrThrow()

    suspend fun stopCharge(vehicleId: String): CommandResult =
        authed { t -> client.post("${base()}/api/vehicles/$vehicleId/charge/stop") { bearerAuth(t) } }.decodeOrThrow()

    suspend fun setChargeLimit(vehicleId: String, percent: Int): CommandResult =
        authed { t ->
            client.post("${base()}/api/vehicles/$vehicleId/charge/limit") {
                bearerAuth(t); contentType(ContentType.Application.Json); setBody(ChargeLimitRequest(percent))
            }
        }.decodeOrThrow()

    /** Follows a PENDING command by its Smartcar execution id. */
    suspend fun commandStatus(vehicleId: String, executionId: String): CommandResult =
        authed { t -> client.get("${base()}/api/vehicles/$vehicleId/commands/$executionId") { bearerAuth(t) } }.decodeOrThrow()

    /** Revokes Smartcar access for the vehicle and removes it from this account. */
    suspend fun disconnect(vehicleId: String) {
        val r = authed { t -> client.delete("${base()}/api/vehicles/$vehicleId") { bearerAuth(t) } }
        if (!r.status.isSuccess()) r.decodeOrThrow<ErrorResponse>()
    }

    /** Smartcar Connect, step 1: a single-use session (state + externalId, optional brand + country) for the official SDK. */
    suspend fun connectSession(make: String? = null, country: String? = null): ConnectSessionDto =
        authed { t ->
            client.post("${base()}/api/smartcar/connect") {
                bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectRequest(make, country))
            }
        }.decodeOrThrow()

    /** Smartcar Connect, step 2: the backend validates the state and links what Smartcar reports for this session. */
    suspend fun completeConnect(state: String, error: String?, errorDescription: String?): List<VehicleSummary> =
        authed { t ->
            client.post("${base()}/api/smartcar/connect/complete") {
                bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(state, error, errorDescription?.take(300)))
            }
        }.decodeOrThrow()

    private suspend inline fun <reified T> HttpResponse.decodeOrThrow(): T {
        if (status.isSuccess()) return body()
        val raw = runCatching { bodyAsText() }.getOrDefault("")
        val err = runCatching { json.decodeFromString<ErrorResponse>(raw) }.getOrNull()
        Log.w("BackendApi", "HTTP ${status.value}: $raw")
        throw BackendException(
            message = friendlyError(status.value, err?.code) ?: err?.error ?: "Request failed (HTTP ${status.value})",
            code = err?.code,
        )
    }

    /** Plain-language messages for the errors a real car commonly returns. */
    private fun friendlyError(httpStatus: Int, code: String?): String? {
        if (code != null && code in ACCOUNT_CODES) return null // account errors: the backend's message is already user-facing
        val c = code.orEmpty().uppercase()
        return when {
            c == "UNAUTHORIZED" -> "The app key doesn't match the backend. Check APP_API_KEY in local.properties and on the server."
            c == "COMMAND_IN_PROGRESS" -> "Another command is still running on this car. Wait a few seconds and try again."
            c == "VEHICLE_UNREACHABLE" -> "The car is asleep or out of coverage. Try again in a moment."
            c == "ACCESS_REVOKED" -> "Smartcar access to this car was revoked or expired. Connect it again."
            c == "PERMISSION_MISSING" -> "This car's owner didn't allow that in Smartcar Connect. Connect it again to allow it."
            c == "VEHICLE_STATE" || c == "CONNECT_CANCELLED" || c == "INVALID_STATE" -> null // the backend's message is already user-facing
            c.contains("COMPATIBLE") || c == "NOT_CAPABLE" || httpStatus == 501 -> "This vehicle's make doesn't support this command through Smartcar."
            httpStatus == 430 || c.contains("BILLING") || c.contains("LIMIT") -> "Your Smartcar plan limit was reached (vehicles or requests). Check the Smartcar Dashboard."
            httpStatus == 409 && c.contains("ASLEEP") -> "The car is asleep or out of coverage. Try again in a moment."
            httpStatus == 409 -> "Another command is still running on this car. Wait a few seconds and try again."
            httpStatus == 429 -> "Too many requests to this car. Wait a minute and try again."
            httpStatus >= 500 && code == null -> "The server has a problem right now. Try again in a few minutes."
            else -> null
        }
    }

    private companion object {
        val ACCOUNT_CODES = setOf(
            "email_taken", "invalid_email", "weak_password", "invalid_credentials", "too_many_attempts", "session_expired",
            "reset_unavailable", "invalid_code", "email_failed", "invalid_make", "invalid_region", "no_vehicles",
        )
    }
}
