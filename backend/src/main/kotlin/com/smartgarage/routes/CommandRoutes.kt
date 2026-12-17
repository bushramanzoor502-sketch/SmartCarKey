package com.smartgarage.routes

import com.smartgarage.ChargeLimitRequest
import com.smartgarage.service.GarageService
import com.smartgarage.smartcar.ScCommand
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.util.getOrFail

/** Vehicle commands (owner-scoped). Each returns the Smartcar execution with a read-back result. */
fun Route.commandRoutes(garage: GarageService) = authenticate("user") {
    post("/api/vehicles/{id}/lock") { call.respond(garage.command(call.ownerId(), call.parameters.getOrFail("id"), ScCommand.LOCK)) }
    post("/api/vehicles/{id}/unlock") { call.respond(garage.command(call.ownerId(), call.parameters.getOrFail("id"), ScCommand.UNLOCK)) }
    post("/api/vehicles/{id}/charge/start") { call.respond(garage.command(call.ownerId(), call.parameters.getOrFail("id"), ScCommand.CHARGE_START)) }
    post("/api/vehicles/{id}/charge/stop") { call.respond(garage.command(call.ownerId(), call.parameters.getOrFail("id"), ScCommand.CHARGE_STOP)) }
    post("/api/vehicles/{id}/charge/limit") {
        val body = call.receive<ChargeLimitRequest>()
        call.respond(garage.command(call.ownerId(), call.parameters.getOrFail("id"), ScCommand.CHARGE_LIMIT, body.percent))
    }
    // Follow a PENDING command by its Smartcar execution id.
    get("/api/vehicles/{id}/commands/{executionId}") {
        call.respond(garage.commandStatus(call.ownerId(), call.parameters.getOrFail("id"), call.parameters.getOrFail("executionId")))
    }
}
