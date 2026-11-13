package com.smartgarage.smartcar

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/* ---------- Token ---------- */

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("expires_in") val expiresIn: Long = 3600,
)

/* ---------- Connections (list of vehicles connected to the app) ----------
 * GET https://vehicle.api.smartcar.com/v3/connections
 * JSON:API-style envelope. We only read the fields we need and ignore the rest. */

@Serializable
data class ConnectionsEnvelope(
    val data: List<ConnectionResource> = emptyList(),
    val meta: PageMeta? = null,
    val links: Links? = null,
)

@Serializable
data class ConnectionResource(
    val id: String? = null,
    val type: String? = null,
    val attributes: ConnectionAttributes? = null,
    val relationships: ConnectionRelationships? = null,
)

@Serializable
data class ConnectionAttributes(
    val permissions: List<String> = emptyList(),
    val vehicle: ConnectionVehicle? = null,
    val user: ConnectionUser? = null,
    val status: StatusObj? = null,
)

@Serializable
data class ConnectionVehicle(
    val make: String? = null,
    val model: String? = null,
    val year: Int? = null,
    val mode: String? = null,
    @SerialName("powertrainType") val powertrainType: String? = null,
)

@Serializable
data class ConnectionUser(val id: String? = null, val externalId: String? = null)

@Serializable
data class StatusObj(val name: String? = null, val value: String? = null)

@Serializable
data class ConnectionRelationships(
    val vehicle: RelationshipRef? = null,
    val user: RelationshipRef? = null,
)

@Serializable
data class RelationshipRef(val data: RefData? = null)

@Serializable
data class RefData(val id: String? = null, val type: String? = null)

@Serializable
data class PageMeta(
    val pageNumber: Int? = null,
    val pageSize: Int? = null,
    val totalCount: Int? = null,
)

@Serializable
data class Links(
    val self: String? = null,
    val next: String? = null,
    val prev: String? = null,
)

/* ---------- Single vehicle attributes ----------
 * GET /v3/vehicles/{id} */

@Serializable
data class VehicleEnvelope(val data: VehicleResource? = null)

@Serializable
data class VehicleResource(
    val id: String? = null,
    val type: String? = null,
    val attributes: VehicleAttributes? = null,
)

@Serializable
data class VehicleAttributes(
    val make: String? = null,
    val model: String? = null,
    val year: Int? = null,
    @SerialName("powertrainType") val powertrainType: String? = null,
    val mode: String? = null,
)

/* ---------- Signals ----------
 * GET /v3/vehicles/{id}/signals        -> data is a List<SignalResource>
 * GET /v3/vehicles/{id}/signals/{code} -> data is a single SignalResource
 * The `body` shape varies per signal, so we keep it as a raw JsonObject. */

@Serializable
data class SignalListEnvelope(val data: List<SignalResource> = emptyList())

@Serializable
data class SignalEnvelope(val data: SignalResource? = null)

@Serializable
data class SignalResource(
    val id: String? = null,
    val type: String? = null,
    val attributes: SignalAttributes? = null,
)

@Serializable
data class SignalAttributes(
    val code: String? = null,
    val name: String? = null,
    val group: String? = null,
    val status: StatusObj? = null,
    val body: JsonObject? = null,
)

/* ---------- Command execution ----------
 * POST .../commands/... -> 200 (done) or 202 (pending, poll Location) */

@Serializable
data class CommandEnvelope(val data: CommandResource? = null, val errors: List<ApiError>? = null)

@Serializable
data class CommandResource(
    val id: String? = null,
    val type: String? = null,
    val attributes: CommandAttributes? = null,
    val links: CommandLinks? = null,
)

@Serializable
data class CommandAttributes(
    val commandType: String? = null,
    val status: StatusObj? = null,
    val executionMode: String? = null,
    val userId: String? = null,
    val vehicleId: String? = null,
)

@Serializable
data class CommandLinks(val self: String? = null)

/* ---------- Errors ---------- */

@Serializable
data class ErrorEnvelope(val errors: List<ApiError> = emptyList())

@Serializable
data class ApiError(
    val status: String? = null,
    val type: String? = null,
    val code: String? = null,
    val title: String? = null,
    val detail: String? = null,
    val meta: JsonElement? = null,
)
