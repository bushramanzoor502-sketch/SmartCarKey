package com.smartgarage

import com.smartgarage.auth.AccountAuth
import com.smartgarage.auth.Mailer
import com.smartgarage.auth.Passwords
import com.smartgarage.auth.ResendMailer
import com.smartgarage.db.Store
import com.smartgarage.routes.authRoutes
import com.smartgarage.routes.catalogRoutes
import com.smartgarage.routes.commandRoutes
import com.smartgarage.routes.publicRoutes
import com.smartgarage.routes.vehicleRoutes
import com.smartgarage.service.CompatibilityService
import com.smartgarage.service.ConnectSettings
import com.smartgarage.service.GarageService
import com.smartgarage.smartcar.SmartcarV3
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.callloging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.slf4j.event.Level
import java.io.File
import java.security.MessageDigest

/** Everything the module needs, so tests can use an in-memory store and a fake Smartcar. */
class AppDeps(
    val store: Store,
    val smartcar: SmartcarV3,
    val connect: ConnectSettings,
    val jwtSecret: String,
    val appApiKey: String?,
    val unitSystem: String = "metric",
    val managementToken: String? = null,
    val compatibility: CompatibilityService = CompatibilityService(),
    val mailer: Mailer? = null,
    val passwords: Passwords = Passwords(),
    val connectRetryDelayMs: Long = 1_000,
)

fun main() {
    try {
        Config.validateOrThrow()
    } catch (e: Exception) {
        System.err.println("\n[startup error] ${e.message}\n")
        return
    }
    val port = Config.port
    val store = Config.databaseUrl?.let { Store.fromDatabaseUrl(it) } ?: run {
        File(Config.dbPath).absoluteFile.parentFile?.mkdirs()
        Store("jdbc:h2:file:${Config.dbPath}")
    }
    val resendKey = Config.resendApiKey
    val emailFrom = Config.emailFrom
    val deps = AppDeps(
        store = store,
        smartcar = SmartcarV3(Config.clientId, Config.clientSecret),
        connect = ConnectSettings(Config.connectClientId, Config.redirectUri, Config.connectMode),
        jwtSecret = Config.jwtSecret,
        appApiKey = Config.appApiKey,
        unitSystem = Config.unitSystem,
        managementToken = Config.managementToken,
        mailer = if (resendKey != null && emailFrom != null) ResendMailer(resendKey, emailFrom) else null,
    )
    println(
        "Starting SmartGarage backend on http://0.0.0.0:$port (Smartcar Connect mode: ${Config.connectMode}, " +
            "app key: ${if (Config.appApiKey.isNullOrBlank()) "OFF" else "ON"}, webhooks: ${if (Config.managementToken != null) "ON" else "OFF"}, " +
            "database: ${if (Config.databaseUrl != null) "postgres" else "h2 file"}, password reset: ${if (deps.mailer != null) "ON" else "OFF"})",
    )
    embeddedServer(Netty, port = port, host = "0.0.0.0") { module(deps) }.start(wait = true)
}

fun Application.module(deps: AppDeps) {
    val appLog = log
    val auth = AccountAuth(deps.store, deps.jwtSecret, deps.mailer, deps.passwords)
    val garage = GarageService(deps.smartcar, deps.store, deps.connect, deps.unitSystem, deps.managementToken, connectRetryDelayMs = deps.connectRetryDelayMs)

    install(ContentNegotiation) {
        json(Json { prettyPrint = false; ignoreUnknownKeys = true; explicitNulls = false })
    }
    install(DefaultHeaders)
    // Method, path and status only: never bodies, tokens, Smartcar user ids or VINs.
    install(CallLogging) { level = Level.INFO }

    install(Authentication) {
        jwt("user") {
            verifier(auth.verifier)
            // The device session must still exist, so logout and password changes take effect immediately.
            validate { cred ->
                val sub = cred.payload.subject
                val sid = cred.payload.getClaim("sid").asString()
                if (sub != null && sid != null && withContext(Dispatchers.IO) { auth.sessionValid(sid, sub) }) JWTPrincipal(cred.payload) else null
            }
            challenge { _, _ -> call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Session expired.", "session_expired")) }
        }
    }

    install(StatusPages) {
        exception<ApiException> { call, e ->
            e.retryAfterSeconds?.let { call.response.header(HttpHeaders.RetryAfter, it.toString()) }
            call.respond(HttpStatusCode.fromValue(e.status), ErrorResponse(error = e.message ?: e.code, code = e.code))
        }
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ErrorResponse("Malformed request.", "invalid_request")) }
        exception<Throwable> { call, cause ->
            appLog.error("Unhandled error", cause)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse(error = "Internal error", code = "internal"))
        }
    }

    // Every /api call must carry the shared app key; /health and /webhooks stay open (webhooks are signature-checked).
    val appKey = deps.appApiKey?.toByteArray()
    if (appKey != null) {
        intercept(ApplicationCallPipeline.Plugins) {
            if (call.request.path().startsWith("/api")) {
                val given = call.request.header("X-App-Key")?.toByteArray() ?: ByteArray(0)
                if (!MessageDigest.isEqual(given, appKey)) {
                    call.respond(HttpStatusCode.Unauthorized, ErrorResponse(error = "Missing or wrong app key", code = "unauthorized"))
                    finish()
                }
            }
        }
    }

    routing {
        publicRoutes(garage)
        authRoutes(auth, garage, deps.connect.mode)
        catalogRoutes(deps.compatibility)
        vehicleRoutes(garage)
        commandRoutes(garage)
    }
}
