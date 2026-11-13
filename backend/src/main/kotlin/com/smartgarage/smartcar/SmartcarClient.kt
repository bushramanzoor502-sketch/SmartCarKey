package com.smartgarage.smartcar

import com.smartgarage.CommandResult
import com.smartgarage.DoorState
import com.smartgarage.TireReading
import com.smartgarage.VehicleState
import com.smartgarage.VehicleSummary
import com.smartgarage.WindowState
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory

/**
 * Thin, centralized wrapper over the Smartcar Vehicle API v3. Every endpoint shape the app
 * depends on lives here, so if a field differs in your account it is a one-file fix.
 *
 * Base host: https://vehicle.api.smartcar.com/v3
 */
class SmartcarClient(
    private val clientId: String,
    private val clientSecret: String,
    private val unitSystem: String = "metric",
    private val vehicleMode: String = "simulated",
    private val baseUrl: String = "https://vehicle.api.smartcar.com/v3",
) {
    private val log = LoggerFactory.getLogger(SmartcarClient::class.java)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val http = HttpClient(CIO) {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
    }

    private val tokens = TokenManager(http, clientId, clientSecret)

    /** vehicleId -> summary, so commands can resolve the required sc-user-id. */
    @Volatile private var vehicleCache: Map<String, VehicleSummary> = emptyMap()

    fun close() = http.close()

    /* ---------------- Connections / vehicle list ---------------- */

    suspend fun listVehicles(): List<VehicleSummary> {
        val modes = when (vehicleMode) {
            "all" -> listOf("live", "simulated")
            else -> listOf(vehicleMode)
        }
        val out = LinkedHashMap<String, VehicleSummary>()
        for (mode in modes) {
            fetchConnections(mode).forEach { out.putIfAbsent(it.id, it) }
        }
        val list = out.values.toList()
        vehicleCache = list.associateBy { it.id }
        return list
    }

    /** Resolves a vehicle (and its userId) by id, refreshing the connection list if needed. */
    suspend fun resolveVehicle(vehicleId: String): VehicleSummary {
        vehicleCache[vehicleId]?.let { return it }
        return listVehicles().firstOrNull { it.id == vehicleId }
            ?: throw SmartcarException(404, "vehicle_not_connected", "Vehicle $vehicleId is not connected to this application.")
    }

    private suspend fun fetchConnections(mode: String): List<VehicleSummary> {
        val token = tokens.accessToken()
        val resp = http.get("$baseUrl/connections") {
            header("Authorization", "Bearer $token")
            url.parameters.append("filter[vehicle.mode]", mode)
            url.parameters.append("page[size]", "50")
        }
        ensureSuccess(resp, "list connections")
        val env: ConnectionsEnvelope = resp.body()
        return env.data.mapNotNull { conn ->
            val vehicleId = conn.relationships?.vehicle?.data?.id
                ?: return@mapNotNull null
            val userId = conn.relationships?.user?.data?.id
                ?: conn.attributes?.user?.id
                ?: return@mapNotNull null
            val v = conn.attributes?.vehicle
            VehicleSummary(
                id = vehicleId,
                userId = userId,
                make = v?.make,
                model = v?.model,
                year = v?.year,
                powertrainType = v?.powertrainType,
                mode = v?.mode,
                status = conn.attributes?.status?.name,
            )
        }
    }

    /* ---------------- Vehicle attributes ---------------- */

    suspend fun getVehicle(vehicleId: String): VehicleResource {
        val token = tokens.accessToken()
        val resp = http.get("$baseUrl/vehicles/$vehicleId") {
            header("Authorization", "Bearer $token")
        }
        ensureSuccess(resp, "get vehicle")
        return resp.body<VehicleEnvelope>().data
            ?: throw SmartcarException(502, "bad_response", "Empty vehicle response")
    }

    /* ---------------- Signals -> aggregated state ---------------- */

    suspend fun getVehicleState(summary: VehicleSummary): VehicleState {
        val token = tokens.accessToken()
        val resp = http.get("$baseUrl/vehicles/${summary.id}/signals") {
            header("Authorization", "Bearer $token")
            header("sc-user-id", summary.userId)
            header("SC-Unit-System", unitSystem)
        }
        ensureSuccess(resp, "read signals")
        val signals = resp.body<SignalListEnvelope>().data

        val byCode = signals.associateBy { it.attributes?.code }
        val unavailable = mutableListOf<String>()

        fun bodyOf(code: String): JsonObject? {
            val sig = byCode[code] ?: run { unavailable += code; return null }
            val status = sig.attributes?.status?.value
            if (status != null && status != "SUCCESS") { unavailable += code; return null }
            return sig.attributes?.body
        }

        // Like bodyOf, but does NOT record the code as "unavailable" — for per-vehicle
        // optional closures (doors/windows/trunk/sunroof) that many cars simply don't report.
        fun bodyOfQuiet(code: String): JsonObject? {
            val sig = byCode[code] ?: return null
            val status = sig.attributes?.status?.value
            if (status != null && status != "SUCCESS") return null
            return sig.attributes?.body
        }

        val tires = bodyOf("wheel-tires")?.let { parseTires(it) } ?: emptyList()
        val loc = bodyOf("location-preciselocation")
        val doors = bodyOfQuiet("closure-doors")?.let { parseDoors(it) } ?: emptyList()
        val windows = bodyOfQuiet("closure-windows")?.let { parseWindows(it) } ?: emptyList()

        return VehicleState(
            id = summary.id,
            userId = summary.userId,
            make = summary.make,
            model = summary.model,
            year = summary.year,
            powertrainType = summary.powertrainType,
            vin = bodyOf("vehicleidentification-vin")?.str("value"),
            isLocked = bodyOf("closure-islocked")?.bool("value"),
            batteryPercent = bodyOf("tractionbattery-stateofcharge")?.num("value"),
            rangeKm = bodyOf("tractionbattery-range")?.num("value"),
            isCharging = bodyOf("charge-ischarging")?.bool("value"),
            chargeStatus = bodyOf("charge-detailedchargingstatus")?.str("value"),
            isPluggedIn = bodyOf("charge-ischargingcableconnected")?.bool("value"),
            chargeLimitPercent = bodyOf("charge-chargelimits")?.let { it.num("activeLimit") ?: it.num("value") },
            odometerKm = bodyOf("odometer-traveleddistance")?.num("value"),
            fuelPercent = bodyOf("internalcombustionengine-fuellevel")?.num("value"),
            latitude = loc?.num("latitude"),
            longitude = loc?.num("longitude"),
            tires = tires,
            doors = doors,
            windows = windows,
            frontTrunkOpen = bodyOfQuiet("closure-fronttrunk")?.bool("isOpen"),
            rearTrunkOpen = bodyOfQuiet("closure-reartrunk")?.bool("isOpen")
                ?: bodyOfQuiet("closure-tailgate")?.bool("isOpen"),
            sunroofOpen = bodyOfQuiet("closure-sunroof")?.bool("isOpen"),
            unavailable = unavailable.distinct(),
        )
    }

    private fun parseTires(body: JsonObject): List<TireReading> {
        val values = body["values"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
        return values.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val row = obj.num("row")?.toInt()
            val col = obj.num("column")?.toInt()
            val position = labelTire(row, col)
            TireReading(position = position, pressureKpa = obj.num("tirePressure"))
        }
    }

    private fun labelTire(row: Int?, col: Int?): String {
        val rowLabel = when (row) { 0 -> "Front"; 1 -> "Rear"; else -> "Row ${row ?: "?"}" }
        val colLabel = when (col) { 0 -> "Left"; 1 -> "Right"; else -> "Col ${col ?: "?"}" }
        return "$rowLabel $colLabel"
    }

    /** `closure-doors` body: `{ doors: [{row, column, isOpen, isLocked}] }` (schema also uses `values`). */
    private fun parseDoors(body: JsonObject): List<DoorState> {
        val arr = arrayField(body, "doors", "values") ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            DoorState(
                position = labelPosition(obj.num("row")?.toInt(), obj.num("column")?.toInt(), "door"),
                isOpen = obj.bool("isOpen"),
                isLocked = obj.bool("isLocked"),
            )
        }
    }

    /** `closure-windows` body: `{ windows: [{row, column, isOpen}] }` (schema also uses `values`). */
    private fun parseWindows(body: JsonObject): List<WindowState> {
        val arr = arrayField(body, "windows", "values") ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            WindowState(
                position = labelPosition(obj.num("row")?.toInt(), obj.num("column")?.toInt(), "window"),
                isOpen = obj.bool("isOpen"),
            )
        }
    }

    private fun arrayField(obj: JsonObject, vararg keys: String): JsonArray? {
        for (k in keys) {
            val a = obj[k]?.let { runCatching { it.jsonArray }.getOrNull() }
            if (a != null) return a
        }
        return null
    }

    private fun labelPosition(row: Int?, col: Int?, noun: String): String {
        val rowLabel = when (row) { 0 -> "Front"; 1 -> "Rear"; 2 -> "Third-row"; else -> null }
        val colLabel = when (col) { 0 -> "Left"; 1 -> "Right"; 2 -> "Center"; else -> null }
        val prefix = listOfNotNull(rowLabel, colLabel).joinToString(" ")
        return if (prefix.isBlank()) noun.replaceFirstChar { it.uppercase() } else "$prefix $noun"
    }

    /* ---------------- Commands ---------------- */

    suspend fun lock(vehicleId: String, userId: String) = sendCommand(vehicleId, userId, "commands/security/lock")
    suspend fun unlock(vehicleId: String, userId: String) = sendCommand(vehicleId, userId, "commands/security/unlock")
    suspend fun startCharge(vehicleId: String, userId: String) = sendCommand(vehicleId, userId, "commands/charge/start")
    suspend fun stopCharge(vehicleId: String, userId: String) = sendCommand(vehicleId, userId, "commands/charge/stop")

    suspend fun setChargeLimit(vehicleId: String, userId: String, percent: Int): CommandResult {
        val clamped = percent.coerceIn(50, 100)
        val bodyJson = """{"data":{"attributes":{"percent":$clamped}}}"""
        return sendCommand(vehicleId, userId, "commands/charge/set-limit", bodyJson)
    }

    private suspend fun sendCommand(
        vehicleId: String,
        userId: String,
        path: String,
        jsonBody: String? = null,
    ): CommandResult {
        val token = tokens.accessToken()
        val resp = http.post("$baseUrl/vehicles/$vehicleId/$path") {
            header("Authorization", "Bearer $token")
            header("sc-user-id", userId)
            header("Prefer", "wait=30")
            if (jsonBody != null) {
                contentType(ContentType.Application.Json)
                setBody(jsonBody)
            }
        }

        if (resp.status.value == 202) {
            val location = resp.headers["Location"]
            val pending = resp.body<CommandEnvelope>().data
            return pollExecution(token, location, pending)
        }

        ensureSuccess(resp, "command $path")
        val env: CommandEnvelope = resp.body()
        val attrs = env.data?.attributes
        return CommandResult(
            status = attrs?.status?.value ?: "SUCCESS",
            commandType = attrs?.commandType,
            executionId = env.data?.id,
            message = "Command accepted",
        )
    }

    private suspend fun pollExecution(token: String, location: String?, pending: CommandResource?): CommandResult {
        if (location == null) {
            return CommandResult(status = "PENDING", executionId = pending?.id, message = "Command queued")
        }
        var attempts = 0
        var current = pending
        while (attempts < 6) {
            delay(2000)
            attempts++
            val resp = http.get(location) { header("Authorization", "Bearer $token") }
            if (!resp.status.isSuccess()) break
            current = resp.body<CommandEnvelope>().data
            val status = current?.attributes?.status?.value
            if (status != null && status != "PENDING") {
                return CommandResult(
                    status = status,
                    commandType = current?.attributes?.commandType,
                    executionId = current?.id,
                    message = if (status == "SUCCESS") "Command completed" else "Command finished: $status",
                )
            }
        }
        return CommandResult(
            status = "PENDING",
            commandType = current?.attributes?.commandType,
            executionId = current?.id,
            message = "Command still in progress — check the vehicle shortly",
        )
    }

    /* ---------------- Error handling ---------------- */

    private suspend fun ensureSuccess(resp: HttpResponse, action: String) {
        if (resp.status.isSuccess()) return
        val raw = runCatching { resp.bodyAsText() }.getOrDefault("")
        val parsed = runCatching { json.decodeFromString<ErrorEnvelope>(raw) }.getOrNull()
        val first = parsed?.errors?.firstOrNull()
        val code = first?.code ?: first?.type
        val message = first?.detail ?: first?.title ?: "Smartcar request failed ($action): HTTP ${resp.status.value}"
        log.warn("Smartcar error on {} -> {} {}", action, resp.status.value, code)
        throw SmartcarException(resp.status.value, code, message, first?.detail)
    }
}

/* ---------- JsonObject reading helpers ---------- */

private fun JsonObject.num(key: String): Double? =
    this[key]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }

private fun JsonObject.bool(key: String): Boolean? =
    this[key]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() }

private fun JsonObject.str(key: String): String? =
    this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
