package com.smartgarage.smartcar

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory

/**
 * Obtains and caches the Smartcar APPLICATION access token (client_credentials grant).
 *
 *   POST https://iam.smartcar.com/oauth2/token
 *   Content-Type: application/x-www-form-urlencoded
 *   grant_type=client_credentials&client_id=...&client_secret=...
 *
 * There is no refresh token; a new token is requested when the cached one nears expiry.
 */
class TokenManager(
    private val http: HttpClient,
    private val clientId: String,
    private val clientSecret: String,
    private val tokenUrl: String = "https://iam.smartcar.com/oauth2/token",
) {
    private val log = LoggerFactory.getLogger(TokenManager::class.java)
    private val mutex = Mutex()

    @Volatile private var cachedToken: String? = null
    @Volatile private var expiresAtMs: Long = 0L

    /** Returns a valid bearer token, refreshing if missing or within 60s of expiry. */
    suspend fun accessToken(): String {
        val now = System.currentTimeMillis()
        cachedToken?.let { if (now < expiresAtMs - 60_000) return it }
        return mutex.withLock {
            val again = System.currentTimeMillis()
            cachedToken?.let { if (again < expiresAtMs - 60_000) return it }
            fetchToken()
        }
    }

    private suspend fun fetchToken(): String {
        val response: HttpResponse = http.submitForm(
            url = tokenUrl,
            formParameters = Parameters.build {
                append("grant_type", "client_credentials")
                append("client_id", clientId)
                append("client_secret", clientSecret)
            },
        )
        if (!response.status.isSuccess()) {
            val detail = runCatching { response.bodyAsText() }.getOrDefault("")
            if (response.status == HttpStatusCode.Unauthorized) {
                throw SmartcarException(401, "invalid_client", "Smartcar rejected the credentials. Check SMARTCAR_CLIENT_ID / SMARTCAR_CLIENT_SECRET.")
            }
            throw SmartcarException(response.status.value, "token_error", "Token request failed: $detail")
        }
        val token = response.body<TokenResponse>()
        cachedToken = token.accessToken
        expiresAtMs = System.currentTimeMillis() + token.expiresIn * 1000
        log.info("Fetched new Smartcar application token (expires in {}s)", token.expiresIn)
        return token.accessToken
    }
}
