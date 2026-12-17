package com.smartgarage.smartcar

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/*
 * Official Smartcar Vehicle API v3 client (https://smartcar.com/docs/api-reference/intro).
 *
 * - Auth: application token (client_credentials at iam.smartcar.com, 1 h, no refresh token).
 *   Per-user context is the `sc-user-id` header (the Connect `user_id`).
 * - Commands: POST /vehicles/{id}/commands/..., `Prefer: wait=N`; 200 = final execution,
 *   202 = PENDING (poll GET /command-executions/{id}). EXPIRED = outcome unknown, never success.
 * - Errors: `{"errors":[{status,type,code,title,detail,suggestedUserMessage}]}`, 429 with `retry-after`.
 *
 * Copied verbatim (package aside) into each project; the projects share no runtime code.
 * Never logs tokens, Smartcar user ids or VINs.
 */

/** A Smartcar API failure, typed by the documented error `type` / `code`. */
class SmartcarError(
    val status: Int,
    val type: String?,
    val code: String?,
    val detail: String?,
    val retryAfterSeconds: Long? = null,
    val suggestedUserMessage: String? = null,
) : RuntimeException("Smartcar $status ${type ?: ""}/${code ?: ""}: ${detail ?: ""}") {
    val kind: Kind get() = when {
        status == 429 || type == "RATE_LIMIT" -> Kind.RATE_LIMITED
        type == "AUTHENTICATION" && status == 401 -> Kind.AUTHENTICATION
        type == "PERMISSION" || (type == "AUTHENTICATION" && status == 403) || status == 403 -> Kind.PERMISSION
        type == "COMPATIBILITY" || code == "VEHICLE_NOT_CAPABLE" || code == "MAKE_NOT_COMPATIBLE" -> Kind.NOT_CAPABLE
        code == "OPERATION_IN_PROGRESS" -> Kind.IN_PROGRESS
        type == "VEHICLE_STATE" -> Kind.VEHICLE_STATE
        type == "CONNECTED_SERVICES_ACCOUNT" -> Kind.ACCOUNT
        type == "BILLING" -> Kind.BILLING
        status == 404 || type == "RESOURCE_NOT_FOUND" -> Kind.NOT_FOUND
        type == "VALIDATION" || status == 400 -> Kind.VALIDATION
        status == -1 -> Kind.NETWORK
        else -> Kind.UPSTREAM
    }

    enum class Kind { AUTHENTICATION, PERMISSION, NOT_CAPABLE, IN_PROGRESS, VEHICLE_STATE, ACCOUNT, BILLING, RATE_LIMITED, NOT_FOUND, VALIDATION, NETWORK, UPSTREAM }
}

data class ScConnection(
    val id: String,
    val vehicleId: String,
    val userId: String,
    val externalId: String?,
    val permissions: List<String>,
    val make: String?,
    val model: String?,
    val year: Int?,
    val powertrainType: String?,
    val mode: String?,
    val status: String?,
)

data class ScVehicleInfo(val id: String, val make: String?, val model: String?, val year: Int?, val powertrainType: String?, val mode: String?)

/** One signal from GET /vehicles/{id}/signals. `status` is SUCCESS, ERROR or UNAVAILABLE. */
data class ScSignal(val code: String, val status: String?, val body: JsonObject?, val errorCode: String?)

class ScSignals(val all: List<ScSignal>) {
    private val byCode = all.associateBy { it.code }
    /** Body of a signal only when it was read successfully; null means unavailable (never a fake value). */
    fun body(code: String): JsonObject? = byCode[code]?.takeIf { it.status == null || it.status == "SUCCESS" }?.body
    fun ok(code: String): Boolean = body(code) != null
    fun num(code: String, key: String = "value"): Double? = body(code)?.num(key)
    fun bool(code: String, key: String = "value"): Boolean? = body(code)?.bool(key)
    fun str(code: String, key: String = "value"): String? = body(code)?.str(key)
    /** Codes that were reported but not readable. */
    val unavailable: List<String> get() = all.filter { it.status != null && it.status != "SUCCESS" }.map { it.code }
    fun array(code: String, vararg keys: String): List<JsonObject> {
        val b = body(code) ?: return emptyList()
        for (k in keys) {
            val a = b[k]?.let { runCatching { it.jsonArray }.getOrNull() } ?: continue
            return a.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
        }
        return emptyList()
    }
}

/** Documented v3 commands. `permission` is the Connect scope each one needs. */
enum class ScCommand(val path: String, val commandType: String, val permission: String) {
    LOCK("commands/security/lock", "security-lock", "control_security"),
    UNLOCK("commands/security/unlock", "security-unlock", "control_security"),
    CHARGE_START("commands/charge/start", "charge-start", "control_charge"),
    CHARGE_STOP("commands/charge/stop", "charge-stop", "control_charge"),
    CHARGE_LIMIT("commands/charge/set-limit", "charge-set-limit", "control_charge"),
    CHARGE_PORT_OPEN("commands/charge-port/open", "charge-port-open", "control_charge"),
    CHARGE_PORT_CLOSE("commands/charge-port/close", "charge-port-close", "control_charge"),
}

/** A command execution. `status` is PENDING, SUCCESS, FAILURE or EXPIRED. */
data class ScExecution(
    val id: String,
    val commandType: String?,
    val status: String,
    val errorType: String? = null,
    val errorCode: String? = null,
    val errorDetail: String? = null,
    val retryAfterSeconds: Long? = null,
) {
    val terminal: Boolean get() = status != "PENDING"
}

class SmartcarV3(
    private val clientId: String,
    private val clientSecret: String,
    engine: HttpClientEngine? = null,
    private val vehicleBase: String = "https://vehicle.api.smartcar.com/v3",
    private val tokenUrl: String = "https://iam.smartcar.com/oauth2/token",
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val log = LoggerFactory.getLogger("smartcar")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }
    private val http: HttpClient = (if (engine != null) HttpClient(engine) else HttpClient(CIO)).config {
        expectSuccess = false
        install(HttpTimeout) { requestTimeoutMillis = 160_000; connectTimeoutMillis = 15_000 }
    }
    private val tokenMutex = Mutex()
    @Volatile private var token: String? = null
    @Volatile private var tokenExpiresAt = 0L

    fun close() = http.close()

    // ---------------- token ----------------

    private suspend fun appToken(force: Boolean = false): String {
        val now = clock()
        if (!force) token?.let { if (now < tokenExpiresAt - 60_000) return it }
        return tokenMutex.withLock {
            if (!force) token?.let { if (clock() < tokenExpiresAt - 60_000) return it }
            val resp = net {
                http.submitForm(tokenUrl, Parameters.build {
                    append("grant_type", "client_credentials")
                    append("client_id", clientId)
                    append("client_secret", clientSecret)
                })
            }
            val text = resp.bodyAsText()
            if (!resp.status.isSuccess()) {
                log.warn("smartcar_token_failed status={}", resp.status.value)
                throw SmartcarError(if (resp.status.value == 401) 401 else 502, "AUTHENTICATION",
                    if (resp.status.value == 401) "invalid_client" else "token_error",
                    "Smartcar rejected the application credentials.")
            }
            val o = json.parseToJsonElement(text).jsonObject
            val t = o.str("access_token") ?: throw SmartcarError(502, "SERVER", "bad_token_response", "No access_token")
            token = t
            tokenExpiresAt = clock() + ((o.num("expires_in") ?: 3600.0) * 1000).toLong()
            t
        }
    }

    /** Sends an authorized request; on a 401 the app token is renewed once and the request repeated. */
    private suspend fun authed(build: suspend (String) -> HttpResponse): HttpResponse {
        val first = build(appToken())
        if (first.status.value != 401) return first
        return build(appToken(force = true))
    }

    private suspend fun net(call: suspend () -> HttpResponse): HttpResponse = try {
        call()
    } catch (e: SmartcarError) {
        throw e
    } catch (e: Exception) {
        log.warn("smartcar_network_error {}", e.javaClass.simpleName)
        throw SmartcarError(-1, "NETWORK", "network_error", "Could not reach Smartcar.")
    }

    private fun HttpRequestBuilder.bearer(t: String) = header("Authorization", "Bearer $t")

    // ---------------- connections ----------------

    /** All connections matching the filters, following pagination. */
    suspend fun connections(userId: String? = null, externalId: String? = null, vehicleId: String? = null, mode: String? = null): List<ScConnection> {
        val out = ArrayList<ScConnection>()
        var page = 1
        while (page <= 50) {
            val resp = authed { t ->
                net {
                    http.get("$vehicleBase/connections") {
                        bearer(t)
                        userId?.let { url.parameters.append("filter[userId]", it) }
                        externalId?.let { url.parameters.append("filter[user.externalId]", it) }
                        vehicleId?.let { url.parameters.append("filter[vehicleId]", it) }
                        mode?.let { url.parameters.append("filter[vehicle.mode]", it) }
                        url.parameters.append("page[number]", page.toString())
                        url.parameters.append("page[size]", "50")
                    }
                }
            }
            val o = ok(resp, "list_connections")
            val data = o["data"]?.jsonArray ?: JsonArray(emptyList())
            data.forEach { el -> parseConnection(el)?.let(out::add) }
            val next = o["links"]?.let { runCatching { it.jsonObject }.getOrNull() }?.str("next")
            if (next == null || data.isEmpty()) break
            page++
        }
        return out
    }

    private fun parseConnection(el: JsonElement): ScConnection? {
        val c = runCatching { el.jsonObject }.getOrNull() ?: return null
        val attrs = c.obj("attributes")
        val rel = c.obj("relationships")
        val vehicleId = rel?.obj("vehicle")?.obj("data")?.str("id") ?: return null
        val user = attrs?.obj("user")
        val userId = user?.str("id") ?: rel?.obj("user")?.obj("data")?.str("id") ?: return null
        val v = attrs?.obj("vehicle")
        return ScConnection(
            id = c.str("id") ?: return null,
            vehicleId = vehicleId,
            userId = userId,
            externalId = user?.str("externalId"),
            permissions = attrs?.get("permissions")?.let { runCatching { it.jsonArray.mapNotNull { p -> p.jsonPrimitive.contentOrNull } }.getOrNull() } ?: emptyList(),
            make = v?.str("make"), model = v?.str("model"), year = v?.int("year"),
            powertrainType = v?.str("powertrainType"), mode = v?.str("mode"),
            status = attrs?.obj("status")?.str("name"),
        )
    }

    suspend fun deleteConnection(connectionId: String) {
        val resp = authed { t -> net { http.delete("$vehicleBase/connections/$connectionId") { bearer(t) } } }
        if (resp.status.value == 404) return
        if (!resp.status.isSuccess()) fail(resp, "delete_connection")
    }

    // ---------------- vehicle data ----------------

    suspend fun vehicle(vehicleId: String): ScVehicleInfo {
        val resp = authed { t -> net { http.get("$vehicleBase/vehicles/$vehicleId") { bearer(t) } } }
        val d = ok(resp, "get_vehicle").obj("data") ?: throw SmartcarError(502, "SERVER", "bad_response", "Empty vehicle")
        val a = d.obj("attributes")
        return ScVehicleInfo(d.str("id") ?: vehicleId, a?.str("make"), a?.str("model"), a?.int("year"), a?.str("powertrainType"), a?.str("mode"))
    }

    suspend fun signals(vehicleId: String, userId: String, unitSystem: String = "metric"): ScSignals {
        val resp = authed { t ->
            net {
                http.get("$vehicleBase/vehicles/$vehicleId/signals") {
                    bearer(t); header("sc-user-id", userId); header("SC-Unit-System", unitSystem)
                }
            }
        }
        val data = ok(resp, "list_signals")["data"]?.jsonArray ?: JsonArray(emptyList())
        return ScSignals(data.mapNotNull { el ->
            val s = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val a = s.obj("attributes")
            val code = a?.str("code") ?: s.str("id") ?: return@mapNotNull null
            val status = a?.obj("status")
            ScSignal(code, status?.str("value"), a?.obj("body"), status?.obj("error")?.str("code"))
        })
    }

    // ---------------- commands ----------------

    /**
     * Submits a command. Returns the execution: terminal when it finished within [waitSeconds],
     * otherwise PENDING (poll [execution]). Smartcar errors within the wait are thrown as [SmartcarError].
     */
    suspend fun command(vehicleId: String, userId: String, cmd: ScCommand, percent: Int? = null, waitSeconds: Int = 25): ScExecution {
        val body = if (cmd == ScCommand.CHARGE_LIMIT) {
            val p = requireNotNull(percent) { "percent required" }
            require(p in 50..100) { "percent must be 50..100" }
            """{"data":{"attributes":{"percent":$p}}}"""
        } else null
        val resp = authed { t ->
            net {
                http.post("$vehicleBase/vehicles/$vehicleId/${cmd.path}") {
                    bearer(t); header("sc-user-id", userId); header("Prefer", "wait=${waitSeconds.coerceIn(0, 150)}")
                    if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
                }
            }
        }
        if (resp.status.value != 200 && resp.status.value != 202) fail(resp, cmd.commandType)
        val exec = parseExecution(json.parseToJsonElement(resp.bodyAsText()).jsonObject, resp.headers["Retry-After"]?.toLongOrNull())
        log.info("smartcar_command type={} status={} http={}", cmd.commandType, exec.status, resp.status.value)
        return exec
    }

    suspend fun execution(executionId: String): ScExecution {
        val resp = authed { t -> net { http.get("$vehicleBase/command-executions/$executionId") { bearer(t) } } }
        return parseExecution(ok(resp, "get_execution"), resp.headers["Retry-After"]?.toLongOrNull())
    }

    private fun parseExecution(o: JsonObject, retryAfter: Long?): ScExecution {
        val d = o.obj("data") ?: throw SmartcarError(502, "SERVER", "bad_response", "Empty execution")
        val a = d.obj("attributes")
        val st = a?.obj("status")
        val err = st?.obj("error")
        val status = st?.str("value") ?: throw SmartcarError(502, "SERVER", "bad_response", "Execution without status")
        return ScExecution(d.str("id") ?: "", a?.str("commandType"), status, err?.str("type"), err?.str("code"), err?.str("detail"), retryAfter)
    }

    // ---------------- errors ----------------

    private suspend fun ok(resp: HttpResponse, action: String): JsonObject {
        if (!resp.status.isSuccess()) fail(resp, action)
        val text = resp.bodyAsText()
        return runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse {
            throw SmartcarError(502, "SERVER", "bad_response", "Unexpected response from Smartcar.")
        }
    }

    private suspend fun fail(resp: HttpResponse, action: String): Nothing {
        val raw = runCatching { resp.bodyAsText() }.getOrDefault("")
        val first = runCatching { json.parseToJsonElement(raw).jsonObject["errors"]!!.jsonArray[0].jsonObject }.getOrNull()
        val retry = resp.headers["retry-after"]?.toLongOrNull()
        val err = SmartcarError(
            resp.status.value, first?.str("type"), first?.str("code"),
            first?.str("detail") ?: first?.str("title"), retry, first?.str("suggestedUserMessage"),
        )
        log.warn("smartcar_error action={} status={} type={} code={}", action, err.status, err.type, err.code)
        throw err
    }
}

// ---------------- webhooks ----------------

/** Smartcar webhook helpers: VERIFY challenge and `SC-Signature` (HMAC-SHA256 hex, keyed with the Application Management Token). */
object SmartcarWebhook {
    fun hmacHex(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun signatureValid(secret: String, rawBody: String, signature: String?): Boolean {
        if (signature.isNullOrBlank()) return false
        val expected = hmacHex(secret, rawBody)
        return MessageDigest.isEqual(expected.toByteArray(), signature.trim().lowercase().toByteArray())
    }

    sealed interface Event {
        data class Verify(val challengeResponse: String) : Event
        data class VehicleState(val eventId: String?, val vehicleId: String, val userId: String?, val triggers: List<String>, val signals: List<ScSignal>) : Event
        data class VehicleError(val eventId: String?, val vehicleId: String, val userId: String?) : Event
        data class Other(val type: String?) : Event
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** Parses a (signature-checked) payload. VERIFY answers with the HMAC of the challenge. */
    fun parse(secret: String, rawBody: String): Event {
        val o = json.parseToJsonElement(rawBody).jsonObject
        val type = o.str("eventType")
        val data = o.obj("data")
        return when (type) {
            "VERIFY" -> Event.Verify(hmacHex(secret, data?.str("challenge") ?: o.obj("payload")?.str("challenge") ?: ""))
            "VEHICLE_STATE" -> Event.VehicleState(
                o.str("eventId"),
                data?.obj("vehicle")?.str("id") ?: return Event.Other(type),
                data?.obj("user")?.str("id"),
                data["triggers"]?.let { runCatching { it.jsonArray.mapNotNull { t -> t.jsonObject.str("code") } }.getOrNull() } ?: emptyList(),
                data["signals"]?.let { arr ->
                    runCatching {
                        arr.jsonArray.mapNotNull { s ->
                            val so = s.jsonObject
                            val code = so.str("code") ?: return@mapNotNull null
                            ScSignal(code, so.obj("status")?.str("value") ?: "SUCCESS", so.obj("body"), null)
                        }
                    }.getOrNull()
                } ?: emptyList(),
            )
            "VEHICLE_ERROR" -> Event.VehicleError(o.str("eventId"), data?.obj("vehicle")?.str("id") ?: return Event.Other(type), data?.obj("user")?.str("id"))
            else -> Event.Other(type)
        }
    }
}

// ---------------- Connect sessions ----------------

/**
 * Short-lived, single-use Connect sessions. The backend creates `state` (CSRF) and `externalId`
 * (ownership correlation) for an app user; after Connect the backend reads Smartcar's own
 * connection list filtered by that externalId, so ownership never rests on a client claim.
 */
class SmartcarConnectSessions(private val ttlMs: Long = 10 * 60_000, private val clock: () -> Long = System::currentTimeMillis) {
    data class Session(val owner: String, val state: String, val externalId: String, val expiresAt: Long, val tag: String?)

    enum class Failure { UNKNOWN_STATE, EXPIRED, WRONG_OWNER }
    class SessionException(val failure: Failure) : RuntimeException(failure.name)

    private val byState = ConcurrentHashMap<String, Session>()
    private val random = SecureRandom()

    private fun token(bytes: Int): String {
        val b = ByteArray(bytes); random.nextBytes(b)
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }

    /** [tag] is optional caller context (e.g. the app's vehicle row being bound). */
    fun create(owner: String, tag: String? = null): Session {
        val now = clock()
        byState.values.removeIf { it.expiresAt < now }
        // externalId: [A-Za-z0-9._-], ≤100 chars (Smartcar rule). URL-safe base64 can contain '_' and '-' only.
        val s = Session(owner, token(32), "ext." + token(24), now + ttlMs, tag)
        byState[s.state] = s
        return s
    }

    /** Validates and consumes (single use). */
    fun consume(state: String, owner: String): Session {
        val s = byState[state] ?: throw SessionException(Failure.UNKNOWN_STATE)
        if (s.owner != owner) throw SessionException(Failure.WRONG_OWNER)
        byState.remove(state)
        if (s.expiresAt < clock()) throw SessionException(Failure.EXPIRED)
        return s
    }
}

// ---------------- JSON helpers ----------------

private fun JsonObject.obj(key: String): JsonObject? = this[key]?.let { runCatching { it.jsonObject }.getOrNull() }
private fun JsonObject.str(key: String): String? = this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
private fun JsonObject.num(key: String): Double? = this[key]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
private fun JsonObject.int(key: String): Int? = this[key]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
private fun JsonObject.bool(key: String): Boolean? = this[key]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() }
