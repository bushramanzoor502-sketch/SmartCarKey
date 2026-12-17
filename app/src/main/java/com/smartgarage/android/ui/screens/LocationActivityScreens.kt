package com.smartgarage.android.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.data.local.LocalState
import com.smartgarage.android.data.local.Record
import com.smartgarage.android.data.remote.VehicleState
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.BarChart
import com.smartgarage.android.ui.components.Card
import com.smartgarage.android.ui.components.EmptyNote
import com.smartgarage.android.ui.components.Field
import com.smartgarage.android.ui.components.MapGrid
import com.smartgarage.android.ui.components.PickerField
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G
import com.smartgarage.android.util.Formatters
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

// ---------------- Location ----------------

fun NavGraphBuilder.locationGraph(app: AppModel) {
    screen(Routes.LOCATION) { VehicleLocation(app) }
    screen("parking") { SavedParking(app) }
    screen("nearby") { Nearby(app) }
}

@Composable
private fun VehicleLocation(app: AppModel) {
    val car = rememberCar(app)
    val s = car.state
    val open = rememberOpener(app)
    AppScreen("Vehicle location") {
        MapGrid(pin = s?.hasLocation == true, label = if (s?.hasLocation == true) null else "Location not reported")
        RowCard(
            "Last reported location",
            if (s?.hasLocation == true) "${Formatters.coordinates(s.latitude, s.longitude)} • ${if (car.demo) "Sample" else updatedLabel(car.ui.updatedAt).removePrefix("Updated ")}"
            else if (car.exists) "Not reported by this vehicle" else "No vehicle connected",
            onClick = if (s?.hasLocation == true) ({ open(geoIntent(s.latitude!!, s.longitude!!, car.name)) }) else null,
        )
        RowCard("Saved parking", "Save or view parking") { app.go("parking") }
        RowCard("Nearby services", "Explore service types") { app.go("nearby") }
    }
}

@Composable
private fun SavedParking(app: AppModel) {
    val car = rememberCar(app)
    val spots = rememberLocal(app).of("PARKING")
    val open = rememberOpener(app)
    val s = car.state
    AppScreen("Saved parking", onBack = { app.back() }, footer = {
        PrimaryButton("Save current location", {
            app.local.run { addRecord(Record(kind = "PARKING", title = car.name, lat = s?.latitude, lon = s?.longitude)) }
            app.toast("Parking location saved")
        }, enabled = s?.hasLocation == true)
    }) {
        MapGrid(pin = spots.isNotEmpty() || s?.hasLocation == true)
        if (spots.isEmpty()) RowCard("Saved parking", "No saved parking location", chevron = false)
        spots.forEach { p ->
            RowCard(p.title, "${friendlyDateTime(p.date)} • ${Formatters.coordinates(p.lat, p.lon)}") {
                if (p.lat != null && p.lon != null) open(geoIntent(p.lat, p.lon, "Parking"))
            }
        }
        if (s?.hasLocation != true) Subtle("Saving needs a vehicle that reports its location.")
    }
}

@Composable
private fun Nearby(app: AppModel) {
    val s = rememberCar(app).state
    val open = rememberOpener(app)
    AppScreen("Nearby services", onBack = { app.back() }) {
        MapGrid(pin = s?.hasLocation == true)
        listOf(
            Triple("Fuel stations", "Illustrative nearby services", "fuel station"),
            Triple("EV charging", "Charging points near your car", "ev charging station"),
            Triple("Repair shops", "Search nearby", "car repair"),
            Triple("Parking", "Search nearby", "parking"),
        ).forEach { (t, sub, q) -> RowCard(t, sub) { open(searchNearbyIntent(q, s?.latitude, s?.longitude)) } }
    }
}

// ---------------- Activity ----------------

/** Store at most one odometer reading per day; trips/distance are derived from these. */
fun logOdometer(app: AppModel, state: VehicleState?, local: LocalState?) {
    val km = state?.odometerKm ?: return
    if (local == null || state.id == "demo") return
    val last = local.of("ODO").firstOrNull { it.category == state.id }
    val today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
    val lastDay = last?.let { Calendar.getInstance().apply { timeInMillis = it.date }.get(Calendar.DAY_OF_YEAR) }
    if (last == null || (lastDay != today && (km - (last.odometerKm ?: 0.0)) >= 0.5)) {
        app.local.run { addRecord(Record(kind = "ODO", title = "Odometer", category = state.id, odometerKm = km)) }
    }
}

private data class Trip(val from: Long, val to: Long, val km: Double)

private fun trips(local: LocalState, vehicleId: String?): List<Trip> {
    val odo = local.of("ODO").filter { vehicleId == null || it.category == vehicleId }.sortedBy { it.date }
    return odo.zipWithNext { a, b -> Trip(a.date, b.date, (b.odometerKm ?: 0.0) - (a.odometerKm ?: 0.0)) }
        .filter { it.km > 0 }.reversed()
}

private fun monthStart(): Long = Calendar.getInstance().apply {
    set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
}.timeInMillis

private fun money(v: Double) = String.format(Locale.getDefault(), "%,.2f", v)

fun NavGraphBuilder.activityGraph(app: AppModel) {
    screen(Routes.ACTIVITY) { ActivityOverview(app) }
    screen("trips") { TripHistory(app) }
    screen("trip/{i}") { TripDetail(app, it.arguments?.getString("i")?.toIntOrNull() ?: 0) }
    screen("maintenance") { Maintenance(app) }
    screen("servicehistory") { ServiceHistory(app) }
    screen("addservice") { AddService(app) }
    screen("expenses") { Expenses(app) }
    screen("addexpense") { AddExpense(app) }
}

@Composable
private fun DistanceCard(t: List<Trip>, unit: String) {
    val month = t.filter { it.to >= monthStart() }.sumOf { it.km }
    Card {
        Subtle("This month")
        Text(distance(month, unit), style = MaterialTheme.typography.headlineMedium, color = G.Text)
        Spacer(Modifier.height(12.dp))
        val bars = t.take(7).reversed().map { it.km.toFloat() }
        if (bars.isEmpty()) Subtle("Distance appears after the car reports its odometer on two different days.")
        else BarChart(bars)
    }
}

@Composable
private fun ActivityOverview(app: AppModel) {
    val local = rememberLocal(app)
    val car = rememberCar(app)
    val t = trips(local, car.summary?.id)
    AppScreen("Activity overview") {
        DistanceCard(t, local.distanceUnit)
        RowCard("Trip history", "${t.size} recorded ${if (t.size == 1) "day" else "days"} of driving") { app.go("trips") }
        RowCard("Maintenance", "Service reminders") { app.go("maintenance") }
        RowCard("Expenses", "Track vehicle spending") { app.go("expenses") }
    }
}

@Composable
private fun TripHistory(app: AppModel) {
    val local = rememberLocal(app)
    val t = trips(local, rememberCar(app).summary?.id)
    AppScreen("Trip history", onBack = { app.back() }) {
        DistanceCard(t, local.distanceUnit)
        if (t.isEmpty()) EmptyNote("Smartcar doesn't provide trip logs. SmartGarage builds daily driving from odometer readings.")
        t.forEachIndexed { i, trip ->
            RowCard("Driving • ${friendlyDate(trip.to)}", "Since ${friendlyDateTime(trip.from)}", trailing = distance(trip.km, local.distanceUnit)) { app.go("trip/$i") }
        }
    }
}

@Composable
private fun TripDetail(app: AppModel, i: Int) {
    val local = rememberLocal(app)
    val trip = trips(local, rememberCar(app).summary?.id).getOrNull(i)
    AppScreen("Trip details", onBack = { app.back() }) {
        MapGrid(route = true, label = "Illustrative route")
        if (trip == null) { EmptyNote("Trip not found"); return@AppScreen }
        RowCard("Driving • ${friendlyDate(trip.to)}", "${friendlyDateTime(trip.from)} → ${friendlyDateTime(trip.to)}", chevron = false)
        RowCard("Distance", trailing = distance(trip.km, local.distanceUnit))
        val hours = (trip.to - trip.from) / 3_600_000.0
        RowCard("Period", trailing = if (hours < 48) "${hours.roundToInt()} h" else "${(hours / 24).roundToInt()} days")
    }
}

@Composable
private fun Maintenance(app: AppModel) {
    val local = rememberLocal(app)
    val next = local.of("SERVICE").filter { it.category == "Next service" && it.date >= System.currentTimeMillis() }.minByOrNull { it.date }
    val last = { c: String -> local.of("SERVICE").firstOrNull { it.category == c }?.let { "Last: ${friendlyDate(it.date)}" } ?: "Set reminder" }
    AppScreen("Maintenance", onBack = { app.back() }, footer = {
        PrimaryButton("Add service record", { app.go("addservice") })
    }) {
        RowCard("Next service", next?.let { "${it.title} • ${friendlyDate(it.date)}" } ?: "Review schedule") { app.go("addservice") }
        RowCard("Oil change", last("Oil change")) { app.go("addservice") }
        RowCard("Tire maintenance", last("Tire rotation")) { app.go("addservice") }
        RowCard("Service history", "View records") { app.go("servicehistory") }
    }
}

@Composable
private fun ServiceHistory(app: AppModel) {
    val local = rememberLocal(app)
    val list = local.of("SERVICE")
    AppScreen("Service history", onBack = { app.back() }, footer = {
        PrimaryButton("Add record", { app.go("addservice") })
    }) {
        if (list.isEmpty()) EmptyNote("No service records yet.")
        list.forEach { r ->
            RowCard(r.category, listOfNotNull(friendlyDate(r.date), r.odometerKm?.let { distance(it, local.distanceUnit) }).joinToString(" • "),
                trailing = r.amount?.let { money(it) })
        }
    }
}

private val ServiceTypes = listOf("Oil change", "Tire rotation", "Brake service", "Battery", "Inspection", "Next service", "Other")

@Composable
private fun AddService(app: AppModel) {
    var type by rememberSaveable { mutableStateOf(ServiceTypes.first()) }
    var date by rememberSaveable { mutableStateOf<Long?>(System.currentTimeMillis()) }
    var odo by rememberSaveable { mutableStateOf("") }
    var cost by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    AppScreen("Add service record", onBack = { app.back() }, footer = {
        PrimaryButton("Save record", {
            val amount = cost.toDoubleOrNull()
            app.local.run {
                addRecord(Record(kind = "SERVICE", title = type, category = type, date = date ?: System.currentTimeMillis(),
                    odometerKm = odo.toDoubleOrNull(), amount = amount, notes = notes))
                if (amount != null && amount > 0) addRecord(Record(kind = "EXPENSE", title = type, category = "Maintenance", amount = amount, date = date ?: System.currentTimeMillis()))
            }
            app.back()
        })
    }) {
        Subtle("Log completed maintenance, or choose \"Next service\" to set a reminder.")
        PickerField("Service type", type) { type = ServiceTypes.cycleAfter(type) }
        DateField("Date", date) { date = it }
        Field("Odometer", odo, { odo = it.filter { c -> c.isDigit() || c == '.' } }, "Enter distance", keyboard = KeyboardType.Decimal)
        Field("Cost", cost, { cost = it.filter { c -> c.isDigit() || c == '.' } }, "0.00", keyboard = KeyboardType.Decimal)
        Field("Notes", notes, { notes = it }, "Optional", singleLine = false)
    }
}

@Composable
private fun Expenses(app: AppModel) {
    val list = rememberLocal(app).of("EXPENSE")
    val month = list.filter { it.date >= monthStart() }
    fun sum(c: String) = list.filter { it.category == c }.sumOf { it.amount ?: 0.0 }
    AppScreen("Expenses", onBack = { app.back() }, footer = {
        PrimaryButton("Add expense", { app.go("addexpense") })
    }) {
        Card {
            Subtle("This month")
            Text(money(month.sumOf { it.amount ?: 0.0 }), style = MaterialTheme.typography.headlineMedium, color = G.Text)
            Spacer(Modifier.height(12.dp))
            // Last 7 months, oldest first.
            val bars = (6 downTo 0).map { back ->
                val c = Calendar.getInstance().apply { add(Calendar.MONTH, -back) }
                list.filter { e -> Calendar.getInstance().apply { timeInMillis = e.date }.let { it.get(Calendar.MONTH) == c.get(Calendar.MONTH) && it.get(Calendar.YEAR) == c.get(Calendar.YEAR) } }
                    .sumOf { it.amount ?: 0.0 }.toFloat()
            }
            BarChart(bars)
        }
        RowCard("Fuel", "Record expense", trailing = money(sum("Fuel"))) { app.go("addexpense") }
        RowCard("Maintenance", "Service expense", trailing = money(sum("Maintenance"))) { app.go("addexpense") }
        RowCard("Other", "Vehicle spending", trailing = money(list.filter { it.category != "Fuel" && it.category != "Maintenance" }.sumOf { it.amount ?: 0.0 })) { app.go("addexpense") }
        if (list.isNotEmpty()) Subtle("Recent")
        list.take(10).forEach { e -> RowCard(e.title, "${e.category} • ${friendlyDate(e.date)}", trailing = money(e.amount ?: 0.0), chevron = false) }
    }
}

private val ExpenseTypes = listOf("Fuel", "Charging", "Maintenance", "Insurance", "Parking", "Tolls", "Other")

@Composable
private fun AddExpense(app: AppModel) {
    var cat by rememberSaveable { mutableStateOf(ExpenseTypes.first()) }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf<Long?>(System.currentTimeMillis()) }
    var notes by rememberSaveable { mutableStateOf("") }
    AppScreen("Add expense", onBack = { app.back() }, footer = {
        PrimaryButton("Save expense", {
            app.local.run { addRecord(Record(kind = "EXPENSE", title = notes.ifBlank { cat }, category = cat, amount = amount.toDouble(), date = date ?: System.currentTimeMillis())) }
            app.back()
        }, enabled = (amount.toDoubleOrNull() ?: 0.0) > 0)
    }) {
        Subtle("Record vehicle spending")
        PickerField("Category", cat) { cat = ExpenseTypes.cycleAfter(cat) }
        Field("Amount", amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, "0.00", keyboard = KeyboardType.Decimal)
        DateField("Date", date) { date = it }
        Field("Notes", notes, { notes = it }, "Optional")
    }
}
