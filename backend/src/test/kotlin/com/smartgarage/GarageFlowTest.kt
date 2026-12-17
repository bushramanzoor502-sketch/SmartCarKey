package com.smartgarage

import com.smartgarage.auth.Passwords
import com.smartgarage.db.Store
import com.smartgarage.service.CompatibilityService
import com.smartgarage.service.ConnectSettings
import com.smartgarage.smartcar.SmartcarV3
import com.smartgarage.smartcar.SmartcarWebhook
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SmartGarage backend against a FAKE Smartcar (MockEngine): email accounts, per-account
 * ownership, Connect, commands with read-back, disconnect, webhooks. Not evidence of a working
 * Smartcar integration; that is the Vehicle Simulator run in docs/SMARTCAR_INTEGRATION_REPORT.md.
 */
class GarageFlowTest {
    private val appKey = "test-app-key"
    private val mgmt = "mgmt-token"

    private class FakeSmartcar {
        val connections = CopyOnWriteArrayList<Pair<String, String>>() // externalId to vehicleId
        val deleted = CopyOnWriteArrayList<String>()
        var locked = true
        var mode = "sync" // sync | pending | ignore
        var onConnections: () -> Unit = {}
        private val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { req ->
            val p = req.url.encodedPath
            when {
                p.endsWith("/oauth2/token") -> respond("""{"access_token":"t","expires_in":3600}""", HttpStatusCode.OK, json)
                req.method == HttpMethod.Delete -> { deleted += p.substringAfterLast("/"); connections.removeIf { "conn-${it.second}" == p.substringAfterLast("/") }; respond("", HttpStatusCode.NoContent) }
                p.endsWith("/connections") -> {
                    onConnections()
                    val ext = req.url.parameters["filter[user.externalId]"]
                    val list = connections.filter { ext == null || it.first == ext }.joinToString(",") { (e, v) ->
                        """{"id":"conn-$v","attributes":{"permissions":["read_security","control_security","control_charge"],
                        "vehicle":{"make":"TESLA","model":"Model Y","year":2023,"mode":"simulated","powertrainType":"BEV"},
                        "user":{"id":"scu","externalId":"$e"},"status":{"name":"ACTIVE"}},
                        "relationships":{"vehicle":{"data":{"id":"$v","type":"vehicle"}},"user":{"data":{"id":"scu","type":"user"}}}}"""
                    }
                    respond("""{"data":[$list],"links":{}}""", HttpStatusCode.OK, json)
                }
                p.endsWith("/signals") -> respond("""{"data":[
                    {"id":"closure-islocked","attributes":{"code":"closure-islocked","body":{"value":$locked},"status":{"value":"SUCCESS"}}},
                    {"id":"tractionbattery-stateofcharge","attributes":{"code":"tractionbattery-stateofcharge","body":{"value":77},"status":{"value":"SUCCESS"}}},
                    {"id":"closure-windows","attributes":{"code":"closure-windows","body":{"values":[{"row":0,"column":0,"isOpen":true}]},"status":{"value":"SUCCESS"}}},
                    {"id":"internalcombustionengine-fuellevel","attributes":{"code":"internalcombustionengine-fuellevel","status":{"value":"UNAVAILABLE"}}}
                  ]}""", HttpStatusCode.OK, json)
                p.contains("/commands/") -> when (mode) {
                    "pending" -> respond("""{"data":{"id":"exec_1","attributes":{"commandType":"security-lock","status":{"value":"PENDING"}}}}""", HttpStatusCode.Accepted, json)
                    else -> {
                        if (mode == "sync") locked = p.endsWith("/lock")
                        respond("""{"data":{"id":"exec_1","attributes":{"commandType":"security-lock","status":{"value":"SUCCESS"}}}}""", HttpStatusCode.OK, json)
                    }
                }
                p.contains("/command-executions/") -> { locked = true; respond("""{"data":{"id":"exec_1","attributes":{"commandType":"security-lock","status":{"value":"SUCCESS"}}}}""", HttpStatusCode.OK, json) }
                else -> respond("{}", HttpStatusCode.NotFound, json)
            }
        }
    }

    private val compatEngine = MockEngine { req ->
        val region = req.url.parameters["filter[region]"]
        if (region == "CA") respond("down", HttpStatusCode.ServiceUnavailable)
        else respond(
            """{"data":[
              {"id":"TESLA-Model 3-2017-2026-BEV-US","attributes":{"make":"Tesla","powertrainType":"BEV","capabilities":[{"type":"command","capability":"closure-lock"},{"type":"command","capability":"charge-start"}]}},
              {"id":"TESLA-Model Y-2020-2026-BEV-US","attributes":{"make":"Tesla","powertrainType":"BEV","capabilities":[]}},
              {"id":"MERCEDES_BENZ-EQS-2022-2026-BEV-US","attributes":{"make":"Mercedes-Benz","powertrainType":"BEV","capabilities":[{"type":"signal","capability":"closure-doors"}]}}
            ],"meta":{"totalCount":3}}""",
            HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }

    private fun run(
        connectSettings: ConnectSettings = ConnectSettings("cid", "sccid://oauth", "simulated"),
        block: suspend ApplicationTestBuilder.(HttpClient, FakeSmartcar) -> Unit,
    ) = testApplication {
        val sc = FakeSmartcar()
        application {
            module(
                AppDeps(
                    Store("jdbc:h2:mem:${UUID.randomUUID()};DB_CLOSE_DELAY=-1"),
                    SmartcarV3("cid", "secret", sc.engine, vehicleBase = "https://sc.test/v3", tokenUrl = "https://iam.test/oauth2/token"),
                    connectSettings,
                    "test-secret-that-is-definitely-longer-than-32-bytes", appKey, managementToken = mgmt,
                    compatibility = CompatibilityService(HttpClient(compatEngine), "https://compat.test/v3/compatible-vehicles"),
                    passwords = Passwords(iterations = 1_000),
                    connectRetryDelayMs = 0,
                ),
            )
        }
        block(createClient { install(ContentNegotiation) { json() }; defaultRequest { header("X-App-Key", appKey) } }, sc)
    }

    private suspend fun HttpClient.signup(email: String = "u${UUID.randomUUID()}@example.com", password: String = "correct horse"): SessionDto =
        post("/api/auth/signup") { contentType(ContentType.Application.Json); setBody(SignupRequest(email, password)) }.also {
            assertEquals(HttpStatusCode.Created, it.status, it.bodyAsText())
        }.body()

    private suspend fun HttpClient.install(): SessionDto = signup()

    private suspend fun HttpClient.login(email: String, password: String) =
        post("/api/auth/login") { contentType(ContentType.Application.Json); setBody(LoginRequest(email, password)) }

    private suspend fun HttpClient.connected(sc: FakeSmartcar): Pair<String, VehicleSummary> {
        val t = install().accessToken
        val s: ConnectSessionDto = post("/api/smartcar/connect") { bearerAuth(t) }.body()
        sc.connections += s.externalId to "veh1"
        val list: List<VehicleSummary> = post("/api/smartcar/connect/complete") {
            bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(s.state))
        }.body()
        return t to list.single()
    }

    @Test fun `the app key and a signed-in account are both required`() = run { c, _ ->
        assertEquals(HttpStatusCode.Unauthorized, c.get("/api/vehicles") { header("X-App-Key", "wrong") }.status)
        assertEquals(HttpStatusCode.Unauthorized, c.get("/api/vehicles").status) // no session
        assertEquals(HttpStatusCode.OK, c.get("/health").status)
    }

    @Test fun `Connect reports missing Connect client credentials without using M2M credentials`() =
        run(connectSettings = ConnectSettings(null, "", "simulated")) { c, _ ->
            val token = c.install().accessToken
            val response = c.post("/api/smartcar/connect") { bearerAuth(token) }
            assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
            assertTrue(response.bodyAsText().contains("smartcar_connect_not_configured"))
        }

    @Test fun `Connect session uses its separately configured client ID`() =
        run(connectSettings = ConnectSettings("connect-cid", "scconnect-cid://oauth", "simulated")) { c, _ ->
            val token = c.install().accessToken
            val session: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(token) }.body()
            assertEquals("connect-cid", session.clientId)
        }

    @Test fun `refresh tokens rotate and the old one stops working`() = run { c, _ ->
        val s = c.install()
        val next: SessionDto = c.post("/api/auth/refresh") { contentType(ContentType.Application.Json); setBody(RefreshRequest(s.refreshToken)) }.body()
        assertTrue(next.refreshToken != s.refreshToken)
        assertEquals(HttpStatusCode.Unauthorized, c.post("/api/auth/refresh") { contentType(ContentType.Application.Json); setBody(RefreshRequest(s.refreshToken)) }.status)
    }

    @Test fun `connect links only Smartcar's connections for the session, scoped to the account`() = run { c, sc ->
        val (t, v) = c.connected(sc)
        assertEquals("veh1", v.id)
        assertEquals("", v.userId) // the Smartcar user id never reaches the app
        assertEquals("ACTIVE", c.get("/api/vehicles") { bearerAuth(t) }.body<List<VehicleSummary>>().single().status)
        val other = c.install().accessToken
        assertTrue(c.get("/api/vehicles") { bearerAuth(other) }.body<List<VehicleSummary>>().isEmpty())
        assertEquals(HttpStatusCode.NotFound, c.get("/api/vehicles/veh1/state") { bearerAuth(other) }.status)
        assertEquals(HttpStatusCode.NotFound, c.post("/api/vehicles/veh1/unlock") { bearerAuth(other) }.status)
    }

    @Test fun `state carries capabilities and leaves unavailable signals empty`() = run { c, sc ->
        val (t, _) = c.connected(sc)
        val s: VehicleState = c.get("/api/vehicles/veh1/state") { bearerAuth(t) }.body()
        assertEquals(true, s.isLocked)
        assertEquals(77.0, s.batteryPercent)
        assertNull(s.fuelPercent)
        assertTrue("internalcombustionengine-fuellevel" in s.unavailable)
        assertEquals(listOf("LOCK", "UNLOCK", "CHARGE_START", "CHARGE_STOP", "CHARGE_LIMIT"), s.capabilities)
        assertEquals("Front Left window", s.windows.single().position)
    }

    @Test fun `success is confirmed by read-back, never assumed`() = run { c, sc ->
        val (t, _) = c.connected(sc)
        val ok: CommandResult = c.post("/api/vehicles/veh1/unlock") { bearerAuth(t) }.body()
        assertEquals("SUCCESS", ok.status); assertEquals(true, ok.confirmed)
        sc.mode = "ignore" // Smartcar says SUCCESS but the car doesn't change
        val notSeen: CommandResult = c.post("/api/vehicles/veh1/lock") { bearerAuth(t) }.body()
        assertEquals("SUCCESS", notSeen.status); assertEquals(false, notSeen.confirmed)
        sc.mode = "pending"
        val pending: CommandResult = c.post("/api/vehicles/veh1/lock") { bearerAuth(t) }.body()
        assertEquals("PENDING", pending.status); assertNull(pending.confirmed)
        val done: CommandResult = c.get("/api/vehicles/veh1/commands/${pending.executionId}") { bearerAuth(t) }.body()
        assertEquals("SUCCESS", done.status); assertEquals(true, done.confirmed)
        assertEquals(HttpStatusCode.BadRequest, c.post("/api/vehicles/veh1/charge/limit") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ChargeLimitRequest(20)) }.status)
    }

    @Test fun `cancelled and replayed connects are refused`() = run { c, sc ->
        val t = c.install().accessToken
        val s: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(t) }.body()
        val r = c.post("/api/smartcar/connect/complete") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(s.state, "user_exited")) } // what SDK 4.4.0 sends on Back (seen on device)
        assertEquals(HttpStatusCode.BadRequest, r.status); assertTrue(r.bodyAsText().contains("connect_cancelled"))
        sc.connections += s.externalId to "veh9"
        assertEquals(HttpStatusCode.BadRequest, c.post("/api/smartcar/connect/complete") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(s.state)) }.status)
    }

    @Test fun `disconnect revokes the Smartcar connection`() = run { c, sc ->
        val (t, _) = c.connected(sc)
        assertEquals(HttpStatusCode.NoContent, c.delete("/api/vehicles/veh1") { bearerAuth(t) }.status)
        assertEquals(listOf("conn-veh1"), sc.deleted)
        assertTrue(c.get("/api/vehicles") { bearerAuth(t) }.body<List<VehicleSummary>>().isEmpty())
    }

    @Test fun `webhooks answer VERIFY and require a valid signature`() = run { c, _ ->
        val v = c.post("/webhooks/smartcar") { setBody("""{"eventType":"VERIFY","data":{"challenge":"xyz"}}""") }
        assertTrue(v.bodyAsText().contains(SmartcarWebhook.hmacHex(mgmt, "xyz")))
        val body = """{"eventId":"1","eventType":"VEHICLE_STATE","data":{"vehicle":{"id":"veh1"},"user":{"id":"scu"},"triggers":[],"signals":[]}}"""
        assertEquals(HttpStatusCode.Unauthorized, c.post("/webhooks/smartcar") { setBody(body) }.status)
        assertEquals(HttpStatusCode.OK, c.post("/webhooks/smartcar") { header("SC-Signature", SmartcarWebhook.hmacHex(mgmt, body)); setBody(body) }.status)
    }

    // ---------------- accounts ----------------

    @Test fun `signup, login and the account's cars on a new device`() = run { c, sc ->
        val email = "Owner${UUID.randomUUID()}@Example.com"
        val first = c.signup(email, "s3cret-pass")
        assertEquals(email.lowercase(), first.email)
        val s: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(first.accessToken) }.body()
        sc.connections += s.externalId to "veh1"
        c.post("/api/smartcar/connect/complete") { bearerAuth(first.accessToken); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(s.state)) }
        // "Reinstall": log in again, the car is still there.
        val second: SessionDto = c.login(email.uppercase(), "s3cret-pass").body()
        assertEquals("veh1", c.get("/api/vehicles") { bearerAuth(second.accessToken) }.body<List<VehicleSummary>>().single().id)
        assertEquals(email.lowercase(), c.get("/api/account") { bearerAuth(second.accessToken) }.body<AccountDto>().email)
    }

    @Test fun `duplicate emails, weak passwords and wrong passwords are refused`() = run { c, _ ->
        val email = "dup${UUID.randomUUID()}@example.com"
        c.signup(email, "password-1")
        val dup = c.post("/api/auth/signup") { contentType(ContentType.Application.Json); setBody(SignupRequest(email, "password-2")) }
        assertEquals(HttpStatusCode.Conflict, dup.status)
        val weak = c.post("/api/auth/signup") { contentType(ContentType.Application.Json); setBody(SignupRequest("x${UUID.randomUUID()}@example.com", "short")) }
        assertEquals(HttpStatusCode.BadRequest, weak.status); assertTrue(weak.bodyAsText().contains("weak_password"))
        val bad = c.post("/api/auth/signup") { contentType(ContentType.Application.Json); setBody(SignupRequest("not-an-email", "password-1")) }
        assertTrue(bad.bodyAsText().contains("invalid_email"))
        val wrong = c.login(email, "nope-nope")
        assertEquals(HttpStatusCode.Unauthorized, wrong.status); assertTrue(wrong.bodyAsText().contains("invalid_credentials"))
        assertEquals(HttpStatusCode.Unauthorized, c.login("nobody${UUID.randomUUID()}@example.com", "password-1").status)
    }

    @Test fun `repeated wrong passwords are rate limited`() = run { c, _ ->
        val email = "rl${UUID.randomUUID()}@example.com"
        c.signup(email, "password-1")
        repeat(8) { assertEquals(HttpStatusCode.Unauthorized, c.login(email, "wrong-pass").status) }
        assertEquals(HttpStatusCode.TooManyRequests, c.login(email, "password-1").status)
    }

    @Test fun `logout ends the device session at once`() = run { c, _ ->
        val s = c.signup()
        assertEquals(HttpStatusCode.OK, c.get("/api/vehicles") { bearerAuth(s.accessToken) }.status)
        assertEquals(HttpStatusCode.NoContent, c.post("/api/auth/logout") { bearerAuth(s.accessToken) }.status)
        assertEquals(HttpStatusCode.Unauthorized, c.get("/api/vehicles") { bearerAuth(s.accessToken) }.status)
        assertEquals(HttpStatusCode.Unauthorized, c.post("/api/auth/refresh") { contentType(ContentType.Application.Json); setBody(RefreshRequest(s.refreshToken)) }.status)
    }

    @Test fun `changing the password signs out other devices`() = run { c, _ ->
        val email = "cp${UUID.randomUUID()}@example.com"
        val phone = c.signup(email, "old-password")
        val tablet: SessionDto = c.login(email, "old-password").body()
        val wrong = c.post("/api/auth/password/change") { bearerAuth(phone.accessToken); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("bad-guess-1", "new-password")) }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        assertEquals(HttpStatusCode.NoContent, c.post("/api/auth/password/change") { bearerAuth(phone.accessToken); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("old-password", "new-password")) }.status)
        assertEquals(HttpStatusCode.OK, c.get("/api/vehicles") { bearerAuth(phone.accessToken) }.status)
        assertEquals(HttpStatusCode.Unauthorized, c.get("/api/vehicles") { bearerAuth(tablet.accessToken) }.status)
        assertEquals(HttpStatusCode.Unauthorized, c.login(email, "old-password").status)
        assertEquals(HttpStatusCode.OK, c.login(email, "new-password").status)
    }

    @Test fun `deleting the account revokes its Smartcar connections and removes it`() = run { c, sc ->
        val email = "del${UUID.randomUUID()}@example.com"
        val first = c.signup(email, "delete-me-1")
        val s: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(first.accessToken) }.body()
        sc.connections += s.externalId to "veh7"
        c.post("/api/smartcar/connect/complete") { bearerAuth(first.accessToken); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(s.state)) }
        val wrong = c.delete("/api/account") { bearerAuth(first.accessToken); contentType(ContentType.Application.Json); setBody(PasswordConfirmRequest("not-it-at-all")) }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        assertEquals(HttpStatusCode.NoContent, c.delete("/api/account") { bearerAuth(first.accessToken); contentType(ContentType.Application.Json); setBody(PasswordConfirmRequest("delete-me-1")) }.status)
        assertEquals(listOf("conn-veh7"), sc.deleted)
        assertEquals(HttpStatusCode.Unauthorized, c.login(email, "delete-me-1").status)
        assertEquals(HttpStatusCode.Created, c.post("/api/auth/signup") { contentType(ContentType.Application.Json); setBody(SignupRequest(email, "delete-me-1")) }.status)
    }

    @Test fun `password reset is off without an email provider`() = run { c, _ ->
        assertEquals(false, c.get("/api/config").body<AppConfigDto>().passwordReset)
        val r = c.post("/api/auth/password/forgot") { contentType(ContentType.Application.Json); setBody(ForgotPasswordRequest("a@example.com")) }
        assertEquals(HttpStatusCode.NotImplemented, r.status)
    }

    // ---------------- brands + Connect pre-selection ----------------

    @Test fun `brands come from the Compatibility API, folded per make, with a bundled fallback`() = run { c, _ ->
        val us: BrandsResponse = c.get("/api/brands?region=US").body()
        assertEquals("smartcar", us.source)
        assertEquals(listOf("MERCEDES_BENZ", "TESLA"), us.brands.map { it.code })
        val tesla = us.brands.single { it.code == "TESLA" }
        assertEquals(2, tesla.modelCount); assertTrue(tesla.lockUnlock); assertTrue(tesla.charging)
        assertEquals(false, us.brands.single { it.code == "MERCEDES_BENZ" }.lockUnlock)
        val ca: BrandsResponse = c.get("/api/brands?region=CA").body() // API down -> bundled snapshot
        assertEquals("bundled", ca.source); assertTrue(ca.brands.any { it.code == "TESLA" })
        assertEquals(HttpStatusCode.BadRequest, c.get("/api/brands?region=PK").status)
        val countries: List<CountryDto> = c.get("/api/countries").body()
        assertEquals(33, countries.size); assertEquals("EUROPE", countries.single { it.code == "GB" }.region)
    }

    @Test fun `Connect carries the chosen brand and only supported countries`() = run { c, _ ->
        val t = c.signup().accessToken
        val gb: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectRequest("tesla", "gb")) }.body()
        assertEquals("TESLA", gb.make); assertEquals("GB", gb.country)
        val pk: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectRequest("TESLA", "PK")) }.body()
        assertNull(pk.country)
        val bad = c.post("/api/smartcar/connect") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectRequest("tesla'; drop", null)) }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test fun `a connection that shows up late is still linked`() = run(connectSettings = ConnectSettings("cid", "sccid://oauth", "live")) { c, sc ->
        val t = c.signup().accessToken
        val s: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(t) }.body()
        var calls = 0
        sc.onConnections = { if (++calls == 2) sc.connections += s.externalId to "late1" }
        val list: List<VehicleSummary> = c.post("/api/smartcar/connect/complete") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(s.state)) }.body()
        assertEquals("late1", list.single().id)
    }

    @Test fun `live Connect with nothing reported is a clear error, never another user's car`() = run(connectSettings = ConnectSettings("cid", "sccid://oauth", "live")) { c, sc ->
        sc.connections += "someone-else" to "vehX"
        val t = c.signup().accessToken
        val s: ConnectSessionDto = c.post("/api/smartcar/connect") { bearerAuth(t) }.body()
        val r = c.post("/api/smartcar/connect/complete") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ConnectCompleteRequest(s.state)) }
        assertEquals(HttpStatusCode.NotFound, r.status); assertTrue(r.bodyAsText().contains("no_vehicles"))
    }
}
