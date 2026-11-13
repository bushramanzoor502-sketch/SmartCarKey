package com.smartgarage.routes

import com.smartgarage.ChargeLimitRequest
import com.smartgarage.smartcar.SmartcarClient
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.util.getOrFail

fun Route.commandRoutes(smartcar: SmartcarClient) {

    post("/api/vehicles/{id}/lock") {
        val v = smartcar.resolveVehicle(call.parameters.getOrFail("id"))
        call.respond(smartcar.lock(v.id, v.userId))
    }

    post("/api/vehicles/{id}/unlock") {
        val v = smartcar.resolveVehicle(call.parameters.getOrFail("id"))
        call.respond(smartcar.unlock(v.id, v.userId))
    }

    post("/api/vehicles/{id}/charge/start") {
        val v = smartcar.resolveVehicle(call.parameters.getOrFail("id"))
        call.respond(smartcar.startCharge(v.id, v.userId))
    }

    post("/api/vehicles/{id}/charge/stop") {
        val v = smartcar.resolveVehicle(call.parameters.getOrFail("id"))
        call.respond(smartcar.stopCharge(v.id, v.userId))
    }

    post("/api/vehicles/{id}/charge/limit") {
        val v = smartcar.resolveVehicle(call.parameters.getOrFail("id"))
        val body = call.receive<ChargeLimitRequest>()
        call.respond(smartcar.setChargeLimit(v.id, v.userId, body.percent))
    }
}
