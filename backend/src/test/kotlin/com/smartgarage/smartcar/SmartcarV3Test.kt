package com.smartgarage.smartcar

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Unit tests of the Smartcar v3 client against a fake Smartcar (MockEngine). Mocks prove parsing, not integration. */
class SmartcarV3Test {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private class Fake(val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
        val requests = mutableListOf<HttpRequestData>()
        var tokenCalls = 0
        val engine = MockEngine { req ->
            if (req.url.encodedPath.endsWith("/oauth2/token")) {
                tokenCalls++
                respond("""{"access_token":"tok$tokenCalls","token_type":"Bearer","expires_in":3600}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                requests += req
                handler(req)
            }
        }
    }

    private fun client(f: Fake, clock: () -> Long = { 1_000_000L }) =
        SmartcarV3("cid", "secret", f.engine, vehicleBase = "https://sc.test/v3", tokenUrl = "https://iam.test/oauth2/token", clock = clock)

    private fun connection(id: String, vehicle: String, user: String, ext: String?, perms: String) = """
        {"id":"$id","type":"connection","attributes":{"permissions":[$perms],
         "vehicle":{"make":"TESLA","model":"Model 3","year":2023,"mode":"simulated","powertrainType":"BEV"},
         "user":{"id":"$user"${if (ext != null) ",\"externalId\":\"$ext\"" else ""}},"status":{"name":"ACTIVE"}},
         "relationships":{"vehicle":{"data":{"id":"$vehicle","type":"vehicle"}},"user":{"data":{"id":"$user","type":"user"}}},
         "meta":{"createdAt":"2025-01-01T00:00:00Z"},"links":{"self":"/connections/$id"}}"""

    @Test fun `connections are paginated, filtered by externalId and carry permissions`() = runBlocking {
        val f = Fake { req ->
            val page = req.url.parameters["page[number]"]
            assertEquals("ext.abc", req.url.parameters["filter[user.externalId]"])
            assertEquals("Bearer tok1", req.headers["Authorization"])
            if (page == "1") respond("""{"data":[${connection("c1", "v1", "u1", "ext.abc", "\"control_security\",\"read_security\"")}],"meta":{"pageNumber":1,"pageSize":50},"links":{"next":"/connections?page[number]=2"}}""", HttpStatusCode.OK, jsonHeaders)
            else respond("""{"data":[${connection("c2", "v2", "u1", "ext.abc", "\"control_charge\"")}],"meta":{"pageNumber":2,"pageSize":50},"links":{}}""", HttpStatusCode.OK, jsonHeaders)
        }
        val list = client(f).connections(externalId = "ext.abc")
        assertEquals(listOf("v1", "v2"), list.map { it.vehicleId })
        assertEquals(listOf("control_security", "read_security"), list[0].permissions)
        assertEquals("u1", list[0].userId)
        assertEquals("ext.abc", list[0].externalId)
        assertEquals(2023, list[0].year)
        assertEquals(1, f.tokenCalls) // token cached
    }

    @Test fun `signals keep unavailable ones out of the values`() = runBlocking {
        val f = Fake {
            respond("""{"data":[
              {"id":"closure-islocked","type":"signal","attributes":{"code":"closure-islocked","body":{"value":true},"status":{"value":"SUCCESS"}}},
              {"id":"tractionbattery-stateofcharge","type":"signal","attributes":{"code":"tractionbattery-stateofcharge","body":{"value":81,"unit":"percent"},"status":{"value":"SUCCESS"}}},
              {"id":"closure-sunroof","type":"signal","attributes":{"code":"closure-sunroof","status":{"value":"UNAVAILABLE","error":{"code":"VEHICLE_NOT_CAPABLE"}}}}
            ]}""", HttpStatusCode.OK, jsonHeaders)
        }
        val s = client(f).signals("v1", "u1")
        assertEquals("u1", f.requests.single().headers["sc-user-id"])
        assertEquals(true, s.bool("closure-islocked"))
        assertEquals(81.0, s.num("tractionbattery-stateofcharge"))
        assertNull(s.bool("closure-sunroof", "isOpen"))
        assertEquals(listOf("closure-sunroof"), s.unavailable)
        assertFalse(s.ok("fuel-unknown"))
    }

    private fun exec(status: String, extra: String = "") =
        """{"data":{"id":"exec_1","type":"command-execution","attributes":{"commandType":"security-lock","status":{"value":"$status"$extra}},"links":{"self":"https://sc.test/v3/command-executions/exec_1"}}}"""

    @Test fun `a command that finishes in time returns the final execution`() = runBlocking {
        val f = Fake { req ->
            assertEquals("/v3/vehicles/v1/commands/security/lock", req.url.encodedPath)
            assertEquals("wait=25", req.headers["Prefer"])
            respond(exec("SUCCESS"), HttpStatusCode.OK, jsonHeaders)
        }
        val e = client(f).command("v1", "u1", ScCommand.LOCK)
        assertEquals("SUCCESS", e.status)
        assertTrue(e.terminal)
    }

    @Test fun `a 202 is pending and the execution endpoint gives the outcome`() = runBlocking {
        var n = 0
        val f = Fake { req ->
            n++
            if (req.url.encodedPath.contains("/commands/")) respond(exec("PENDING"), HttpStatusCode.Accepted, headersOf(HttpHeaders.ContentType to listOf("application/json"), "Retry-After" to listOf("3"), "Location" to listOf("https://sc.test/v3/command-executions/exec_1")))
            else {
                assertEquals("/v3/command-executions/exec_1", req.url.encodedPath)
                respond(exec("FAILURE", ""","error":{"status":"409","type":"VEHICLE_STATE","code":"ASLEEP"}"""), HttpStatusCode.OK, jsonHeaders)
            }
        }
        val c = client(f)
        val pending = c.command("v1", "u1", ScCommand.LOCK)
        assertEquals("PENDING", pending.status)
        assertEquals(3L, pending.retryAfterSeconds)
        val done = c.execution(pending.id)
        assertEquals("FAILURE", done.status)
        assertEquals("ASLEEP", done.errorCode)
    }

    @Test fun `an expired execution is terminal but is not success`() = runBlocking {
        val f = Fake { respond(exec("EXPIRED"), HttpStatusCode.OK, jsonHeaders) }
        val e = client(f).execution("exec_1")
        assertTrue(e.terminal)
        assertEquals("EXPIRED", e.status)
    }

    @Test fun `charge limit sends the documented body and validates range`() = runBlocking {
        val f = Fake { req ->
            assertEquals("""{"data":{"attributes":{"percent":80}}}""", (req.body as OutgoingContent.ByteArrayContent).bytes().decodeToString())
            respond(exec("SUCCESS"), HttpStatusCode.OK, jsonHeaders)
        }
        client(f).command("v1", "u1", ScCommand.CHARGE_LIMIT, percent = 80)
        assertFailsWith<IllegalArgumentException> { client(f).command("v1", "u1", ScCommand.CHARGE_LIMIT, percent = 30) }
        Unit
    }

    @Test fun `errors are typed, including 429 retry-after and in-progress conflicts`() = runBlocking {
        var mode = 0
        val f = Fake {
            when (mode) {
                0 -> respond("""{"errors":[{"status":"429","type":"RATE_LIMIT","code":"VEHICLE","detail":"slow down"}]}""", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.ContentType to listOf("application/json"), "retry-after" to listOf("42")))
                1 -> respond("""{"errors":[{"status":"409","type":"VEHICLE_STATE","code":"OPERATION_IN_PROGRESS"}]}""", HttpStatusCode.Conflict, jsonHeaders)
                2 -> respond("""{"errors":[{"status":"501","type":"COMPATIBILITY","code":"VEHICLE_NOT_CAPABLE"}]}""", HttpStatusCode.NotImplemented, jsonHeaders)
                else -> respond("""{"errors":[{"status":"403","type":"PERMISSION","code":"INSUFFICIENT_PERMISSIONS"}]}""", HttpStatusCode.Forbidden, jsonHeaders)
            }
        }
        val c = client(f)
        val e0 = assertFailsWith<SmartcarError> { c.command("v1", "u1", ScCommand.UNLOCK) }
        assertEquals(SmartcarError.Kind.RATE_LIMITED, e0.kind); assertEquals(42L, e0.retryAfterSeconds)
        mode = 1
        assertEquals(SmartcarError.Kind.IN_PROGRESS, assertFailsWith<SmartcarError> { c.command("v1", "u1", ScCommand.UNLOCK) }.kind)
        mode = 2
        assertEquals(SmartcarError.Kind.NOT_CAPABLE, assertFailsWith<SmartcarError> { c.command("v1", "u1", ScCommand.CHARGE_START) }.kind)
        mode = 3
        assertEquals(SmartcarError.Kind.PERMISSION, assertFailsWith<SmartcarError> { c.signals("v1", "u1") }.kind)
        assertEquals(4, f.requests.size) // each request sent exactly once: no automatic retries
    }

    @Test fun `the app token is renewed before expiry and once after a 401`() = runBlocking {
        var now = 0L
        var reject = false
        val f = Fake { req ->
            if (reject && req.headers["Authorization"] == "Bearer tok2") { reject = false; respond("""{"errors":[{"status":"401","type":"AUTHENTICATION","code":"INVALID_TOKEN"}]}""", HttpStatusCode.Unauthorized, jsonHeaders) }
            else respond("""{"data":[],"links":{}}""", HttpStatusCode.OK, jsonHeaders)
        }
        val c = client(f) { now }
        c.connections(); assertEquals(1, f.tokenCalls)
        now = 3_600_000L - 30_000 // inside the 60 s renewal margin
        c.connections(); assertEquals(2, f.tokenCalls)
        reject = true
        c.connections(); assertEquals(3, f.tokenCalls)
    }

    @Test fun `a network failure is reported as NETWORK, not as a vehicle result`() = runBlocking {
        val f = Fake { throw java.io.IOException("down") }
        assertEquals(SmartcarError.Kind.NETWORK, assertFailsWith<SmartcarError> { client(f).connections() }.kind)
        Unit
    }

    @Test fun `webhook signatures and the VERIFY challenge follow the documented HMAC`() {
        val secret = "mgmt-token"
        val body = """{"eventId":"e1","eventType":"VEHICLE_STATE","data":{"user":{"id":"u1"},"vehicle":{"id":"v1"},"triggers":[{"code":"closure-islocked"}],"signals":[{"code":"closure-islocked","body":{"value":false}}]}}"""
        val sig = SmartcarWebhook.hmacHex(secret, body)
        assertTrue(SmartcarWebhook.signatureValid(secret, body, sig))
        assertFalse(SmartcarWebhook.signatureValid(secret, body + " ", sig))
        assertFalse(SmartcarWebhook.signatureValid(secret, body, null))
        val ev = SmartcarWebhook.parse(secret, body) as SmartcarWebhook.Event.VehicleState
        assertEquals("v1", ev.vehicleId); assertEquals(listOf("closure-islocked"), ev.triggers)
        assertEquals(false, ScSignals(ev.signals).bool("closure-islocked"))
        val verify = SmartcarWebhook.parse(secret, """{"eventType":"VERIFY","data":{"challenge":"abc"}}""") as SmartcarWebhook.Event.Verify
        assertEquals(SmartcarWebhook.hmacHex(secret, "abc"), verify.challengeResponse)
    }

    @Test fun `connect sessions are single use, owner bound and expire`() {
        var now = 0L
        val s = SmartcarConnectSessions(ttlMs = 1_000) { now }
        val a = s.create("alice")
        assertTrue(Regex("^[A-Za-z0-9._-]{1,100}$").matches(a.externalId))
        assertEquals(SmartcarConnectSessions.Failure.WRONG_OWNER, assertFailsWith<SmartcarConnectSessions.SessionException> { s.consume(a.state, "mallory") }.failure)
        assertEquals("alice", s.consume(a.state, "alice").owner)
        assertEquals(SmartcarConnectSessions.Failure.UNKNOWN_STATE, assertFailsWith<SmartcarConnectSessions.SessionException> { s.consume(a.state, "alice") }.failure)
        val b = s.create("alice"); now = 5_000
        assertEquals(SmartcarConnectSessions.Failure.EXPIRED, assertFailsWith<SmartcarConnectSessions.SessionException> { s.consume(b.state, "alice") }.failure)
    }
}
