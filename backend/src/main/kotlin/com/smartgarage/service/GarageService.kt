package com.smartgarage.service

import com.smartgarage.ApiException
import com.smartgarage.CommandResult
import com.smartgarage.ConnectRequest
import com.smartgarage.ConnectSessionDto
import com.smartgarage.DoorState
import com.smartgarage.TireReading
import com.smartgarage.VehicleState
import com.smartgarage.VehicleSummary
import com.smartgarage.WindowState
import com.smartgarage.db.CommandRow
import com.smartgarage.db.Store
import com.smartgarage.db.VehicleLinkRow
import com.smartgarage.smartcar.ScCommand
import com.smartgarage.smartcar.ScExecution
import com.smartgarage.smartcar.ScSignals
import com.smartgarage.smartcar.SmartcarConnectSessions
import com.smartgarage.smartcar.SmartcarError
import com.smartgarage.smartcar.SmartcarV3
import com.smartgarage.smartcar.SmartcarWebhook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/** Public Smartcar Connect settings (the client secret and management token never leave the server). */
data class ConnectSettings(val clientId: String?, val redirectUri: String, val mode: String, val scopes: List<String> = DEFAULT_SCOPES) {
    companion object {
        val DEFAULT_SCOPES = listOf(
            "read_vehicle_info", "read_vin", "read_odometer", "read_location", "read_battery", "read_charge",
            "read_fuel", "read_tires", "read_security", "control_security", "control_charge",
        )
    }
}

/**
 * Everything SmartGarage does with Smartcar, scoped to one user account: Connect sessions, the
 * account's vehicles, signals, commands with execution tracking and read-back, disconnect, webhooks.
 */
class GarageService(
    private val api: SmartcarV3,
    private val store: Store,
    private val connect: ConnectSettings,
    private val unitSystem: String = "metric",
    private val managementToken: String? = null,
    private val sessions: SmartcarConnectSessions = SmartcarConnectSessions(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Pause between /connections lookups after Connect: a new connection can take a moment to appear. */
    private val connectRetryDelayMs: Long = 1_000,
) {
    private val log = LoggerFactory.getLogger("smartcar")
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    // ---------------- Connect ----------------

    /**
     * A single-use Connect session. [request] optionally pre-selects the brand (Connect's `make`, so the
     * user lands straight on that brand's login) and the country (Connect's `country:XX` flag). The
     * country is passed only when Smartcar supports it; otherwise Connect shows its own country default.
     */
    fun connectSession(ownerId: String, request: ConnectRequest = ConnectRequest()): ConnectSessionDto {
        val make = request.make?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (make != null && !CompatibilityService.MAKE_CODE.matches(make)) throw ApiException(400, "invalid_make", "Unknown car brand.")
        val country = request.country?.trim()?.uppercase()?.takeIf { CompatibilityService.isSupportedCountry(it) }
        val clientId = connect.clientId?.takeIf { it.isNotBlank() }
            ?: throw ApiException(503, "smartcar_connect_not_configured", "Set SMARTCAR_CONNECT_CLIENT_ID to the Client ID used by Smartcar Connect.")
        if (connect.redirectUri.isBlank()) {
            throw ApiException(503, "smartcar_redirect_uri_not_configured", "Set SMARTCAR_REDIRECT_URI to a URI registered in the Smartcar Dashboard.")
        }
        val s = sessions.create(ownerId)
        return ConnectSessionDto(s.state, s.externalId, clientId, connect.redirectUri, connect.mode, connect.scopes, s.expiresAt, make, country)
    }

    /** Validates the state, then links exactly the vehicles Smartcar reports for this session's externalId. */
    suspend fun completeConnect(ownerId: String, state: String, error: String?): List<VehicleSummary> {
        val s = try {
            sessions.consume(state, ownerId)
        } catch (e: SmartcarConnectSessions.SessionException) {
            throw ApiException(400, "invalid_state", "This connection attempt expired or isn't valid. Start Connect again.")
        }
        if (error != null) throw when (error) {
            "access_denied", "user_cancelled", "user_exited", "returned_to_application" -> ApiException(400, "connect_cancelled", "Connect was cancelled. Nothing was shared.")
            "vehicle_incompatible", "no_vehicles" -> ApiException(422, "vehicle_incompatible", "This vehicle isn't compatible with Smartcar.")
            "invalid_subscription" -> ApiException(402, "subscription_required", "The vehicle's connected-services subscription isn't active.")
            else -> ApiException(502, "connect_failed", "Smartcar couldn't connect the vehicle. Try again.")
        }
        var conns = sc { api.connections(externalId = s.externalId) }
        var attempt = 1
        while (conns.isEmpty() && attempt < CONNECT_LOOKUPS) {
            delay(connectRetryDelayMs)
            conns = sc { api.connections(externalId = s.externalId) }
            attempt++
        }
        // Simulator only: Dashboard-created simulated vehicles carry no externalId, so a simulated
        // Connect login may report nothing. Link this app's simulated vehicles instead. Never live ones.
        if (conns.isEmpty() && connect.mode == "simulated") {
            conns = sc { api.connections() }.filter { it.mode == "simulated" }
            if (conns.isNotEmpty()) log.info("smartcar_simulated_fallback vehicles={}", conns.size)
        }
        if (conns.isEmpty()) throw ApiException(404, "no_vehicles", "Smartcar didn't report a connected vehicle. Make sure you finished the brand login and allowed access, then try again.")
        withContext(Dispatchers.IO) {
            conns.forEach { c ->
                store.saveLink(VehicleLinkRow(ownerId, c.vehicleId, c.userId, c.id, c.permissions, c.make, c.model, c.year, c.powertrainType, c.mode, clock()))
            }
        }
        log.info("smartcar_connected vehicles={}", conns.size)
        return vehicles(ownerId)
    }

    // ---------------- vehicles ----------------

    /** The account's vehicles. A connection the owner revoked at Smartcar shows status DISCONNECTED. */
    suspend fun vehicles(ownerId: String): List<VehicleSummary> {
        val links = withContext(Dispatchers.IO) { store.links(ownerId) }
        val active = links.map { it.scUserId }.distinct().flatMap { uid ->
            runCatching { api.connections(userId = uid) }.getOrNull()?.map { it.vehicleId to (it.status ?: "ACTIVE") } ?: links.filter { it.scUserId == uid }.map { it.vehicleId to "UNKNOWN" }
        }.toMap()
        return links.map { it.summary(active[it.vehicleId] ?: "DISCONNECTED") }
    }

    fun owned(ownerId: String, vehicleId: String): VehicleLinkRow =
        store.link(ownerId, vehicleId) ?: throw ApiException(404, "vehicle_not_found", "Vehicle not found.")

    suspend fun vehicle(ownerId: String, vehicleId: String): VehicleSummary =
        withContext(Dispatchers.IO) { owned(ownerId, vehicleId) }.summary(null)

    /** Disconnect: revokes the Smartcar connection (DELETE /connections/{id}) and forgets the vehicle. */
    suspend fun disconnect(ownerId: String, vehicleId: String) {
        val l = withContext(Dispatchers.IO) { owned(ownerId, vehicleId) }
        sc { api.deleteConnection(l.connectionId) }
        withContext(Dispatchers.IO) { store.deleteLink(ownerId, vehicleId) }
    }

    /** Account deletion: revokes every Smartcar connection the account made (best effort) before its rows are removed. */
    suspend fun disconnectAll(ownerId: String) {
        val links = withContext(Dispatchers.IO) { store.links(ownerId) }
        links.map { it.connectionId }.distinct().forEach { id ->
            runCatching { api.deleteConnection(id) }.onFailure { log.warn("smartcar_disconnect_failed {}", it.javaClass.simpleName) }
        }
    }

    private fun VehicleLinkRow.summary(status: String?) = VehicleSummary(
        id = vehicleId, userId = "", make = make, model = model, year = year, powertrainType = powertrainType, mode = mode, status = status,
    )

    // ---------------- state ----------------

    suspend fun state(ownerId: String, vehicleId: String): VehicleState {
        val l = withContext(Dispatchers.IO) { owned(ownerId, vehicleId) }
        val s = sc { api.signals(l.vehicleId, l.scUserId, unitSystem) }
        return mapState(l, s)
    }

    /** Smartcar's capability for each app action, from the owner's grants and the car's powertrain. */
    private fun capabilities(l: VehicleLinkRow): List<String> = buildList {
        if ("control_security" in l.permissions) { add("LOCK"); add("UNLOCK") }
        val ev = l.powertrainType?.uppercase() in setOf("BEV", "PHEV")
        if (ev && "control_charge" in l.permissions) { add("CHARGE_START"); add("CHARGE_STOP"); add("CHARGE_LIMIT") }
    }

    private fun mapState(l: VehicleLinkRow, s: ScSignals): VehicleState {
        val loc = s.body("location-preciselocation")
        val unavailable = s.unavailable.filterNot { it.startsWith("closure-") }
        return VehicleState(
            id = l.vehicleId, userId = "", make = l.make, model = l.model, year = l.year, powertrainType = l.powertrainType,
            vin = s.str("vehicleidentification-vin"),
            isLocked = s.bool("closure-islocked"),
            batteryPercent = s.num("tractionbattery-stateofcharge"),
            rangeKm = s.num("tractionbattery-range"),
            isCharging = s.bool("charge-ischarging"),
            chargeStatus = s.str("charge-detailedchargingstatus"),
            isPluggedIn = s.bool("charge-ischargingcableconnected"),
            chargeLimitPercent = s.body("charge-chargelimits")?.let { it.n("activeLimit") ?: it.n("value") },
            odometerKm = s.num("odometer-traveleddistance"),
            fuelPercent = s.num("internalcombustionengine-fuellevel"),
            latitude = loc?.n("latitude"), longitude = loc?.n("longitude"),
            tires = s.array("wheel-tires", "values", "tires").map { TireReading(label(it, "tire").removeSuffix(" tire"), it.n("tirePressure")) },
            doors = s.array("closure-doors", "doors", "values").map { DoorState(label(it, "door"), it.b("isOpen"), it.b("isLocked")) },
            windows = s.array("closure-windows", "windows", "values").map { WindowState(label(it, "window"), it.b("isOpen")) },
            frontTrunkOpen = s.bool("closure-fronttrunk", "isOpen"),
            rearTrunkOpen = s.bool("closure-reartrunk", "isOpen") ?: s.bool("closure-tailgate", "isOpen"),
            sunroofOpen = s.bool("closure-sunroof", "isOpen"),
            unavailable = unavailable,
            capabilities = capabilities(l),
        )
    }

    private fun label(o: JsonObject, noun: String): String {
        val row = when (o.i("row")) { 0 -> "Front"; 1 -> "Rear"; 2 -> "Third-row"; else -> null }
        val col = when (o.i("column")) { 0 -> "Left"; 1 -> "Right"; 2 -> "Center"; else -> null }
        val p = listOfNotNull(row, col).joinToString(" ")
        return if (p.isBlank()) noun.replaceFirstChar { it.uppercase() } else "$p $noun"
    }

    // ---------------- commands ----------------

    /**
     * One command at a time per vehicle (repeated taps are refused, never queued or resent). A
     * Smartcar SUCCESS is followed by a read-back: `confirmed` is true only when the car's state
     * matches. PENDING carries the execution id for [commandStatus]. EXPIRED is never a success.
     */
    suspend fun command(ownerId: String, vehicleId: String, cmd: ScCommand, percent: Int? = null): CommandResult {
        val l = withContext(Dispatchers.IO) { owned(ownerId, vehicleId) }
        if (cmd.permission !in l.permissions) throw ApiException(403, "permission_missing", "This vehicle's owner didn't grant that in Smartcar Connect. Reconnect the vehicle to grant it.")
        if (cmd == ScCommand.CHARGE_LIMIT && (percent == null || percent !in 50..100)) throw ApiException(400, "invalid_request", "Charge limit must be between 50 and 100 %.")
        if (!inFlight.add(l.vehicleId)) throw ApiException(409, "command_in_progress", "A command is already running on this vehicle.")
        try {
            val exec = sc { api.command(l.vehicleId, l.scUserId, cmd, percent) }
            withContext(Dispatchers.IO) { store.saveCommand(CommandRow(exec.id, ownerId, l.vehicleId, cmd.name, exec.status, clock())) }
            return result(l, cmd, exec)
        } finally {
            inFlight.remove(l.vehicleId)
        }
    }

    suspend fun commandStatus(ownerId: String, vehicleId: String, executionId: String): CommandResult {
        val l = withContext(Dispatchers.IO) { owned(ownerId, vehicleId) }
        val row = withContext(Dispatchers.IO) { store.command(ownerId, vehicleId, executionId) }
            ?: throw ApiException(404, "command_not_found", "Command not found.")
        val exec = sc { api.execution(executionId) }
        withContext(Dispatchers.IO) { store.saveCommand(row.copy(status = exec.status)) }
        return result(l, ScCommand.valueOf(row.type), exec)
    }

    private suspend fun result(l: VehicleLinkRow, cmd: ScCommand, exec: ScExecution): CommandResult {
        val confirmed: Boolean? = if (exec.status == "SUCCESS") readBack(l, cmd) else null
        val message = when (exec.status) {
            "SUCCESS" -> when (confirmed) {
                true -> "Done. The vehicle confirms it."
                false -> "Smartcar reported success, but the vehicle doesn't show it yet."
                null -> "Smartcar reported success. The vehicle didn't report its state to confirm it."
            }
            "PENDING" -> "Sent. Waiting for the vehicle to respond."
            "EXPIRED" -> "No result from the vehicle in time. Check it before trying again."
            else -> exec.errorDetail ?: "The vehicle didn't complete the command."
        }
        return CommandResult(exec.status, exec.commandType ?: cmd.commandType, exec.id, message, confirmed)
    }

    /** Reads the signal that shows the command's effect. Null when the car doesn't report it. */
    private suspend fun readBack(l: VehicleLinkRow, cmd: ScCommand): Boolean? {
        val s = runCatching { api.signals(l.vehicleId, l.scUserId, unitSystem) }.getOrNull() ?: return null
        return when (cmd) {
            ScCommand.LOCK -> s.bool("closure-islocked")?.let { it }
            ScCommand.UNLOCK -> s.bool("closure-islocked")?.let { !it }
            ScCommand.CHARGE_START -> s.bool("charge-ischarging")
            ScCommand.CHARGE_STOP -> s.bool("charge-ischarging")?.let { !it }
            ScCommand.CHARGE_LIMIT -> null
            else -> null
        }
    }

    // ---------------- webhooks ----------------

    data class WebhookReply(val status: Int, val body: String?)

    /**
     * Smartcar webhooks (live vehicles only). VERIFY is answered; other events need a valid
     * SC-Signature. SmartGarage has no push channel to the app, so events are acknowledged and
     * counted; the app reads fresh state when the vehicle screen opens or is refreshed.
     */
    fun webhook(rawBody: String, signature: String?): WebhookReply {
        val secret = managementToken ?: return WebhookReply(404, null)
        val event = runCatching { SmartcarWebhook.parse(secret, rawBody) }.getOrElse { return WebhookReply(400, null) }
        if (event is SmartcarWebhook.Event.Verify) return WebhookReply(200, """{"challenge":"${event.challengeResponse}"}""")
        if (!SmartcarWebhook.signatureValid(secret, rawBody, signature)) return WebhookReply(401, null)
        log.info("smartcar_webhook type={}", event.javaClass.simpleName)
        return WebhookReply(200, null)
    }

    private suspend fun <T> sc(block: suspend () -> T): T = try {
        block()
    } catch (e: SmartcarError) {
        throw toApi(e)
    }

    companion object {
        const val CONNECT_LOOKUPS = 4
        /** Smartcar's typed errors as clean, user-safe app errors (raw details are not forwarded). */
        fun toApi(e: SmartcarError): ApiException = when (e.kind) {
            SmartcarError.Kind.RATE_LIMITED -> ApiException(429, "rate_limited", "Too many requests to the vehicle. Try again" + (e.retryAfterSeconds?.let { " in $it s." } ?: " shortly."), e.retryAfterSeconds)
            SmartcarError.Kind.IN_PROGRESS -> ApiException(409, "command_in_progress", "Another command is still running on this vehicle.")
            SmartcarError.Kind.NOT_CAPABLE -> ApiException(501, "not_capable", "This vehicle doesn't support that through Smartcar.")
            SmartcarError.Kind.PERMISSION, SmartcarError.Kind.NOT_FOUND -> ApiException(403, "access_revoked", "Smartcar access to this vehicle was revoked or expired. Connect it again.")
            SmartcarError.Kind.ACCOUNT, SmartcarError.Kind.BILLING -> ApiException(402, "subscription_required", "The vehicle's connected-services account needs attention.")
            SmartcarError.Kind.VEHICLE_STATE ->
                if (e.code == "ASLEEP" || e.code == "UNREACHABLE") ApiException(409, "vehicle_unreachable", "The vehicle can't be reached right now.")
                else ApiException(409, "vehicle_state", e.suggestedUserMessage ?: "The vehicle can't do that in its current state.")
            SmartcarError.Kind.VALIDATION -> ApiException(400, "invalid_request", "Smartcar rejected the request.")
            SmartcarError.Kind.AUTHENTICATION -> ApiException(502, "server_credentials", "The server's Smartcar credentials were rejected.")
            SmartcarError.Kind.NETWORK -> ApiException(504, "smartcar_unreachable", "Smartcar can't be reached right now.")
            else -> ApiException(502, "smartcar_unavailable", "Smartcar is unavailable right now.")
        }
    }
}

private fun JsonObject.n(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
private fun JsonObject.i(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
private fun JsonObject.b(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() }
