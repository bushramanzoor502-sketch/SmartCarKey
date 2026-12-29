package com.smartgarage.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartgarage.android.data.local.LocalState
import com.smartgarage.android.data.local.Record
import com.smartgarage.android.data.remote.VehicleState
import com.smartgarage.android.data.remote.VehicleSummary
import com.smartgarage.android.ui.components.PickerField
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.vehicle.VehicleUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** "Explore demo": a clearly-labelled sample car; no command is ever sent while it is on. */
object DemoMode {
    var on by mutableStateOf(false)

    val vehicle = VehicleState(
        id = "demo", userId = "", make = "Demo", model = "SUV", year = 2024, powertrainType = "ICE",
        isLocked = true, fuelPercent = 78.0, rangeKm = 280.0, odometerKm = 18_420.0,
        latitude = 31.5204, longitude = 74.3587,
        capabilities = listOf("LOCK", "UNLOCK"),
    )
}

/** What the vehicle screens render: the demo car, or the primary connected vehicle. */
data class CarView(
    val summary: VehicleSummary?,
    val state: VehicleState?,
    val ui: VehicleUiState,
    val demo: Boolean,
    /** A car picked on this phone that isn't connected through Smartcar. */
    val manual: Record? = null,
) {
    val exists get() = demo || summary != null
    val hasCar get() = exists || manual != null
    val name: String get() = when {
        demo -> "Demo vehicle"
        summary == null && manual != null -> manual.title
        else -> listOfNotNull(summary?.year?.toString(), summary?.model ?: summary?.make).joinToString(" ").ifBlank { summary?.displayName ?: "My car" }
    }
    val connected get() = demo || (state != null && ui.error == null)
    val connectionLabel get() = when {
        demo -> "Demo • Simulated data"
        summary == null -> if (manual != null) "Not connected" else "No vehicle"
        ui.loading -> "Connecting…"
        ui.error != null -> "Disconnected"
        summary.mode.equals("simulated", true) -> "Connected • Simulated"
        else -> "Connected"
    }
    fun can(cap: String) = state?.capabilities?.contains(cap) == true
}

@Composable
fun rememberCar(app: AppModel): CarView {
    val garage by app.garage.state.collectAsStateWithLifecycle()
    val local by app.local.state.collectAsStateWithLifecycle()
    val ui by app.vehicle.ui.collectAsStateWithLifecycle()
    if (DemoMode.on) return CarView(null, DemoMode.vehicle, VehicleUiState(loading = false, state = DemoMode.vehicle), true)
    val manuals = local?.of("MANUAL_VEHICLE").orEmpty()
    val chosen = manuals.firstOrNull { it.id == local?.primaryVehicleId }
    if (chosen != null) return CarView(null, null, VehicleUiState(loading = false), false, chosen)
    val s = garage.vehicles.firstOrNull { it.id == local?.primaryVehicleId } ?: garage.vehicles.firstOrNull()
    if (s == null) return CarView(null, null, VehicleUiState(loading = false), false, manuals.firstOrNull())
    return CarView(s, ui.state?.takeIf { it.id == s.id }, ui, false)
}

/** Connecting needs a SmartGarage account, so signed-out users go to Sign in first. */
fun connectCar(app: AppModel) {
    if (app.accounts.account.value == null) { app.signInNeeded = true; app.go(Routes.SIGN_IN) } else app.go("brand")
}

@Composable
fun rememberLocal(app: AppModel): LocalState {
    val l by app.local.state.collectAsStateWithLifecycle()
    return l ?: LocalState()
}

fun distance(km: Double?, unit: String): String = when {
    km == null -> "—"
    unit == "mi" -> "${(km * 0.621371).roundToInt()} mi"
    else -> "${km.roundToInt()} km"
}

fun pct(v: Double?) = v?.let { "${it.roundToInt()}%" } ?: "—"

private val dayFmt = SimpleDateFormat("d MMM", Locale.getDefault())
private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())

fun friendlyDate(ms: Long): String {
    val c = Calendar.getInstance(); val d = Calendar.getInstance().apply { timeInMillis = ms }
    val sameDay = c.get(Calendar.YEAR) == d.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR)
    c.add(Calendar.DAY_OF_YEAR, -1)
    val yesterday = c.get(Calendar.YEAR) == d.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR)
    return when { sameDay -> "Today"; yesterday -> "Yesterday"; else -> dayFmt.format(Date(ms)) }
}

fun friendlyDateTime(ms: Long) = "${friendlyDate(ms)}, ${timeFmt.format(Date(ms))}"

fun updatedLabel(ms: Long?): String {
    if (ms == null) return "Not updated yet"
    val mins = ((System.currentTimeMillis() - ms) / 60_000).toInt()
    return when { mins < 1 -> "Updated just now"; mins < 60 -> "Updated $mins min ago"; else -> "Updated ${friendlyDateTime(ms)}" }
}

/** Date field showing "Today ›" etc., opening a Material date picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: Long?, placeholder: String = "Select date", onChange: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickerField(label, value?.let(::friendlyDate) ?: placeholder) { open = true }
    if (open) {
        val st = rememberDatePickerState(initialSelectedDateMillis = value ?: System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton({ st.selectedDateMillis?.let(onChange); open = false }) { Text("OK") } },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
        ) { DatePicker(st) }
    }
}

/** Opens an external intent, reporting when nothing can handle it. */
@Composable
fun rememberOpener(app: AppModel): (Intent) -> Unit {
    val ctx = LocalContext.current
    return { intent -> runCatching { ctx.startActivity(intent) }.onFailure { app.toast("No app available for this action") } }
}

fun geoIntent(lat: Double, lon: Double, label: String = "Vehicle") =
    Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})"))

fun searchNearbyIntent(query: String, lat: Double?, lon: Double?) =
    Intent(Intent.ACTION_VIEW, Uri.parse(if (lat != null && lon != null) "geo:$lat,$lon?q=${Uri.encode(query)}" else "geo:0,0?q=${Uri.encode(query)}"))

fun <T> List<T>.cycleAfter(current: T): T = this[(indexOf(current) + 1) % size]
