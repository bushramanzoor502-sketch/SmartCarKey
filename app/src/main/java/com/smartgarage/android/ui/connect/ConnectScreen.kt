package com.smartgarage.android.ui.connect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.smartcar.sdk.Mode
import com.smartcar.sdk.SmartcarAuth
import com.smartcar.sdk.SmartcarCallback
import com.smartcar.sdk.SmartcarResponse
import com.smartgarage.android.SmartGarageApp
import com.smartgarage.android.data.remote.VehicleSummary
import kotlinx.coroutines.launch

/** Outcome of a Smartcar Connect run. */
sealed interface ConnectResult {
    data class Connected(val vehicles: List<VehicleSummary>) : ConnectResult
    data class Failed(val message: String) : ConnectResult
}

/**
 * Smartcar Connect (Vehicle API v3, response_type=none): the backend issues a single-use state
 * and externalId, the official SDK runs Connect, and the backend then asks Smartcar itself which
 * vehicles were connected for that externalId. The SDK captures its own redirect internally.
 *
 * The launcher takes an optional brand code (Connect opens straight on that brand's login) and a
 * Smartcar-supported ISO country (Connect's `country:XX` flag). [onResult] receives the outcome.
 */
@Composable
fun rememberSmartcarConnect(onResult: (ConnectResult) -> Unit): (make: String?, country: String?) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { (context.applicationContext as SmartGarageApp).container.repository }

    return { make, country ->
        scope.launch {
            val session = try {
                repository.connectSession(make, country)
            } catch (e: Exception) {
                onResult(ConnectResult.Failed(e.message ?: "Could not start Smartcar Connect")); return@launch
            }
            fun finish(error: String?, description: String?) = scope.launch {
                val result = try {
                    val linked = repository.completeConnect(session.state, error, description)
                    if (linked.isEmpty()) ConnectResult.Failed(description ?: error ?: "No vehicle was connected")
                    else ConnectResult.Connected(linked)
                } catch (e: Exception) {
                    ConnectResult.Failed(e.message ?: "Connect failed")
                }
                onResult(result)
            }
            val auth = SmartcarAuth(
                session.clientId, session.redirectUri, session.scopes.toTypedArray(),
                if (session.mode == "simulated") Mode.SIMULATED else Mode.LIVE, "none",
                object : SmartcarCallback {
                    override fun handleResponse(smartcarResponse: SmartcarResponse?) {
                        when {
                            smartcarResponse == null -> finish("user_cancelled", null)
                            smartcarResponse.error != null -> finish(smartcarResponse.error, smartcarResponse.errorDescription)
                            smartcarResponse.state != null && smartcarResponse.state != session.state -> finish("state_mismatch", null)
                            else -> finish(null, null)
                        }
                    }
                },
            )
            val url = auth.authUrlBuilder().setState(session.state).setExternalId(session.externalId)
            session.make?.let { url.setMakeBypass(it) }
            session.country?.let { url.setFlags(arrayOf("country:$it")) }
            auth.launchAuthFlow(context, url.build())
        }
    }
}
