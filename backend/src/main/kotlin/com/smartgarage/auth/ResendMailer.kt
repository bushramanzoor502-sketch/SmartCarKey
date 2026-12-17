package com.smartgarage.auth

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add

/** Sends email through Resend's HTTP API (https://resend.com). Enabled by RESEND_API_KEY + EMAIL_FROM. */
class ResendMailer(private val apiKey: String, private val from: String, private val http: HttpClient = HttpClient(CIO)) : Mailer {
    override suspend fun send(to: String, subject: String, text: String) {
        val body = buildJsonObject {
            put("from", from)
            putJsonArray("to") { add(to) }
            put("subject", subject)
            put("text", text)
        }
        val r = http.post("https://api.resend.com/emails") {
            bearerAuth(apiKey)
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        check(r.status.isSuccess()) { "Resend returned ${r.status.value}" }
    }
}
