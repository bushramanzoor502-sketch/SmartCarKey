package com.smartgarage.android.ui.screens

import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Window
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.R
import com.smartgarage.android.data.local.Record
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.Art
import com.smartgarage.android.ui.components.Banner
import com.smartgarage.android.ui.components.CarHero
import com.smartgarage.android.ui.components.CarTopView
import com.smartgarage.android.ui.components.Card
import com.smartgarage.android.ui.components.ControlTile
import com.smartgarage.android.ui.components.EmptyNote
import com.smartgarage.android.ui.components.GroupLabel
import com.smartgarage.android.ui.components.MetricBar
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.SecondaryButton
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

/** Title with the profile avatar on the right, used by the Vehicle and Trips tabs. */
@Composable
fun ProfileAvatar(app: AppModel) {
    Box(
        Modifier.padding(end = 8.dp).size(44.dp).clip(CircleShape).background(G.Raised).border(1.dp, G.Line, CircleShape)
            .clickable { app.go(Routes.SETTINGS) },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.Person, "Profile", tint = G.Amber) }
}

/** Hero card: "DEFAULT", car name on the left, artwork on the right, [action] at the bottom. */
@Composable
private fun VehicleCard(name: String, detail: String, default: Boolean, onClick: (() -> Unit)? = null, action: @Composable () -> Unit = {}) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier.fillMaxWidth().height(200.dp).clip(shape).background(G.Bg).border(1.dp, G.Line, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Art(R.drawable.art_all_set, Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.66f).fillMaxHeight().padding(end = 4.dp))
        Column(Modifier.fillMaxHeight().padding(horizontal = 18.dp, vertical = 16.dp)) {
            if (default) Text("DEFAULT", style = MaterialTheme.typography.labelSmall, color = G.Amber)
            Text(name, Modifier.fillMaxWidth(0.5f), style = MaterialTheme.typography.titleLarge, color = G.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Subtle(detail)
            Spacer(Modifier.weight(1f))
            action()
        }
    }
}

@Composable
fun PillButton(text: String, onClick: () -> Unit) {
    Box(Modifier.clip(CircleShape).background(G.Amber).clickable(onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = G.OnAmber)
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

/** Vehicle page: hero card, lock state, fuel/battery, lock/unlock, location, tires and details. */
@Composable
private fun VehicleStatusScreen(app: AppModel) {
    val car = rememberCar(app)
    val local = rememberLocal(app)
    val opener = rememberOpener(app)
    val s = car.state
    val busy = car.ui.commandInProgress
    LaunchedEffect(Unit) { if (car.summary != null) app.vehicle.refresh() }
    AppScreen(if (car.demo) "Demo vehicle" else "My car", onBack = { app.back() }, action = {
        if (car.summary != null) Box(Modifier.size(44.dp).clip(CircleShape).clickable { app.vehicle.refresh() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Refresh, "Refresh", tint = G.Text)
        }
    }, footer = if (car.exists) null else ({
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(G.Raised).border(1.dp, G.Amber.copy(alpha = 0.4f), RoundedCornerShape(24.dp)).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Not connected yet", style = MaterialTheme.typography.titleMedium, color = G.Text)
                Subtle("Connect your car for live status and remote control")
            }
            Spacer(Modifier.width(12.dp))
            PillButton("Connect") { connectCar(app) }
        }
    })) {
        VehicleCard(car.name, car.summary?.year?.toString() ?: car.manual?.category.orEmpty(), default = !car.demo) {
            Text(car.connectionLabel, style = MaterialTheme.typography.labelLarge, color = if (car.connected && car.exists) G.Green else G.Muted)
        }
        if (car.summary != null) car.ui.error?.let { Banner("Couldn't update", it, G.Red) }
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (s?.isLocked == false) Icons.Outlined.LockOpen else Icons.Outlined.Lock, null, tint = G.Amber, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(when (s?.isLocked) { true -> "Doors are locked"; false -> "Doors are unlocked"; null -> "Lock state not available" },
                    style = MaterialTheme.typography.titleMedium, color = G.Text)
            }
            if (car.exists) Subtle(if (car.demo) "Sample data" else if (car.ui.refreshing) "Refreshing…" else updatedLabel(car.ui.updatedAt))
        }
        val ev = s?.batteryPercent != null
        val level = s?.batteryPercent ?: s?.fuelPercent
        Card(padding = 18.dp) {
            MetricBar(((level ?: 0.0) / 100).toFloat())
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (ev) Icons.Filled.BatteryChargingFull else Icons.Filled.LocalGasStation, null, tint = G.Amber, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (ev) "Battery level" else "Fuel level", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = G.Text)
                Text("${pct(level)}  /  ${distance(s?.rangeKm, local.distanceUnit)}", style = MaterialTheme.typography.titleMedium, color = G.Text)
            }
        }
        fun command(action: String) = if (car.exists) requestCommand(app, action, local.confirmCommands) else connectCar(app)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(G.Surface).border(1.dp, G.Line, RoundedCornerShape(20.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LockHalf(Icons.Outlined.Lock, "Lock", !car.exists || car.can("LOCK"), busy == "lock", Modifier.weight(1f)) { command("lock") }
            Box(Modifier.width(1.dp).height(56.dp).background(G.Line))
            LockHalf(Icons.Outlined.LockOpen, "Unlock", !car.exists || car.can("UNLOCK"), busy == "unlock", Modifier.weight(1f)) { command("unlock") }
        }
        val located = s?.hasLocation == true
        // The car's own position when it reports one, otherwise where it was last parked.
        val spot = local.parking(car.id).firstOrNull()
        val at = if (located) com.google.android.gms.maps.model.LatLng(s!!.latitude!!, s.longitude!!) else spot?.at
        StillMap(Modifier.height(190.dp), pins = listOfNotNull(at), pinIcon = if (located) Icons.Filled.DirectionsCar else Icons.Filled.LocalParking)
        if (!located && spot != null) RowCard("Parked", listOf(spot.notes, friendlyDateTime(spot.date)).filter { it.isNotBlank() }.joinToString(" • ")) { app.go("parking") }
        RowCard("Last reported location", if (located) com.smartgarage.android.util.Formatters.coordinates(s?.latitude, s?.longitude) else "Shown when your car shares it",
            onClick = if (located) ({ opener(geoIntent(s!!.latitude!!, s.longitude!!, car.name)) }) else null)
        GroupLabel("Tire pressure")
        val tires = s?.tires.orEmpty()
        if (tires.isEmpty()) RowCard("Tires", "Not reported", chevron = false)
        tires.forEach { RowCard(it.position, trailing = com.smartgarage.android.util.Formatters.pressure(it.pressureKpa)) }
        GroupLabel("Details")
        val openClosures = s?.openClosures.orEmpty()
        RowCard("Doors and windows", when { s == null -> "Not reported"; openClosures.isEmpty() -> "No alerts"; else -> "Open: ${openClosures.joinToString()}" },
            icon = if (s == null) null else if (openClosures.isEmpty()) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber, chevron = false)
        RowCard("Odometer", trailing = distance(s?.odometerKm, local.distanceUnit))
        RowCard("All controls", "Climate, windows, charging and more") { app.go("remote") }
        if (car.summary != null) RowCard("Manage connection", "Details, VIN and removal") { app.go("vehicledetails") }
        car.manual?.let { m ->
            if (!car.exists) RowCard("Remove car", "Its documents and records stay on this phone", trailing = "Remove", trailingColor = G.Red) {
                app.local.run { deleteRecord(m.id) }; app.back()
            }
        }
    }
}

@Composable
private fun LockHalf(icon: ImageVector, label: String, enabled: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clickable(enabled = enabled && !busy, onClick = onClick).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = G.Amber, strokeWidth = 2.dp)
        else Icon(icon, null, tint = if (enabled) G.Amber else G.Faint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (enabled) G.Text else G.Faint)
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
        } else if (ui.commandInProgress == null && o == null) app.nav.popBackStack()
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
