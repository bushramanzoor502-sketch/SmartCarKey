package com.smartgarage.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.data.local.Record
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.Banner
import com.smartgarage.android.ui.components.Card
import com.smartgarage.android.ui.components.CarHero
import com.smartgarage.android.ui.components.CarTopView
import com.smartgarage.android.ui.components.ControlTile
import com.smartgarage.android.ui.components.EmptyNote
import com.smartgarage.android.ui.components.MetricBar
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.QuickControl
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.SecondaryButton
import com.smartgarage.android.ui.components.SectionTitle
import com.smartgarage.android.ui.components.StatusResult
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.components.VehicleHeader
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G
import com.smartgarage.android.ui.vehicle.CommandOutcome

fun NavGraphBuilder.homeGraph(app: AppModel) {
    screen(Routes.HOME) { Home(app) }
    screen("remote") { RemoteControls(app) }
    screen("status") { VehicleStatusScreen(app) }
    screen("climate") { Climate(app) }
    screen("windows") { Windows(app) }
    screen("notifications") { Notifications(app) }
    screen("confirm/{action}") { ConfirmCommand(app, it.arguments?.getString("action") ?: "lock") }
    screen("sending") { Sending(app) }
    screen("cmdresult") { CommandResultScreen(app) }
}

private fun verb(tag: String) = when (tag) {
    "lock" -> "Lock"; "unlock" -> "Unlock"; "charge-start" -> "Start charging"; "charge-stop" -> "Stop charging"; else -> "Command"
}

/** Lock always respects the confirmation preference; unlock is always confirmed. */
fun requestCommand(app: AppModel, action: String, confirm: Boolean) {
    if (action == "unlock" || confirm) app.go("confirm/$action") else sendCommand(app, action)
}

fun sendCommand(app: AppModel, action: String) {
    if (DemoMode.on) { app.toast("Demo vehicle: nothing was sent"); return }
    when (action) {
        "lock" -> app.vehicle.lock()
        "unlock" -> app.vehicle.unlock()
        "charge-start" -> app.vehicle.startCharge()
        "charge-stop" -> app.vehicle.stopCharge()
        else -> return
    }
    app.go("sending")
}

@Composable
private fun Home(app: AppModel) {
    val car = rememberCar(app)
    val local = rememberLocal(app)
    val garage by app.garage.state.collectAsStateWithLifecycle()
    val bell: @Composable () -> Unit = {
        Box(Modifier.size(40.dp).clip(CircleShape).clickable { app.go("notifications") }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Notifications, "Notifications", tint = G.Text)
            if (local.of("EVENT").isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(7.dp).clip(CircleShape).background(G.Amber))
        }
    }
    when {
        !car.exists && garage.loading -> AppScreen("My car", action = bell) {
            Box(Modifier.fillMaxWidth().padding(top = 160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = G.Amber) }
        }
        !car.exists -> EmptyCar(app, "Add your first vehicle",
            if (garage.error != null) "Couldn't reach SmartGarage: ${garage.error}" else "Connect a supported vehicle to get started.",
            "Add vehicle", { app.go("addvehicle") }, "Explore demo", { DemoMode.on = true }, bell)
        !car.demo && car.ui.error != null && car.state == null -> EmptyCar(app, "Vehicle disconnected",
            "Last reported data unavailable • Commands unavailable\n${car.ui.error}",
            "Reconnect", { app.garage.refresh(); app.vehicle.refresh() }, "View vehicle details", { app.go("vehicledetails") }, bell)
        else -> HomeContent(app, car, local.confirmCommands, local.distanceUnit, bell)
    }
}

@Composable
private fun EmptyCar(
    app: AppModel, title: String, body: String, primary: String, onPrimary: () -> Unit,
    secondary: String, onSecondary: () -> Unit, action: @Composable () -> Unit,
) {
    AppScreen("My car", action = action, footer = {
        PrimaryButton(primary, onPrimary); SecondaryButton(secondary, onSecondary)
    }) {
        Spacer(Modifier.height(36.dp))
        CarHero(height = 190.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, color = G.Text, textAlign = TextAlign.Center)
        Subtle(body, Modifier.fillMaxWidth(), align = TextAlign.Center)
    }
}

@Composable
private fun HomeContent(app: AppModel, car: CarView, confirm: Boolean, unit: String, bell: @Composable () -> Unit) {
    val s = car.state
    val busy = car.ui.commandInProgress
    AppScreen("My car", action = bell) {
        if (car.demo) Banner("Demo vehicle", "Simulated data • No real commands are sent.")
        if (car.demo) SecondaryButton("Exit demo", { DemoMode.on = false })
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).clickable { app.tab(Routes.GARAGE) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.DirectionsCar, null, tint = G.Muted, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(car.name, style = MaterialTheme.typography.titleLarge, color = G.Text)
                    Icon(Icons.Filled.KeyboardArrowDown, null, tint = G.Text)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (car.connected) G.Green else G.Muted))
                    Spacer(Modifier.width(5.dp))
                    Text(car.connectionLabel, style = MaterialTheme.typography.bodySmall, color = if (car.connected) G.Green else G.Muted)
                    Text("  •  ${if (car.demo) "Sample" else updatedLabel(car.ui.updatedAt)}", style = MaterialTheme.typography.bodySmall, color = G.Muted)
                }
            }
        }
        SectionTitle("Quick controls", "View all") { app.go("remote") }

        Row(Modifier.fillMaxWidth().height(250.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
                QuickControl(Icons.Filled.Lock, "Lock", active = s?.isLocked == true, enabled = car.can("LOCK"), busy = busy == "lock") {
                    requestCommand(app, "lock", confirm)
                }
                QuickControl(Icons.Filled.LockOpen, "Unlock", active = s?.isLocked == false, enabled = car.can("UNLOCK"), busy = busy == "unlock") {
                    requestCommand(app, "unlock", confirm)
                }
            }
            CarTopView(Modifier.weight(1.1f).height(240.dp), glow = true)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
                QuickControl(Icons.Filled.PowerSettingsNew, "Start", active = false, enabled = false) {}
                QuickControl(Icons.Filled.AcUnit, "Climate", active = false, enabled = true) { app.go("climate") }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(if (s?.isLocked == false) Icons.Filled.LockOpen else Icons.Filled.Lock, null, tint = G.Amber, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                when (s?.isLocked) { true -> "Locked"; false -> "Unlocked"; null -> "Lock state not reported" } +
                    (s?.isCharging?.let { if (it) "  •  Charging" else "" } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = G.Text,
            )
        }

        Card(padding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Straighten, null, tint = G.Amber, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Subtle("Range")
                    Text(distance(s?.rangeKm, unit), style = MaterialTheme.typography.headlineSmall, color = G.Text)
                }
                Box(Modifier.width(1.dp).height(40.dp).background(G.Line))
                Spacer(Modifier.width(14.dp))
                val ev = s?.batteryPercent != null
                Icon(if (ev) Icons.Filled.BatteryChargingFull else Icons.Filled.LocalGasStation, null, tint = G.Amber, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Subtle(if (ev) "Battery" else "Fuel")
                    val v = s?.batteryPercent ?: s?.fuelPercent
                    Text(pct(v), style = MaterialTheme.typography.headlineSmall, color = G.Text)
                    Spacer(Modifier.height(4.dp))
                    MetricBar(((v ?: 0.0) / 100).toFloat())
                }
            }
        }

        val open = s?.openClosures.orEmpty()
        val unavailable = s?.unavailable.orEmpty()
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(G.Surface).clickable { app.go("status") }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background((if (open.isEmpty()) G.Green else G.Amber).copy(0.18f)), contentAlignment = Alignment.Center) {
                Icon(if (open.isEmpty()) Icons.Filled.Check else Icons.Filled.WarningAmber, null,
                    tint = if (open.isEmpty()) G.Green else G.Amber, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Vehicle status", style = MaterialTheme.typography.titleMedium, color = G.Text)
                Text(if (open.isEmpty()) "No alerts" else "Open: ${open.joinToString()}",
                    style = MaterialTheme.typography.bodySmall, color = if (open.isEmpty()) G.Green else G.Amber)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = G.Text)
        }
        // A count, not raw Smartcar signal codes: carmakers share different data, and a simulator shares none until a state is published.
        if (unavailable.isNotEmpty() && !car.demo) Subtle(
            if (car.summary?.mode.equals("simulated", true) && s?.batteryPercent == null && s?.isLocked == null)
                "This simulated car isn't reporting data yet. Publish a vehicle state in the Smartcar Dashboard, then refresh."
            else "${unavailable.size} data point${if (unavailable.size == 1) "" else "s"} aren't reported by this car. Carmakers share different data.",
        )
    }
}

@Composable
private fun CarTitle(car: CarView) = VehicleHeader(car.name, car.connectionLabel, car.connected)

@Composable
private fun RemoteControls(app: AppModel) {
    val car = rememberCar(app)
    val local = rememberLocal(app)
    val s = car.state
    val busy = car.ui.commandInProgress
    AppScreen("Remote controls", onBack = { app.back() }) {
        CarTitle(car)
        CarHero(height = 150.dp)
        Grid(
            listOf<@Composable (Modifier) -> Unit>(
                { m -> ControlTile(Icons.Filled.Lock, "Lock", m, active = s?.isLocked == true, enabled = car.can("LOCK"), busy = busy == "lock") { requestCommand(app, "lock", local.confirmCommands) } },
                { m -> ControlTile(Icons.Filled.LockOpen, "Unlock", m, active = s?.isLocked == false, enabled = car.can("UNLOCK"), busy = busy == "unlock") { requestCommand(app, "unlock", local.confirmCommands) } },
                { m -> ControlTile(Icons.Filled.PowerSettingsNew, "Start engine", m, enabled = false) {} },
                { m -> ControlTile(Icons.Filled.AcUnit, "Climate", m) { app.go("climate") } },
                { m -> ControlTile(Icons.Filled.Campaign, "Horn", m, enabled = false) {} },
                { m -> ControlTile(Icons.Filled.FlashlightOn, "Flash lights", m, enabled = false) {} },
                { m -> ControlTile(Icons.Filled.ViewWeek, "Trunk", m, enabled = false) {} },
                { m -> ControlTile(Icons.Filled.Window, "Windows", m) { app.go("windows") } },
            ) + if (car.can("CHARGE_START") || car.can("CHARGE_STOP")) listOf<@Composable (Modifier) -> Unit>(
                { m -> ControlTile(Icons.Filled.EvStation, "Start charging", m, active = s?.isCharging == true, enabled = car.can("CHARGE_START"), busy = busy == "charge-start") { requestCommand(app, "charge-start", local.confirmCommands) } },
                { m -> ControlTile(Icons.Filled.Remove, "Stop charging", m, enabled = car.can("CHARGE_STOP"), busy = busy == "charge-stop") { requestCommand(app, "charge-stop", local.confirmCommands) } },
            ) else emptyList<@Composable (Modifier) -> Unit>(),
        )
        Subtle("Only commands your vehicle and Smartcar support are enabled. Every command waits for the car to confirm.")
    }
}

@Composable
private fun Grid(items: List<@Composable (Modifier) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun VehicleStatusScreen(app: AppModel) {
    val car = rememberCar(app)
    val local = rememberLocal(app)
    val s = car.state
    LaunchedEffect(Unit) { if (!car.demo) app.vehicle.refresh() }
    AppScreen("Vehicle status", onBack = { app.back() }) {
        CarTitle(car)
        CarHero(height = 150.dp)
        RowCard("Security", when (s?.isLocked) { true -> "Locked"; false -> "Unlocked"; null -> "Not reported" }, onClick = { app.go("remote") })
        if (s?.batteryPercent != null) RowCard("Battery level", s.chargeStatus?.let { com.smartgarage.android.util.Formatters.titleCase(it) }, trailing = pct(s.batteryPercent))
        if (s?.fuelPercent != null || s?.batteryPercent == null) RowCard("Fuel level", trailing = pct(s?.fuelPercent))
        RowCard("Estimated range", trailing = distance(s?.rangeKm, local.distanceUnit))
        RowCard("Odometer", trailing = distance(s?.odometerKm, local.distanceUnit))
        val open = s?.openClosures.orEmpty()
        RowCard("Vehicle health", if (open.isEmpty()) "No alerts" else "Open: ${open.joinToString()}",
            icon = if (open.isEmpty()) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber)
        s?.tires?.takeIf { it.isNotEmpty() }?.let { tires ->
            tires.forEach { RowCard("Tire • ${it.position}", trailing = com.smartgarage.android.util.Formatters.pressure(it.pressureKpa)) }
        }
        RowCard("Last updated", if (car.demo) "Sample data" else updatedLabel(car.ui.updatedAt).removePrefix("Updated "),
            onClick = { if (!car.demo) app.vehicle.refresh() })
        if (car.ui.refreshing) Subtle("Refreshing…")
    }
}

@Composable
private fun Climate(app: AppModel) {
    val car = rememberCar(app)
    val local = rememberLocal(app)
    var temp by remember { mutableIntStateOf(22) }
    val f = local.tempUnit == "°F"
    AppScreen("Climate control", onBack = { app.back() }, footer = {
        PrimaryButton("Turn on climate", {}, enabled = false)
    }) {
        CarTitle(car)
        Banner("Not supported on this vehicle", "Smartcar doesn't offer remote climate commands. Settings below are previews only.")
        Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundStep(Icons.Filled.Remove) { if (temp > 16) temp-- }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedContent(temp, label = "t") { t ->
                    Text(if (f) "${(t * 9 / 5) + 32}°F" else "$t°C", style = MaterialTheme.typography.displayLarge, color = G.Text)
                }
                Subtle("Cabin temperature")
            }
            RoundStep(Icons.Filled.Add) { if (temp < 30) temp++ }
        }
        RowCard("Climate mode", "Auto / A/C", enabled = false)
        RowCard("Fan speed", "3 of 5", enabled = false)
        RowCard("Air circulation", "Auto", enabled = false)
    }
}

@Composable
private fun RoundStep(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Box(Modifier.size(46.dp).clip(CircleShape).background(G.Surface).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = G.Amber)
    }
}

@Composable
private fun Windows(app: AppModel) {
    val car = rememberCar(app)
    val w = car.state?.windows.orEmpty()
    fun label(pos: String): String {
        val m = w.firstOrNull { it.position.contains(pos, ignoreCase = true) } ?: return "Unavailable"
        return when (m.isOpen) { true -> "Open"; false -> "Closed"; null -> "Unknown" }
    }
    AppScreen("Window controls", onBack = { app.back() }, footer = {
        SecondaryButton("Close all windows", {}, enabled = false)
    }) {
        CarTitle(car)
        Banner("Not supported on this vehicle", "Remote window control isn't offered by Smartcar. Window status is shown when the car reports it.")
        Row(Modifier.fillMaxWidth().height(330.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.SpaceAround) {
                WindowChip("Front left", label("front left")); Spacer(Modifier.height(80.dp)); WindowChip("Rear left", label("rear left"))
            }
            CarTopView(Modifier.weight(1.2f).height(300.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.SpaceAround) {
                WindowChip("Front right", label("front right")); Spacer(Modifier.height(80.dp)); WindowChip("Rear right", label("rear right"))
            }
        }
    }
}

@Composable
private fun WindowChip(title: String, value: String) {
    Column(
        Modifier.fillMaxWidth().padding(4.dp).clip(RoundedCornerShape(10.dp)).background(G.Surface).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = G.Text)
        Text(value, style = MaterialTheme.typography.labelSmall, color = if (value == "Open") G.Amber else G.Muted)
    }
}

@Composable
private fun Notifications(app: AppModel) {
    val local = rememberLocal(app)
    val events = local.of("EVENT")
    AppScreen("Notifications", onBack = { app.back() }) {
        if (events.isEmpty()) EmptyNote("No notifications yet. Command results and vehicle alerts appear here.")
        events.take(50).forEach { e -> RowCard(e.title, friendlyDateTime(e.date) + if (e.notes.isNotBlank()) " • ${e.notes}" else "", chevron = false) }
        val due = local.of("SERVICE").filter { it.category == "Next service" && it.date > System.currentTimeMillis() }
        due.forEach { RowCard("Service reminder", "${it.title} • ${friendlyDate(it.date)}", onClick = { app.go("maintenance") }) }
    }
}

@Composable
private fun ConfirmCommand(app: AppModel, action: String) {
    val isUnlock = action == "unlock"
    StatusResult(
        header = "Confirm ${verb(action).lowercase()}",
        title = "${verb(action)} vehicle?",
        body = if (isUnlock) "Confirm before unlocking your vehicle. Only unlock when you're near the car."
        else "The command is sent to your vehicle and confirmed when it reports back.",
        icon = if (isUnlock) Icons.Filled.LockOpen else if (action == "lock") Icons.Filled.Lock else Icons.Filled.EvStation,
        onBack = { app.back() },
        primary = "Confirm ${verb(action).lowercase()}",
        onPrimary = { app.back(); sendCommand(app, action) },
        secondary = "Cancel", onSecondary = { app.back() },
    )
}

@Composable
private fun Sending(app: AppModel) {
    val ui by app.vehicle.ui.collectAsStateWithLifecycle()
    LaunchedEffect(ui.commandInProgress, ui.outcome) {
        val o = ui.outcome
        if (ui.commandInProgress == null && o != null) {
            val title = when (o.kind) {
                CommandOutcome.Kind.SUCCESS -> "Vehicle ${if (o.tag == "lock") "locked" else if (o.tag == "unlock") "unlocked" else verb(o.tag).lowercase()}"
                CommandOutcome.Kind.PENDING -> "${verb(o.tag)} sent — not confirmed yet"
                CommandOutcome.Kind.FAILED -> "${verb(o.tag)} failed"
            }
            app.local.run { addRecord(Record(kind = "EVENT", title = title, notes = o.message.take(80))) }
            app.nav.navigate("cmdresult") { popUpTo("sending") { inclusive = true } }
        } else if (ui.commandInProgress == null && o == null) app.back()
    }
    StatusResult(
        header = "Command sending", title = "Sending command", body = "Waiting for vehicle confirmation.",
        icon = Icons.Filled.MoreHoriz, onBack = null, primary = "Please wait", onPrimary = {}, busy = true,
        secondary = "Hide", onSecondary = { app.back() },
    )
}

@Composable
private fun CommandResultScreen(app: AppModel) {
    val ui by app.vehicle.ui.collectAsStateWithLifecycle()
    val o = ui.outcome ?: return
    val ok = o.kind == CommandOutcome.Kind.SUCCESS
    val pending = o.kind == CommandOutcome.Kind.PENDING
    StatusResult(
        header = if (ok) "Command success" else if (pending) "Command pending" else "Command failed",
        title = if (ok) "Command successful" else if (pending) "Not confirmed yet" else "Command failed",
        body = if (ok) "Your vehicle confirmed the command." else if (pending)
            "The command was accepted but the vehicle hasn't confirmed it. Check the vehicle status before trying again."
        else "The vehicle did not confirm the command.\n${o.message}",
        icon = if (ok) Icons.Filled.CheckCircle else if (pending) Icons.Filled.Sensors else Icons.Filled.ErrorOutline,
        iconTint = if (ok) G.Green else if (pending) G.Amber else G.Red,
        onBack = { app.vehicle.clearOutcome(); app.back() },
        primary = if (ok) "Done" else if (pending) "Check status" else "Try again",
        onPrimary = {
            app.vehicle.clearOutcome()
            when {
                ok -> app.back()
                pending -> { app.back(); app.go("status") }
                else -> { app.back(); requestCommand(app, o.tag, true) }
            }
        },
        secondary = "Back", onSecondary = { app.vehicle.clearOutcome(); app.back() },
    )
}
