package com.smartgarage.routes

import com.smartgarage.ApiException
import com.smartgarage.ConnectCompleteRequest
import com.smartgarage.ConnectRequest
import com.smartgarage.service.CompatibilityService
import com.smartgarage.service.GarageService
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.util.getOrFail
import kotlinx.serialization.json.Json

private val lenient = Json { ignoreUnknownKeys = true }

/** Supported brands and countries: public data, shown before and during "Add car". */
fun Route.catalogRoutes(compat: CompatibilityService) {
    get("/api/brands") { call.respond(compat.brands(call.request.queryParameters["region"] ?: "US")) }
    get("/api/countries") { call.respond(compat.countries()) }
}

fun Route.vehicleRoutes(garage: GarageService) = authenticate("user") {
    // Smartcar Connect: a single-use session for the SDK (optionally with brand + country), then completion with the returned state.
    post("/api/smartcar/connect") {
        val body = call.receiveText()
        val req = if (body.isBlank()) ConnectRequest() else runCatching { lenient.decodeFromString<ConnectRequest>(body) }
            .getOrElse { throw ApiException(400, "invalid_request", "Malformed request.") }
        call.respond(garage.connectSession(call.ownerId(), req))
    }
    post("/api/smartcar/connect/complete") {
        val r = call.receive<ConnectCompleteRequest>()
        call.respond(garage.completeConnect(call.ownerId(), r.state, r.error))
    }

    // GET /api/vehicles: this account's vehicles only
    get("/api/vehicles") { call.respond(garage.vehicles(call.ownerId())) }

    get("/api/vehicles/{id}") { call.respond(garage.vehicle(call.ownerId(), call.parameters.getOrFail("id"))) }

    // Disconnect: revokes the Smartcar connection and forgets the vehicle.
    delete("/api/vehicles/{id}") {
        garage.disconnect(call.ownerId(), call.parameters.getOrFail("id"))
        call.respond(HttpStatusCode.NoContent)
    }

    // GET /api/vehicles/{id}/state: live signals plus this vehicle's capabilities
    get("/api/vehicles/{id}/state") { call.respond(garage.state(call.ownerId(), call.parameters.getOrFail("id"))) }
}

/** Open: health check and Smartcar webhooks (signature-verified). */
fun Route.publicRoutes(garage: GarageService) {
    get("/health") { call.respond(HttpStatusCode.OK, mapOf("status" to "ok")) }
    post("/webhooks/smartcar") {
        val reply = garage.webhook(call.receiveText(), call.request.headers["SC-Signature"])
        if (reply.body != null) call.respondText(reply.body, ContentType.Application.Json, HttpStatusCode.fromValue(reply.status))
        else call.respond(HttpStatusCode.fromValue(reply.status))
    }
}
