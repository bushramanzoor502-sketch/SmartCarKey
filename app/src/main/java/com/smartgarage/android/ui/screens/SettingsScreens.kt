package com.smartgarage.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.BuildConfig
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.Field
import com.smartgarage.android.ui.components.GroupCard
import com.smartgarage.android.ui.components.GroupLabel
import com.smartgarage.android.ui.components.GroupRow
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.SecondaryButton
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.components.ToggleRow
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G
import kotlinx.coroutines.launch

fun NavGraphBuilder.settingsGraph(app: AppModel) {
    screen(Routes.SETTINGS) { Settings(app) }
    screen("profile") { Profile(app) }
    screen("vehicleprefs") { VehiclePrefs(app) }
    screen("notifsettings") { NotificationSettings(app) }
    screen("security") { Security(app) }
    screen("help") { Help(app) }
    screen("roadside") { Roadside(app) }
    screen("backend") { Backend(app) }
}

@Composable
private fun Settings(app: AppModel) {
    val local = rememberLocal(app)
    val account by app.accounts.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val car = rememberCar(app)
    AppScreen("Profile", onBack = { app.back() }) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(G.Surface).border(1.dp, G.Line, RoundedCornerShape(20.dp))
                .clickable { app.go(if (account == null) Routes.SIGN_IN else "profile") }.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(G.Amber.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Person, null, tint = G.Amber, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(if (account == null) "Sign up or log in" else local.name.ifBlank { "My account" }, style = MaterialTheme.typography.titleMedium, color = G.Text)
                Subtle(account ?: "To connect your car and keep it on your account")
            }
        }
        GroupLabel("Preferences")
        GroupCard(listOf(
            GroupRow("Default car", if (car.hasCar) car.name else "None", Icons.Outlined.DirectionsCar) { app.go(Routes.GARAGE) },
            GroupRow("Units", "${local.distanceUnit} / ${local.tempUnit}", Icons.Outlined.Straighten) { app.go("vehicleprefs") },
            GroupRow("Notifications", "", Icons.Outlined.Notifications) { app.go("notifsettings") },
            GroupRow("Permissions", when (val n = rememberMissingPermissions()) { 0 -> "All on"; else -> "$n off" }, Icons.Outlined.VerifiedUser) { app.go("permissions") },
            GroupRow("Security", "", Icons.Outlined.Lock) { app.go("security") },
        ))
        GroupLabel("About")
        GroupCard(listOf(
            GroupRow("Help & support", "", Icons.AutoMirrored.Outlined.HelpOutline) { app.go("help") },
            GroupRow("Backend connection", "", Icons.Outlined.Cloud) { app.go("backend") },
        ))
        if (account != null) SecondaryButton("Sign out", { scope.launch { app.accounts.logOut() } })
        Subtle("SmartGarage ${BuildConfig.VERSION_NAME} • Powered by Smartcar", Modifier.fillMaxWidth(), align = TextAlign.Center)
    }
}

@Composable
private fun Profile(app: AppModel) {
    val local = rememberLocal(app)
    val account by app.accounts.account.collectAsStateWithLifecycle()
    var name by rememberSaveable(local.name) { mutableStateOf(local.name) }
    AppScreen("Profile", onBack = { app.back() }, footer = {
        PrimaryButton("Save changes", { app.local.run { updateProfile(name, account.orEmpty()) }; app.toast("Profile saved", good = true); app.back() },
            enabled = name.isNotBlank())
    }) {
        Subtle("Manage your account")
        Field("Full name", name, { name = it }, "Your name")
        RowCard("Email address", account ?: "Not signed in", chevron = false)
        Subtle("Your sign-in email. Your name is kept on this phone only.")
    }
}

@Composable
private fun VehiclePrefs(app: AppModel) {
    val local = rememberLocal(app)
    val garage by app.garage.state.collectAsStateWithLifecycle()
    val primary = garage.vehicles.firstOrNull { it.id == local.primaryVehicleId } ?: garage.vehicles.firstOrNull()
    AppScreen("Vehicle preferences", onBack = { app.back() }) {
        RowCard("Distance units", if (local.distanceUnit == "km") "Kilometers" else "Miles", trailing = local.distanceUnit) {
            app.local.run { setDistanceUnit(if (local.distanceUnit == "km") "mi" else "km") }
        }
        RowCard("Temperature units", if (local.tempUnit == "°C") "Celsius" else "Fahrenheit", trailing = local.tempUnit) {
            app.local.run { setTempUnit(if (local.tempUnit == "°C") "°F" else "°C") }
        }
        RowCard("Default vehicle", primary?.displayName ?: "None connected") {
            val v = garage.vehicles
            if (v.size > 1 && primary != null) app.local.run { setPrimaryVehicle(v.cycleAfter(primary).id) }
        }
    }
}

@Composable
private fun NotificationSettings(app: AppModel) {
    val l = rememberLocal(app)
    AppScreen("Notification settings", onBack = { app.back() }) {
        ToggleRow("Vehicle alerts", "Security and status", l.vehicleAlerts) { v -> app.local.run { setVehicleAlerts(v) } }
        ToggleRow("Maintenance reminders", "Service notifications", l.maintenanceReminders) { v -> app.local.run { setMaintenanceReminders(v) } }
        ToggleRow("App updates", "Product announcements", l.appUpdates) { v -> app.local.run { setAppUpdates(v) } }
    }
}

@Composable
private fun Security(app: AppModel) {
    val l = rememberLocal(app)
    val scope = rememberCoroutineScope()
    var changing by rememberSaveable { mutableStateOf(false) }
    var current by rememberSaveable { mutableStateOf("") }
    var pw by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var deletePw by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit(call: suspend () -> Unit, done: () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true; error = null
            try { call(); done() } catch (e: Exception) { error = e.message ?: "Something went wrong. Try again." }
            busy = false
        }
    }
    AppScreen("Security settings", onBack = { app.back() }) {
        ToggleRow("Remote command confirmation", "Confirm before lock and charging commands (unlock is always confirmed)", l.confirmCommands) { v ->
            app.local.run { setConfirmCommands(v) }
        }
        RowCard("Change password", "Signs you out on your other devices") { changing = !changing; deleting = false; error = null }
        AnimatedVisibility(changing) {
            Column {
                Field("Current password", current, { current = it }, "Your current password", password = true)
                Field("New password", pw, { pw = it }, "At least 8 characters", password = true)
                PrimaryButton("Update password", {
                    submit({ app.accounts.changePassword(current, pw) }) { current = ""; pw = ""; changing = false; app.toast("Password updated", good = true) }
                }, enabled = current.isNotBlank() && pw.length >= 8, busy = busy)
            }
        }
        RowCard("Delete account", "Removes your account and revokes Smartcar access to your cars", trailing = "Delete", trailingColor = G.Red) {
            deleting = !deleting; changing = false; error = null
        }
        AnimatedVisibility(deleting) {
            Column {
                Subtle("This can't be undone. Your cars are disconnected from SmartGarage and Smartcar, and your account data is deleted from the server.", color = G.Red)
                Field("Password", deletePw, { deletePw = it }, "Enter your password to confirm", password = true)
                PrimaryButton("Delete my account", {
                    submit({ app.accounts.deleteAccount(deletePw) }) { app.local.run { resetAccount() } }
                }, enabled = deletePw.isNotBlank(), busy = busy)
            }
        }
        error?.let { Subtle(it, color = G.Red) }
    }
}

private val Faq = listOf(
    "Why is a control unavailable?" to "Smartcar only offers lock/unlock and EV charging commands. Other controls stay disabled instead of pretending.",
    "Why does a command say \"not confirmed\"?" to "The car accepted the command but didn't report its new state yet. Check Vehicle status before retrying.",
    "Where is my data stored?" to "Smartcar tokens stay on the SmartGarage backend. Your profile, documents and expenses stay on this phone.",
)

@Composable
private fun Help(app: AppModel) {
    var openFaq by rememberSaveable { mutableStateOf(false) }
    val open = rememberOpener(app)
    AppScreen("Help and support", onBack = { app.back() }) {
        RowCard("Frequently asked questions", "Find answers") { openFaq = !openFaq }
        AnimatedVisibility(openFaq) {
            Column { Faq.forEach { (q, a) -> RowCard(q, a, chevron = false) } }
        }
        RowCard("Contact support", "Smartcar help center") { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://smartcar.com/support"))) }
        RowCard("Roadside assistance", "Explore options") { app.go("roadside") }
    }
}

@Composable
private fun Roadside(app: AppModel) {
    val s = rememberCar(app).state
    val open = rememberOpener(app)
    AppScreen("Roadside assistance", onBack = { app.back() }) {
        RowCard("Roadside assistance", "Contact your vehicle provider") { open(Intent(Intent.ACTION_DIAL)) }
        RowCard("Share location", if (s?.hasLocation == true) "Send your last reported position" else "Location not reported",
            enabled = s?.hasLocation == true) {
            val link = "https://maps.google.com/?q=${s?.latitude},${s?.longitude}"
            open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "My car is here: $link"), "Share location"))
        }
        RowCard("Emergency help", "Use local emergency services when needed") { open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) }
    }
}

/** http(s) with a host name, e.g. https://example.com. */
private fun validAddress(url: String) = runCatching { java.net.URI(url.trim()) }.getOrNull()?.let { it.scheme in listOf("http", "https") && !it.host.isNullOrBlank() } == true

@Composable
private fun Backend(app: AppModel) {
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(settings?.backendUrl) { if (url.isBlank()) url = settings?.backendUrl.orEmpty() }
    AppScreen("Backend connection", onBack = { app.back() }, footer = {
        PrimaryButton("Save", { app.settings.setBackendUrl(url) { if (app.accounts.account.value != null) app.garage.refresh() }; app.toast("Backend updated", good = true); app.back() },
            enabled = validAddress(url))
        SecondaryButton("Reset to default", { url = BuildConfig.BACKEND_BASE_URL })
    }) {
        Subtle("The SmartGarage server that holds your Smartcar connection.")
        Field("Server URL", url, { url = it }, "https://…", keyboard = KeyboardType.Uri)
        Subtle("USB-connected phone: use http://localhost:8080 with adb reverse. Emulator: http://10.0.2.2:8080.")
    }
}
