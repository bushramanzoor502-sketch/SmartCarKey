package com.smartgarage

import com.smartgarage.routes.commandRoutes
import com.smartgarage.routes.vehicleRoutes
import com.smartgarage.smartcar.SmartcarClient
import com.smartgarage.smartcar.SmartcarException
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.callloging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.event.Level
import java.security.MessageDigest

fun main() {
    try {
        Config.validateOrThrow()
    } catch (e: Exception) {
        System.err.println("\n[startup error] ${e.message}\n")
        return
    }
    val port = Config.port
    println(
        "Starting SmartGarage backend on http://0.0.0.0:$port (vehicle mode: ${Config.vehicleMode}, " +
            "app key: ${if (Config.appApiKey.isNullOrBlank()) "OFF" else "ON"})"
    )
    embeddedServer(Netty, port = port, host = "0.0.0.0", module = Application::module).start(wait = true)
}

fun Application.module() {
    val appLog = log
    val smartcar = SmartcarClient(
        clientId = Config.clientId,
        clientSecret = Config.clientSecret,
        unitSystem = Config.unitSystem,
        vehicleMode = Config.vehicleMode,
    )

    install(ContentNegotiation) {
        json(Json {
            prettyPrint = false
            ignoreUnknownKeys = true
            explicitNulls = false
        })
    }

    install(DefaultHeaders)

    install(CallLogging) { level = Level.INFO }

    install(StatusPages) {
        exception<SmartcarException> { call, cause ->
            val httpStatus = when (cause.statusCode) {
                in 400..499 -> HttpStatusCode.fromValue(cause.statusCode)
                else -> HttpStatusCode.BadGateway
            }
            appLog.warn("Smartcar error ${cause.statusCode} ${cause.code}: ${cause.message}")
            call.respond(httpStatus, ErrorResponse(error = cause.message ?: "Smartcar error", code = cause.code, detail = cause.detail))
        }
        exception<Throwable> { call, cause ->
            appLog.error("Unhandled error", cause)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse(error = cause.message ?: "Internal error"))
        }
    }

    // Every /api call must carry the shared app key; /health stays open for the host's health check.
    val appKey = Config.appApiKey?.toByteArray()
    if (appKey != null) {
        intercept(ApplicationCallPipeline.Plugins) {
            if (call.request.path().startsWith("/api")) {
                val given = call.request.header("X-App-Key")?.toByteArray() ?: ByteArray(0)
                if (!MessageDigest.isEqual(given, appKey)) {
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        ErrorResponse(error = "Missing or wrong app key", code = "unauthorized"),
                    )
                    finish()
                }
            }
        }
    }

    routing {
        vehicleRoutes(smartcar)
        commandRoutes(smartcar)
    }
}
