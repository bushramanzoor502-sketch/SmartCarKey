@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.smartgarage.android.ui.vehicle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TireRepair
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartgarage.android.data.remote.VehicleState
import com.smartgarage.android.ui.components.BatteryRing
import com.smartgarage.android.ui.components.LoadingState
import com.smartgarage.android.ui.components.MessageState
import com.smartgarage.android.ui.components.SectionCard
import com.smartgarage.android.ui.components.StatTile
import com.smartgarage.android.ui.components.StatusChip
import com.smartgarage.android.util.Formatters
import kotlin.math.roundToInt

@Composable
fun VehicleScreen(
    ui: VehicleUiState,
    onRefresh: () -> Unit,
    onLock: () -> Unit,
    onUnlock: () -> Unit,
    onStartCharge: () -> Unit,
    onStopCharge: () -> Unit,
    onSetChargeLimit: (Int) -> Unit,
    onOpenLocation: (Double, Double) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        when {
            ui.loading -> LoadingState(Modifier.align(Alignment.Center), "Reading vehicle…")
            ui.state == null && ui.error != null -> MessageState(
                title = "Couldn't read this vehicle",
                body = ui.error,
                icon = Icons.Filled.Speed,
                modifier = Modifier.align(Alignment.Center),
            )
            ui.state != null -> VehicleContent(
                state = ui.state,
                commandInProgress = ui.commandInProgress,
                onLock = onLock,
                onUnlock = onUnlock,
                onStartCharge = onStartCharge,
                onStopCharge = onStopCharge,
                onSetChargeLimit = onSetChargeLimit,
                onOpenLocation = onOpenLocation,
                contentPadding = contentPadding,
            )
        }
    }
}

@Composable
private fun VehicleContent(
    state: VehicleState,
    commandInProgress: String?,
    onLock: () -> Unit,
    onUnlock: () -> Unit,
    onStartCharge: () -> Unit,
    onStopCharge: () -> Unit,
    onSetChargeLimit: (Int) -> Unit,
    onOpenLocation: (Double, Double) -> Unit,
    contentPadding: PaddingValues,
) {
    val busy = commandInProgress != null
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp, end = 16.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ---- Doors (lock/unlock + live open-status) ----
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val locked = state.isLocked
                Icon(
                    imageVector = if (locked == false) Icons.Filled.LockOpen else Icons.Filled.Lock,
                    contentDescription = null,
                    tint = if (locked == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Doors", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        when (locked) { true -> "Locked"; false -> "Unlocked"; null -> "Lock state unavailable" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            }

            // Live open/ajar status for doors, windows, trunk and sunroof (when the car reports it).
            if (state.hasClosureInfo) {
                Spacer(Modifier.height(12.dp))
                val open = state.openClosures
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (open.isEmpty()) {
                        StatusChip("Everything closed", Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primary)
                    } else {
                        open.forEach { StatusChip("$it open", Icons.Filled.Warning, MaterialTheme.colorScheme.error) }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CommandButton(
                    label = "Lock", icon = Icons.Filled.Lock,
                    loading = commandInProgress == "lock", enabled = !busy,
                    modifier = Modifier.weight(1f), onClick = onLock,
                )
                CommandButton(
                    label = "Unlock", icon = Icons.Filled.LockOpen,
                    loading = commandInProgress == "unlock", enabled = !busy,
                    modifier = Modifier.weight(1f), filled = false, onClick = onUnlock,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Lock secures every door; Unlock releases the latches so they can be opened. " +
                    "Remotely swinging a door open isn't offered by vehicle telematics for safety reasons.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }

        // ---- EV battery & charging ----
        if (state.isEv) {
            SectionCard {
                Text("Battery & Charging", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BatteryRing(
                        percent = state.batteryPercent,
                        centerLabel = "battery",
                        progressColor = if (state.isCharging == true) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(18.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(Formatters.rangeKm(state.rangeKm), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Estimated range", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (state.isCharging == true) StatusChip("Charging", Icons.Filled.Bolt, MaterialTheme.colorScheme.secondary)
                            if (state.isPluggedIn == true) StatusChip("Plugged in", Icons.Filled.Power)
                            state.chargeStatus?.let { StatusChip(Formatters.titleCase(it)) }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CommandButton(
                        label = "Start charge", icon = Icons.Filled.BatteryChargingFull,
                        loading = commandInProgress == "charge-start", enabled = !busy,
                        modifier = Modifier.weight(1f), onClick = onStartCharge,
                    )
                    CommandButton(
                        label = "Stop", icon = Icons.Filled.Power,
                        loading = commandInProgress == "charge-stop", enabled = !busy,
                        modifier = Modifier.weight(1f), filled = false, onClick = onStopCharge,
                    )
                }
                Spacer(Modifier.height(16.dp))
                ChargeLimitControl(
                    current = state.chargeLimitPercent?.roundToInt() ?: 80,
                    enabled = !busy,
                    setting = commandInProgress == "charge-limit",
                    onSet = onSetChargeLimit,
                )
            }
        }

        // ---- Quick stats ----
        SectionCard {
            Text("Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatTile("Odometer", Formatters.distanceKm(state.odometerKm), Icons.Filled.Speed, Modifier.tileWidth())
                if (state.fuelPercent != null) {
                    StatTile("Fuel", Formatters.percent(state.fuelPercent), Icons.Filled.LocalGasStation, Modifier.tileWidth())
                }
                if (state.chargeLimitPercent != null) {
                    StatTile("Charge limit", Formatters.percent(state.chargeLimitPercent), Icons.Filled.Bolt, Modifier.tileWidth())
                }
                state.vin?.let { StatTile("VIN", it, Icons.Filled.Speed, Modifier.tileWidth()) }
            }
        }

        // ---- Location ----
        if (state.hasLocation) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Map, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Location", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            Formatters.coordinates(state.latitude, state.longitude),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        )
                    }
                    OutlinedButton(onClick = { onOpenLocation(state.latitude!!, state.longitude!!) }) {
                        Text("Open map")
                    }
                }
            }
        }

        // ---- Tires ----
        if (state.tires.isNotEmpty()) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.TireRepair, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text("Tire pressure", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.tires.forEach { tire ->
                        StatTile(tire.position, Formatters.pressure(tire.pressureKpa), Icons.Filled.TireRepair, Modifier.tileWidth())
                    }
                }
            }
        }

        if (state.unavailable.isNotEmpty()) {
            Text(
                "Some signals weren't available for this vehicle: ${state.unavailable.joinToString()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            )
        }
    }
}

@Composable
private fun ChargeLimitControl(
    current: Int,
    enabled: Boolean,
    setting: Boolean,
    onSet: (Int) -> Unit,
) {
    var value by remember(current) { mutableFloatStateOf(current.toFloat()) }
    Column {
        Row {
            Text("Charge limit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("${value.roundToInt()}%", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = { value = it },
            valueRange = 50f..100f,
            steps = 9,
            enabled = enabled,
        )
        Button(
            onClick = { onSet(value.roundToInt()) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (setting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Text("Set charge limit")
            }
        }
    }
}

@Composable
private fun CommandButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    loading: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    onClick: () -> Unit,
) {
    if (filled) {
        Button(onClick = onClick, enabled = enabled, modifier = modifier, shape = RoundedCornerShape(14.dp)) {
            ButtonInner(label, icon, loading, MaterialTheme.colorScheme.onPrimary)
        }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier, shape = RoundedCornerShape(14.dp)) {
            ButtonInner(label, icon, loading, MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ButtonInner(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, loading: Boolean, tint: androidx.compose.ui.graphics.Color) {
    if (loading) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = tint)
    } else {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/** Helper: give FlowRow children a sensible minimum width so tiles wrap nicely across sizes. */
private fun Modifier.tileWidth(): Modifier = this.width(150.dp)
