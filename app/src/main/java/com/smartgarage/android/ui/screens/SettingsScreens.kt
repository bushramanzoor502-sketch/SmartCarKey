package com.smartgarage.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.BuildConfig
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.Field
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.SecondaryButton
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.components.ToggleRow
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G

fun NavGraphBuilder.settingsGraph(app: AppModel) {
    screen(Routes.SETTINGS) { Settings(app) }
    screen("profile") { Profile(app) }
    screen("vehicleprefs") { VehiclePrefs(app) }
    screen("notifsettings") { NotificationSettings(app) }
    screen("security") { Security(app) }
    screen("premium") { Premium(app) }
    screen("help") { Help(app) }
    screen("roadside") { Roadside(app) }
    screen("backend") { Backend(app) }
}

@Composable
private fun Settings(app: AppModel) {
    val local = rememberLocal(app)
    val account by app.accounts.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    AppScreen("Settings") {
        RowCard("My profile", listOfNotNull(local.name.takeIf { it.isNotBlank() }, account).joinToString(" • ").ifBlank { "Account details" }) {
            app.go("profile")
        }
        RowCard("Vehicle preferences", "Units and default vehicle") { app.go("vehicleprefs") }
        RowCard("Notifications", "Manage alerts") { app.go("notifsettings") }
        RowCard("Security", "Account and remote actions") { app.go("security") }
        RowCard("Premium", "Plan details") { app.go("premium") }
        RowCard("Help & support", "Get assistance") { app.go("help") }
        RowCard("Backend connection", "SmartGarage server address") { app.go("backend") }
        if (account != null) SecondaryButton("Sign out", { scope.launch { app.accounts.logOut() } })
        Subtle("SmartGarage ${BuildConfig.VERSION_NAME} • Powered by Smartcar")
    }
}

@Composable
private fun Profile(app: AppModel) {
    val local = rememberLocal(app)
    val account by app.accounts.account.collectAsStateWithLifecycle()
    var name by rememberSaveable(local.name) { mutableStateOf(local.name) }
    AppScreen("Profile", onBack = { app.back() }, footer = {
        PrimaryButton("Save changes", { app.local.run { updateProfile(name, account.orEmpty()) }; app.toast("Profile saved"); app.back() },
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
                    submit({ app.accounts.changePassword(current, pw) }) { current = ""; pw = ""; changing = false; app.toast("Password updated") }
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

@Composable
private fun Premium(app: AppModel) {
    AppScreen("Premium and subscription", onBack = { app.back() }) {
        RowCard("Premium features", "Every SmartGarage feature is free", trailing = "Free", trailingColor = G.Green)
        RowCard("Connected services", "Your carmaker may need an active connected-services plan for remote commands", chevron = false)
        RowCard("Manage subscription", "Nothing to manage", chevron = false)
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

@Composable
private fun Backend(app: AppModel) {
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(settings?.backendUrl) { if (url.isBlank()) url = settings?.backendUrl.orEmpty() }
    AppScreen("Backend connection", onBack = { app.back() }, footer = {
        PrimaryButton("Save", { app.settings.setBackendUrl(url); app.garage.refresh(); app.toast("Backend updated"); app.back() },
            enabled = url.startsWith("http"))
        SecondaryButton("Reset to default", { url = BuildConfig.BACKEND_BASE_URL })
    }) {
        Subtle("The SmartGarage server that holds your Smartcar connection.")
        Field("Server URL", url, { url = it }, "https://…", keyboard = KeyboardType.Uri)
        Subtle("USB-connected phone: use http://localhost:8080 with adb reverse. Emulator: http://10.0.2.2:8080.")
    }
}
