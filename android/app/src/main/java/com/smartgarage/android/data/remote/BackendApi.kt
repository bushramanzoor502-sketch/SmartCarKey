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
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

class BackendException(message: String, val code: String? = null) : RuntimeException(message)

/**
 * Talks to the SmartGarage backend over HTTP. The backend holds the Smartcar secret and
 * proxies the Vehicle API, so this client only ever sees clean DTOs.
 */
class BackendApi(private val baseUrlProvider: () -> String) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val client = HttpClient(OkHttp) {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
        // A sleeping free-tier host takes ~30-50s to wake, and car commands can wait up to 60s.
        install(HttpTimeout) {
            connectTimeoutMillis = 60_000
            requestTimeoutMillis = 120_000
            socketTimeoutMillis = 120_000
        }
        defaultRequest {
            if (BuildConfig.APP_API_KEY.isNotBlank()) header("X-App-Key", BuildConfig.APP_API_KEY)
        }
    }

    private fun base(): String = baseUrlProvider().trimEnd('/')

    suspend fun listVehicles(): List<VehicleSummary> {
        val resp = client.get("${base()}/api/vehicles")
        return resp.decodeOrThrow()
    }

    suspend fun getState(vehicleId: String): VehicleState {
        val resp = client.get("${base()}/api/vehicles/$vehicleId/state")
        return resp.decodeOrThrow()
    }

    suspend fun lock(vehicleId: String): CommandResult =
        client.post("${base()}/api/vehicles/$vehicleId/lock").decodeOrThrow()

    suspend fun unlock(vehicleId: String): CommandResult =
        client.post("${base()}/api/vehicles/$vehicleId/unlock").decodeOrThrow()

    suspend fun startCharge(vehicleId: String): CommandResult =
        client.post("${base()}/api/vehicles/$vehicleId/charge/start").decodeOrThrow()

    suspend fun stopCharge(vehicleId: String): CommandResult =
        client.post("${base()}/api/vehicles/$vehicleId/charge/stop").decodeOrThrow()

    suspend fun setChargeLimit(vehicleId: String, percent: Int): CommandResult =
        client.post("${base()}/api/vehicles/$vehicleId/charge/limit") {
            contentType(ContentType.Application.Json)
            setBody(ChargeLimitRequest(percent))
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
        val c = code.orEmpty().uppercase()
        return when {
            c == "UNAUTHORIZED" -> "The app key doesn't match the backend. Check APP_API_KEY in local.properties and on the server."
            c.contains("COMPATIBLE") || httpStatus == 501 -> "This vehicle's make doesn't support this command through Smartcar."
            httpStatus == 430 || c.contains("BILLING") || c.contains("LIMIT") -> "Your Smartcar plan limit was reached (vehicles or requests). Check the Smartcar Dashboard."
            httpStatus == 409 && c.contains("ASLEEP") -> "The car is asleep or out of coverage. Try again in a moment."
            httpStatus == 409 -> "Another command is still running on this car. Wait a few seconds and try again."
            httpStatus == 429 -> "Too many requests to this car. Wait a minute and try again."
            else -> null
        }
    }
}
