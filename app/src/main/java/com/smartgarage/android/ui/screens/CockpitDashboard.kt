package com.smartgarage.android.ui.screens

import com.smartgarage.android.ui.components.TouchWave
import com.smartgarage.android.ui.components.waveClickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Garage
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartgarage.android.R
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.google.android.gms.maps.MapsInitializer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.smartgarage.android.ui.components.WaveLead
import androidx.compose.runtime.rememberCoroutineScope
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.Art
import com.smartgarage.android.ui.components.Banner
import com.smartgarage.android.ui.components.FitColumn
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.theme.G

private data class HomeCar(val id: String, val name: String, val detail: String, val connected: Boolean)

private class Tool(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** Vehicle tab: the car from above with its tools on both sides, lock and unlock below. Swipe the car to change cars. */
@Composable
internal fun Home(app: AppModel) {
    // Loads the maps code in the background while the dashboard is being looked at. Left to the first map, it freezes weak phones for seconds.
    val context = LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        delay(1200)
        withContext(Dispatchers.Default) { runCatching { MapsInitializer.initialize(context, MapsInitializer.Renderer.LATEST, null) } }
    }
    val car = rememberCar(app)
    val local = rememberLocal(app)
    val garage by app.garage.state.collectAsStateWithLifecycle()
    val account by app.accounts.account.collectAsStateWithLifecycle()
    val currentId = if (car.demo) "demo" else car.summary?.id ?: car.manual?.id
    val cars = (if (car.demo) listOf(HomeCar("demo", "Demo vehicle", "Simulated data", true)) else emptyList()) +
        garage.vehicles.map { v -> HomeCar(v.id, listOfNotNull(v.make, v.model).joinToString(" ").ifBlank { v.displayName }, v.year?.toString().orEmpty(), true) } +
        local.of("MANUAL_VEHICLE").map { HomeCar(it.id, it.title, it.category, false) }

    val pager = rememberPagerState(cars.indexOfFirst { it.id == currentId }.coerceAtLeast(0)) { cars.size.coerceAtLeast(1) }
    // Follow the default car when it changes elsewhere, and make the car swiped to the default one.
    LaunchedEffect(currentId, cars.size) {
        val i = cars.indexOfFirst { it.id == currentId }
        if (i >= 0 && i != pager.currentPage) pager.scrollToPage(i)
    }
    LaunchedEffect(pager.settledPage) {
        val c = cars.getOrNull(pager.settledPage)
        if (c != null && c.id != currentId && c.id != "demo") { DemoMode.on = false; app.local.run { setPrimaryVehicle(c.id) } }
    }
    val shown = cars.getOrNull(pager.currentPage)

    AppScreen(shown?.name ?: "Vehicle", scroll = false, subtitle = shown?.detail, action = {
        Box(Modifier.size(44.dp).waveClickable(CircleShape) { app.go("notifications") }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Notifications, "Notifications", tint = G.Text)
            if (local.of("EVENT").isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(7.dp).clip(CircleShape).background(G.Amber))
        }
        ProfileAvatar(app)
    }) {
        FitColumn(350.dp, Modifier.weight(1f).fillMaxWidth(), align = Alignment.CenterHorizontally) { height ->
            val short = height < 460.dp // Small phones: slimmer cards leave the room to the car.
            if (account != null) garage.error?.let { Banner("Couldn't load your connected cars", it, G.Red) }
            AddCarCard(short) { app.go("make") }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val cardHeight = minOf(96.dp, (maxHeight - if (short) 20.dp else 32.dp) / 3)
                // As large as the height allows while leaving room for the buttons on both sides.
                val byWidth = (maxWidth - podWidth() * 2 - 16.dp) * (1100f / 513f)
                val carHeight = minOf(maxHeight * 0.70f, byWidth)
                HorizontalPager(pager, Modifier.fillMaxSize(), key = { cars.getOrNull(it)?.id ?: "none" }) { i ->
                    val c = cars.getOrNull(i)
                    CarFromAbove(carHeight, if (c == null) "Add a car" else "${c.name}, open details") { app.go(if (c == null) "make" else "status") }
                }
                Pods(
                    Modifier.align(Alignment.CenterStart), cardHeight, carOnRight = true,
                    Tool(Icons.Outlined.NearMe, "Finder") { app.tab(Routes.LOCATION) },
                    Tool(Icons.Outlined.Description, "Documents") { app.go("documents") },
                    Tool(Icons.Outlined.Build, "Service") { app.go("maintenance") },
                )
                Pods(
                    Modifier.align(Alignment.CenterEnd), cardHeight, carOnRight = false,
                    Tool(Icons.Outlined.Widgets, "Controls") { app.go("remote") },
                    Tool(Icons.Outlined.Payments, "Expenses") { app.go("expenses") },
                    Tool(Icons.Outlined.Garage, "Garage") { app.go(Routes.GARAGE) },
                )
            }
            if (cars.size > 1) Dots(cars.size, pager.currentPage, Modifier.padding(top = 4.dp))
            Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                if (shown?.connected == true) Text(if (shown.id == currentId) car.connectionLabel else "Connected", style = MaterialTheme.typography.labelLarge, color = G.Green)
                else if (shown != null) Row(
                    Modifier.waveClickable(CircleShape) { connectCar(app) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Link, null, tint = G.Amber, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Connect vehicle", style = MaterialTheme.typography.labelLarge, color = G.Amber)
                }
            }
            val s = car.state
            val busy = car.ui.commandInProgress
            // Commands always go to the default car, so they wait until the car on screen is that one.
            val ready = shown != null && shown.id == currentId
            fun command(action: String) = if (car.exists) requestCommand(app, action, local.confirmCommands) else connectCar(app)
            Row(Modifier.fillMaxWidth().height(if (short) 56.dp else 64.dp).clip(CircleShape).background(G.Surface).padding(5.dp)) {
                val unlocked = s?.isLocked == false
                LockButton(Icons.Outlined.Lock, "Lock", !unlocked, ready && (!car.exists || car.can("LOCK")), busy == "lock", Modifier.weight(1f)) { command("lock") }
                LockButton(Icons.Outlined.LockOpen, "Unlock", unlocked, ready && (!car.exists || car.can("UNLOCK")), busy == "unlock", Modifier.weight(1f)) { command("unlock") }
            }
            if (car.demo) Text(
                "Exit demo", Modifier.padding(top = 6.dp).clip(CircleShape).clickable { DemoMode.on = false }.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge, color = G.Muted,
            )
        }
    }
}

@Composable
private fun CarFromAbove(height: Dp, label: String, onClick: () -> Unit) {
    val power = remember { Animatable(0f) }
    // Headlights flicker on once, like a car being unlocked.
    LaunchedEffect(Unit) { power.animateTo(1f, keyframes { durationMillis = 900; 0f at 200; 0.7f at 300; 0.2f at 400; 1f at 800 }) }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val at = Offset(center.x, center.y + size.height * 0.05f)
            val r = minOf(height.toPx() * 0.62f, size.width / 2)
            drawCircle(Brush.radialGradient(listOf(G.Amber.copy(alpha = 0.20f * power.value), Color.Transparent), at, r), r, at)
            headlights(at, height.toPx(), power.value)
        },
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Art(
                R.drawable.car_top,
                Modifier.padding(top = maxHeight * 0.10f).height(height)
                    .clickable(remember { MutableInteractionSource() }, null, onClickLabel = label, onClick = onClick),
            )
        }
    }
}

/** Card under the header that starts adding a car. */
@Composable
private fun AddCarCard(short: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().waveClickable(ToolShape, onClick = onClick)
            .background(Brush.verticalGradient(listOf(G.Raised, G.Surface)))
            .border(1.dp, Brush.horizontalGradient(listOf(G.Amber.copy(alpha = 0.55f), G.Line.copy(alpha = 0.5f))), ToolShape)
            .heightIn(min = if (short) 54.dp else 68.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (short) 36.dp else 42.dp).clip(RoundedCornerShape(12.dp)).background(G.Amber), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, null, tint = G.OnAmber, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text("Add a car", style = MaterialTheme.typography.titleLarge, color = G.Text)
    }
}

private val ToolShape = RoundedCornerShape(20.dp)

/** Wide enough for the longest label, also with large text. */
@Composable
private fun podWidth(): Dp = 94.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.25f)

/** One side's column of tool cards, spread over the full height. The edge facing the car catches its light. */
@Composable
private fun Pods(modifier: Modifier, cardHeight: Dp, carOnRight: Boolean, vararg tools: Tool) {
    val edge = listOf(G.Line.copy(alpha = 0.5f), G.Amber.copy(alpha = 0.55f)).let { if (carOnRight) it else it.reversed() }
    val compact = cardHeight < 88.dp
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly) {
        tools.forEach { t ->
            Column(
                Modifier.width(podWidth()).height(cardHeight).waveClickable(ToolShape, onClick = t.onClick)
                    .background(Brush.verticalGradient(listOf(G.Raised, G.Surface)))
                    .border(1.dp, Brush.horizontalGradient(edge), ToolShape)
                    .padding(horizontal = if (compact) 10.dp else 11.dp, vertical = if (compact) 7.dp else 11.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(if (compact) 28.dp else 38.dp).clip(RoundedCornerShape(if (compact) 9.dp else 12.dp)).background(G.Amber.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(t.icon, null, tint = G.Amber, modifier = Modifier.size(if (compact) 18.dp else 22.dp)) }
                Text(t.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = G.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LockButton(icon: ImageVector, label: String, filled: Boolean, enabled: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ink = when { !enabled -> G.Faint; filled -> G.OnAmber; else -> G.Text }
    Row(
        modifier.fillMaxHeight().clip(CircleShape).background(if (filled && enabled) G.Amber else Color.Transparent).clickable(remember { MutableInteractionSource() }, remember(filled) { TouchWave(if (filled) Color.White else G.Amber, CircleShape) }, enabled = enabled && !busy) { scope.launch { delay(WaveLead); onClick() } },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.dp)
        else Icon(icon, null, tint = if (filled || !enabled) ink else G.Amber, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = ink)
    }
}
