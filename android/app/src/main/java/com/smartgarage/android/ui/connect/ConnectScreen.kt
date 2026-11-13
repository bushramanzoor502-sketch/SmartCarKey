package com.smartgarage.android.ui.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartgarage.android.BuildConfig
import com.smartgarage.android.ui.components.SectionCard
import com.smartcar.sdk.Mode
import com.smartcar.sdk.SmartcarAuth
import com.smartcar.sdk.SmartcarCallback
import com.smartcar.sdk.SmartcarResponse

private val CONNECT_SCOPES = arrayOf(
    "read_vehicle_info", "read_vin", "read_odometer", "read_location",
    "read_battery", "read_charge", "read_fuel", "read_tires", "read_security",
    "control_security", "control_charge",
)

@Composable
fun ConnectScreen(
    onConnected: () -> Unit,
    onMessage: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clientId = BuildConfig.SMARTCAR_CLIENT_ID
    val configured = clientId.isNotBlank()

    var lastResult by remember { mutableStateOf<String?>(null) }

    // Built once; the SDK captures its own OAuth redirect internally and invokes this callback.
    val smartcarAuth = remember(clientId) {
        if (!configured) null else SmartcarAuth(
            clientId,
            BuildConfig.SMARTCAR_REDIRECT_URI,
            CONNECT_SCOPES,
            if (BuildConfig.SMARTCAR_MODE == "simulated") Mode.SIMULATED else Mode.LIVE,
            object : SmartcarCallback {
                override fun handleResponse(smartcarResponse: SmartcarResponse?) {
                    val err = smartcarResponse?.error
                    if (err != null) {
                        val msg = "Connect failed: ${smartcarResponse.errorDescription ?: err}"
                        lastResult = msg
                        onMessage(msg)
                    } else if (smartcarResponse == null) {
                        val msg = "Connect was cancelled"
                        lastResult = msg
                        onMessage(msg)
                    } else {
                        lastResult = "Vehicle connected. Pull to refresh your garage."
                        onMessage("Vehicle connected successfully")
                        onConnected()
                    }
                }
            },
        )
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp, end = 16.dp,
                top = contentPadding.calculateTopPadding() + 16.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard {
            Icon(Icons.Filled.AddCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(12.dp))
            Text("Add a vehicle", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (BuildConfig.SMARTCAR_MODE == "simulated") {
                    "Connect a Smartcar Simulator vehicle through Smartcar Connect. " +
                        "Once connected, it appears in your garage and you can control it."
                } else {
                    "Connect your real car through Smartcar Connect: sign in with your carmaker account " +
                        "(the same one as the brand's own app) and allow \"Lock or unlock\". The car needs an active " +
                        "connected-services plan. Once connected, it appears in your garage with a LIVE tag."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(16.dp))
            if (configured) {
                Button(
                    onClick = { smartcarAuth?.launchAuthFlow(context) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.AddCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Launch Smartcar Connect")
                }
            } else {
                InfoRow(
                    "To enable in-app Connect, add SMARTCAR_CLIENT_ID (and optionally " +
                        "SMARTCAR_REDIRECT_URI) to android/local.properties and rebuild. " +
                        "Simulated vehicles from your dashboard are already connected and visible in the garage.",
                )
            }
        }

        if (lastResult != null) {
            SectionCard {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text(lastResult!!, style = MaterialTheme.typography.bodyMedium)
            }
        }

        SectionCard {
            Text("How connections work", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "SmartGarage uses an application-level token on the backend, which can read and " +
                    "command every vehicle connected to your Smartcar app. A vehicle becomes " +
                    "connected when its owner authorizes it through Connect — you can only ever " +
                    "reach vehicles that have been authorized to your application.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
private fun InfoRow(text: String) {
    Column {
        Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
    }
}
