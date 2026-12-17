package com.smartgarage.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.SmartGarageApp
import com.smartgarage.android.data.local.Record
import com.smartgarage.android.data.remote.BrandDto
import com.smartgarage.android.data.remote.BrandsResponse
import com.smartgarage.android.data.remote.CountryDto
import com.smartgarage.android.ui.components.OutlinedChip
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.Banner
import com.smartgarage.android.ui.components.EmptyNote
import com.smartgarage.android.ui.components.Field
import com.smartgarage.android.ui.components.PickerField
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.SecondaryButton
import com.smartgarage.android.ui.components.StatusResult
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.connect.ConnectResult
import com.smartgarage.android.ui.connect.rememberSmartcarConnect
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G
import kotlinx.coroutines.launch
import java.util.Locale

/** Last Connect outcome, shared between the authorize screen and the result screens. */
private object ConnectOutcome { var message by mutableStateOf("") ; var count by mutableStateOf(0) }

fun NavGraphBuilder.garageGraph(app: AppModel) {
    screen(Routes.GARAGE) { Garage(app) }
    screen("addvehicle") { AddVehicle(app) }
    screen("brand") { SelectBrand(app) }
    screen("country") { SelectCountry(app) }
    screen("compat") { Compatibility(app) }
    screen("authorize") { Authorize(app) }
    screen("connresult") {
        StatusResult(
            header = "Connection result", title = "Vehicle connected",
            body = "${ConnectOutcome.count} vehicle(s) linked. Your vehicle is ready to view.",
            icon = Icons.Filled.CheckCircle, iconTint = G.Green, onBack = { app.tab(Routes.GARAGE) },
            primary = "Go to My car", onPrimary = { DemoMode.on = false; app.tab(Routes.HOME) },
            secondary = "Back", onSecondary = { app.tab(Routes.GARAGE) },
        )
    }
    screen("connerror") {
        StatusResult(
            header = "Connection error", title = "Connection failed",
            body = ConnectOutcome.message.ifBlank { "Check your carmaker login and try again." },
            icon = Icons.Filled.ErrorOutline, iconTint = G.Red, onBack = { app.back() },
            primary = "Retry connection", onPrimary = { app.back() },
            secondary = "Back", onSecondary = { app.tab(Routes.GARAGE) },
        )
    }
    screen("addmanual") { AddManual(app) }
    screen("vehicledetails") { VehicleDetails(app) }
    screen("keys") { DigitalKeys(app) }
    screen("share") { ShareAccess(app) }
    screen("sharedaccess") { ManageShared(app) }
    screen("documents") { Documents(app) }
    screen("adddocument") { AddDocument(app) }
    screen("doc/{id}") { DocumentDetail(app, it.arguments?.getString("id").orEmpty()) }
}

@Composable
private fun Garage(app: AppModel) {
    val garage by app.garage.state.collectAsStateWithLifecycle()
    val local = rememberLocal(app)
    val primaryId = local.primaryVehicleId ?: garage.vehicles.firstOrNull()?.id
    AppScreen("Garage") {
        if (garage.loading) Subtle("Loading your vehicles…")
        garage.error?.let { Banner("Couldn't load vehicles", it, G.Red) }
        garage.vehicles.forEach { v ->
            val primary = v.id == primaryId
            RowCard(
                listOfNotNull(v.year?.toString(), v.make, v.model).joinToString(" ").ifBlank { v.displayName },
                listOfNotNull(if (v.mode.equals("simulated", true)) "Connected • Simulated" else "Connected", if (primary) "Primary" else null).joinToString(" • "),
                icon = if (primary) Icons.Filled.Star else null,
            ) {
                DemoMode.on = false
                app.local.run { setPrimaryVehicle(v.id) }
                app.go("vehicledetails")
            }
        }
        local.of("MANUAL_VEHICLE").forEach { m -> RowCard(m.title, "Manual • No remote controls", chevron = false) }
        RowCard("Add vehicle", "Connect or manage another vehicle", icon = Icons.Filled.Add) { app.go("addvehicle") }
        RowCard("Digital keys", "Manage access") { app.go("keys") }
        RowCard("Documents and insurance", "Vehicle records") { app.go("documents") }
        if (!garage.loading) SecondaryButton("Refresh", { app.garage.refresh() })
    }
}

@Composable
private fun AddVehicle(app: AppModel) {
    var choice by rememberSaveable { mutableStateOf("connect") }
    AppScreen("Add vehicle", onBack = { app.back() }, footer = {
        PrimaryButton("Continue", { app.go(if (choice == "connect") "brand" else "addmanual") })
    }) {
        RowCard("Connect a vehicle", "Use a supported provider (Smartcar)", trailing = if (choice == "connect") "Selected" else null) { choice = "connect" }
        RowCard("Add manually", "Manage records without remote controls", trailing = if (choice == "manual") "Selected" else null) { choice = "manual" }
    }
}

/**
 * The car being added, shared by the Add car screens: the user's country (or "other"), the market
 * whose brand list applies (US | CA | EUROPE), and the chosen brand (null + [notListed] = let
 * Smartcar Connect ask).
 */
private object AddCar {
    var countries by mutableStateOf<List<CountryDto>>(emptyList())
    var country by mutableStateOf<CountryDto?>(null)
    var otherCountry by mutableStateOf(false)
    var region by mutableStateOf("US")
    var brand by mutableStateOf<BrandDto?>(null)
    var notListed by mutableStateOf(false)

    fun pick(c: CountryDto) { country = c; otherCountry = false; if (region != c.region) { region = c.region; brand = null } }
    fun pickOther() { country = null; otherCountry = true }

    val regionName get() = when (region) { "CA" -> "Canada"; "EUROPE" -> "Europe"; else -> "United States" }
}

@Composable
private fun SelectBrand(app: AppModel) {
    var q by rememberSaveable { mutableStateOf("") }
    var brands by remember { mutableStateOf<BrandsResponse?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    // Countries once, defaulting to the phone's country when Smartcar supports it.
    LaunchedEffect(Unit) {
        if (AddCar.countries.isNotEmpty()) return@LaunchedEffect
        runCatching { app.accounts.countries() }.onSuccess { list ->
            AddCar.countries = list
            if (AddCar.country == null && !AddCar.otherCountry) {
                val cc = Locale.getDefault().country.uppercase()
                list.firstOrNull { it.code == cc }?.let(AddCar::pick) ?: if (cc.isNotBlank()) AddCar.pickOther() else Unit
            }
        }
    }
    LaunchedEffect(AddCar.region, reload) {
        brands = null; error = null
        runCatching { app.accounts.brands(AddCar.region) }.onSuccess { brands = it }.onFailure { error = it.message ?: "Couldn't load brands" }
    }
    AppScreen("Select brand", onBack = { app.back() }, footer = {
        PrimaryButton("Continue", { app.go("compat") }, enabled = AddCar.brand != null || AddCar.notListed)
    }) {
        PickerField("Your country", AddCar.country?.name ?: if (AddCar.otherCountry) "Other country" else "Choose your country") { app.go("country") }
        if (AddCar.otherCountry) {
            Banner(
                "Outside Smartcar's supported regions",
                "Smartcar officially supports the US, Canada and Europe. A car built for one of those markets may still connect. Where was your car originally sold?",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("US" to "United States", "CA" to "Canada", "EUROPE" to "Europe").forEach { (code, label) ->
                    OutlinedChip(label, AddCar.region == code) { if (AddCar.region != code) { AddCar.region = code; AddCar.brand = null } }
                }
            }
        }
        Field("Search brands", q, { q = it }, "Search by name")
        when {
            error != null -> {
                Banner("Couldn't load brands", error!!, G.Red)
                SecondaryButton("Try again", { reload++ })
            }
            brands == null -> Subtle("Loading brands supported in ${AddCar.regionName}…")
            else -> {
                Subtle("${brands!!.brands.size} brands supported by Smartcar in ${AddCar.regionName}")
                brands!!.brands.filter { it.name.contains(q.trim(), ignoreCase = true) }.forEach { b ->
                    val sel = AddCar.brand?.code == b.code
                    RowCard(b.name, brandSummary(b), trailing = if (sel) "Selected" else null) { AddCar.brand = b; AddCar.notListed = false }
                }
                RowCard("My brand isn't listed", "Pick it inside Smartcar Connect (it may not be supported)",
                    trailing = if (AddCar.notListed) "Selected" else null) { AddCar.brand = null; AddCar.notListed = true }
            }
        }
    }
}

private fun brandSummary(b: BrandDto): String = listOfNotNull(
    if (b.lockUnlock) "Lock/unlock" else null,
    if (b.charging) "EV charging" else null,
    "${b.modelCount} model${if (b.modelCount == 1) "" else "s"}",
).joinToString(" • ")

@Composable
private fun SelectCountry(app: AppModel) {
    var q by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (AddCar.countries.isEmpty()) runCatching { app.accounts.countries() }
            .onSuccess { AddCar.countries = it }.onFailure { error = it.message ?: "Couldn't load countries" }
    }
    AppScreen("Your country", onBack = { app.back() }) {
        Field("Search countries", q, { q = it }, "Search by name")
        error?.let { Banner("Couldn't load countries", it, G.Red) }
        AddCar.countries.filter { it.name.contains(q.trim(), ignoreCase = true) }.forEach { c ->
            RowCard(c.name, trailing = if (AddCar.country?.code == c.code) "Selected" else null) { AddCar.pick(c); app.back() }
        }
        RowCard("My country isn't listed", "e.g. Pakistan, UAE, India", trailing = if (AddCar.otherCountry) "Selected" else null) {
            AddCar.pickOther(); app.back()
        }
    }
}

@Composable
private fun Compatibility(app: AppModel) {
    val b = AddCar.brand
    AppScreen("Compatibility check", onBack = { app.back() }, footer = {
        PrimaryButton(if (b != null) "Continue to ${b.name} login" else "Continue to Smartcar", { app.go("authorize") })
    }) {
        if (b != null) {
            RowCard(b.name, "Supported by Smartcar in ${AddCar.regionName} • ${b.modelCount} model${if (b.modelCount == 1) "" else "s"}", chevron = false)
            RowCard("Lock and unlock", if (b.lockUnlock) "Supported on some models" else "Not offered for this brand",
                trailing = if (b.lockUnlock) "Yes" else "No", trailingColor = if (b.lockUnlock) G.Green else G.Muted)
            RowCard("EV charging", if (b.charging) "Start/stop charging on supported EVs" else "Not offered for this brand",
                trailing = if (b.charging) "Yes" else "No", trailingColor = if (b.charging) G.Green else G.Muted)
            RowCard("Status", "Battery or fuel, range, odometer and location where your car reports them", chevron = false)
        } else {
            RowCard("Brand not listed", "Smartcar Connect will show every brand it supports. Yours may not be one of them.", chevron = false)
        }
        if (AddCar.otherCountry) Banner("Outside Smartcar's regions", "Connecting may fail if your car wasn't built for the ${AddCar.regionName} market.")
        Subtle("Next you'll sign in with your carmaker's app account (the one you use in your brand's official app) and choose what to share. Your car needs an active connected-services plan.")
    }
}

@Composable
private fun Authorize(app: AppModel) {
    var busy by remember { mutableStateOf(false) }
    val connect = rememberSmartcarConnect { r ->
        busy = false
        when (r) {
            is ConnectResult.Connected -> {
                ConnectOutcome.count = r.vehicles.size
                app.garage.refresh()
                r.vehicles.firstOrNull()?.let { v -> app.local.run { setPrimaryVehicle(v.id) } }
                AddCar.brand = null; AddCar.notListed = false
                app.go("connresult")
            }
            is ConnectResult.Failed -> { ConnectOutcome.message = r.message; app.go("connerror") }
        }
    }
    val brand = AddCar.brand?.name ?: "your carmaker"
    AppScreen("Authorize vehicle", onBack = { app.back() }, footer = {
        PrimaryButton("Sign in with $brand", { busy = true; connect(AddCar.brand?.code, AddCar.country?.code) }, busy = busy)
    }) {
        RowCard("1. Sign in", "Smartcar Connect opens and asks for your $brand account", chevron = false)
        RowCard("2. Approve access", "Review what SmartGarage may read and control: lock/unlock, charging, location, battery/fuel, odometer, tires", chevron = false)
        RowCard("3. Done", "Your car is linked to your SmartGarage account automatically", chevron = false)
        Subtle("SmartGarage never sees your carmaker password. Smartcar access stays on the SmartGarage server, never on this phone.")
    }
}

@Composable
private fun AddManual(app: AppModel) {
    var name by rememberSaveable { mutableStateOf("") }
    AppScreen("Add manually", onBack = { app.back() }, footer = {
        PrimaryButton("Save vehicle", {
            app.local.run { addRecord(Record(kind = "MANUAL_VEHICLE", title = name.trim())) }
            app.tab(Routes.GARAGE)
        }, enabled = name.isNotBlank())
    }) {
        Subtle("Track documents, service and expenses for a car that isn't connected.")
        Field("Vehicle name", name, { name = it }, "e.g. 2019 Honda Civic")
    }
}

@Composable
private fun VehicleDetails(app: AppModel) {
    val car = rememberCar(app)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    val s = car.summary
    AppScreen("Vehicle details", onBack = { app.back() }) {
        RowCard("Vehicle", car.name, chevron = false)
        RowCard("Connection", car.connectionLabel, onClick = { app.vehicle.refresh() })
        RowCard("Model year", s?.year?.toString() ?: "—", chevron = false)
        car.state?.vin?.let { RowCard("VIN", it, chevron = false) }
        RowCard("Powertrain", s?.powertrainType ?: "—", chevron = false)
        RowCard("Primary vehicle", "Yes", chevron = false)
        if (s != null) RowCard("Manage connection", "Remove this vehicle and revoke Smartcar access", trailingColor = G.Red, trailing = "Remove") { confirm = true }
    }
    if (confirm && s != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Remove vehicle?") },
        text = { Text("SmartGarage will disconnect ${car.name} and revoke Smartcar's access to it.") },
        confirmButton = {
            TextButton({
                confirm = false
                scope.launch {
                    runCatching { (ctx.applicationContext as SmartGarageApp).container.repository.disconnect(s.id) }
                        .onSuccess { app.toast("Vehicle removed"); app.garage.refresh(); app.tab(Routes.GARAGE) }
                        .onFailure { app.toast(it.message ?: "Couldn't remove vehicle") }
                }
            }) { Text("Remove", color = G.Red) }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        containerColor = G.Surface,
    )
}

@Composable
private fun DigitalKeys(app: AppModel) {
    AppScreen("Digital keys", onBack = { app.back() }) {
        RowCard("Digital key access", "Subject to vehicle compatibility") { app.toast("Phone-as-key is set up in your carmaker's app, not through Smartcar") }
        RowCard("Share access", "Invite an authorized driver") { app.go("share") }
        RowCard("Manage shared access", "Review or revoke access") { app.go("sharedaccess") }
    }
}

@Composable
private fun ShareAccess(app: AppModel) {
    var email by rememberSaveable { mutableStateOf("") }
    var duration by rememberSaveable { mutableStateOf("Until revoked") }
    AppScreen("Share access", onBack = { app.back() }, footer = {
        PrimaryButton("Send invitation", {}, enabled = false)
        Subtle("Only share access with people you trust.")
    }) {
        Banner("Not available with Smartcar", "Driver sharing must be done in your carmaker's app. The other driver can then connect the car in SmartGarage with their own account.")
        Subtle("Invite a trusted driver")
        Field("Email address", email, { email = it }, "name@example.com", keyboard = KeyboardType.Email)
        PickerField("Access duration", duration) { duration = listOf("Until revoked", "24 hours", "7 days", "30 days").cycleAfter(duration) }
        PickerField("Permissions", "Select permitted commands") {}
    }
}

@Composable
private fun ManageShared(app: AppModel) {
    AppScreen("Manage shared access", onBack = { app.back() }, footer = {
        PrimaryButton("Invite driver", { app.go("share") })
    }) {
        RowCard("Shared access", "No active invitations", chevron = false)
        RowCard("Invite driver", "Grant supported access") { app.go("share") }
    }
}

private val DocTypes = listOf("Registration", "Insurance", "Inspection", "Warranty", "Other")

@Composable
private fun Documents(app: AppModel) {
    val docs = rememberLocal(app).of("DOCUMENT")
    AppScreen("Documents and insurance", onBack = { app.back() }, footer = {
        PrimaryButton("Add document", { app.go("adddocument") })
    }) {
        if (docs.isEmpty()) EmptyNote("No documents yet. Store registration, insurance and more. They stay on this phone.")
        docs.forEach { d -> RowCard(d.title, d.category + (d.amount?.let { "" } ?: "") + " • Expires ${friendlyDate(d.date)}") { app.go("doc/${d.id}") } }
    }
}

@Composable
private fun AddDocument(app: AppModel) {
    val ctx = LocalContext.current
    var type by rememberSaveable { mutableStateOf(DocTypes.first()) }
    var name by rememberSaveable { mutableStateOf("") }
    var expiry by rememberSaveable { mutableStateOf<Long?>(null) }
    var file by rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            file = uri.toString()
        }
    }
    AppScreen("Add document", onBack = { app.back() }, footer = {
        PrimaryButton("Save document", {
            app.local.run { addRecord(Record(kind = "DOCUMENT", title = name.trim(), category = type, date = expiry ?: System.currentTimeMillis(), notes = file.orEmpty())) }
            app.back()
        }, enabled = name.isNotBlank())
    }) {
        Subtle("Store a vehicle document")
        PickerField("Document type", type) { type = DocTypes.cycleAfter(type) }
        Field("Document name", name, { name = it }, "Enter name")
        DateField("Expiry date", expiry) { expiry = it }
        PickerField("Attachment", if (file != null) "File attached" else "Choose file") { pick.launch(arrayOf("application/pdf", "image/*")) }
    }
}

@Composable
private fun DocumentDetail(app: AppModel, id: String) {
    val d = rememberLocal(app).records.firstOrNull { it.id == id }
    val open = rememberOpener(app)
    AppScreen("Document details", onBack = { app.back() }, footer = {
        if (d != null) SecondaryButton("Delete document", { app.local.run { deleteRecord(id) }; app.back() })
    }) {
        if (d == null) { EmptyNote("Document not found"); return@AppScreen }
        RowCard("Name", d.title, chevron = false)
        RowCard("Document type", d.category, chevron = false)
        RowCard("Expiry date", friendlyDate(d.date), chevron = false)
        RowCard("Attachment", if (d.notes.isBlank()) "None" else "View stored file", onClick = if (d.notes.isBlank()) null else ({
            open(Intent(Intent.ACTION_VIEW, Uri.parse(d.notes)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }))
        Spacer(Modifier.height(4.dp))
    }
}
