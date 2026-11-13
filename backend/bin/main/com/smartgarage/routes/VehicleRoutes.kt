package com.smartgarage.routes

import com.smartgarage.smartcar.SmartcarClient
import io.ktor.server.application.call
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.util.getOrFail

fun Route.vehicleRoutes(smartcar: SmartcarClient) {

    // GET /api/vehicles — vehicles connected to this application
    get("/api/vehicles") {
        val vehicles = smartcar.listVehicles()
        call.respond(vehicles)
    }

    // GET /api/vehicles/{id} — basic attributes
    get("/api/vehicles/{id}") {
        val id = call.parameters.getOrFail("id")
        val summary = smartcar.resolveVehicle(id)
        call.respond(summary)
    }

    // GET /api/vehicles/{id}/state — aggregated live signals
    get("/api/vehicles/{id}/state") {
        val id = call.parameters.getOrFail("id")
        val summary = smartcar.resolveVehicle(id)
        val state = smartcar.getVehicleState(summary)
        call.respond(state)
    }

    get("/health") {
        call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
    }
}
