package com.smartgarage.android.ui.screens

import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.GoogleMapComposable
import com.google.android.gms.maps.model.RoundCap
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLngBounds
import androidx.compose.material.icons.filled.Flag
import androidx.compose.foundation.interaction.MutableInteractionSource
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Delete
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberMarkerState
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.google.maps.android.compose.MapEffect
import com.google.maps.android.compose.MapsComposeExperimentalApi
import com.smartgarage.android.ui.components.Device
import com.smartgarage.android.R
import com.smartgarage.android.data.local.LocalState
import com.smartgarage.android.data.local.Record
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.EmptyNote
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.SecondaryButton
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.theme.G
import com.smartgarage.android.util.Formatters
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

// ---------------- Phone location ----------------

private val LocationPermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private fun Context.has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
private fun Context.canLocate() = LocationPermissions.any { has(it) }

/** The phone's position while the screen is open; null until known or without permission. */
@SuppressLint("MissingPermission")
@Composable
private fun rememberPhoneLocation(allowed: Boolean): LatLng? {
    val ctx = LocalContext.current
    var at by remember { mutableStateOf<LatLng?>(null) }
    LifecycleResumeEffect(allowed) {
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        val callback = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) { r.lastLocation?.let { at = LatLng(it.latitude, it.longitude) } }
        }
        if (allowed) {
            client.lastLocation.addOnSuccessListener { l -> if (l != null && at == null) at = LatLng(l.latitude, l.longitude) }
            client.requestLocationUpdates(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000).build(), callback, Looper.getMainLooper())
        }
        onPauseOrDispose { client.removeLocationUpdates(callback) }
    }
    return at
}

/** A fresh, precise position, never an old cached one; null when location is off or no fix comes in time. */
@SuppressLint("MissingPermission")
private suspend fun freshLocation(ctx: Context): Location? = suspendCancellableCoroutine { c ->
    val request = CurrentLocationRequest.Builder().setPriority(Priority.PRIORITY_HIGH_ACCURACY).setMaxUpdateAgeMillis(5_000).setDurationMillis(15_000).build()
    LocationServices.getFusedLocationProviderClient(ctx).getCurrentLocation(request, null)
        .addOnCompleteListener { c.resume(if (it.isSuccessful) it.result else null) }
}

/** Street and area of a position, or blank when it can't be looked up (e.g. offline). */
@Suppress("DEPRECATION")
private suspend fun addressOf(ctx: Context, lat: Double, lon: Double): String = withContext(Dispatchers.IO) {
    runCatching {
        val a = Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
        // Unnamed places come back as a plus code ("G86V+3C8") or a bare house number; the area alone reads better.
        val place = a?.thoroughfare ?: a?.featureName?.takeUnless { '+' in it || it.none(Char::isLetter) }
        listOfNotNull(place, a?.subLocality, a?.locality).distinct().take(2).joinToString(", ")
    }.getOrDefault("")
}

private fun metres(a: LatLng, b: LatLng) = FloatArray(1).also { Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, it) }[0]

private fun away(m: Float, unit: String): String = when {
    m < 15 -> "You're next to it"
    m < 1000 -> "${(m / 10).roundToInt() * 10} m away"
    unit == "mi" -> String.format(Locale.getDefault(), "%.1f mi away", m / 1609.34)
    else -> String.format(Locale.getDefault(), "%.1f km away", m / 1000)
}

// ---------------- Parking spots ----------------

internal val Record.at: LatLng? get() = if (lat != null && lon != null) LatLng(lat, lon) else null

/** This car's saved spots, newest first. Spots saved before cars were tracked have no car and always show. */
internal fun LocalState.parking(carId: String?) = of("PARKING").filter { it.at != null && (it.category.isBlank() || it.category == carId) }

internal val CarView.id get() = if (demo) "demo" else summary?.id ?: manual?.id

private class ParkingSaver(val busy: Boolean, val save: () -> Unit)

/** Saves where the phone is now as the car's parking spot, asking for precise location first when it is off. */
@Composable
private fun rememberParkingSaver(app: AppModel, car: CarView, onPermission: () -> Unit = {}): ParkingSaver {
    val ctx = LocalContext.current.applicationContext
    var busy by remember { mutableStateOf(false) }
    fun store() {
        busy = true
        // Runs with the app, not the screen, so leaving the page doesn't lose the spot.
        app.local.run {
            try {
                val l = freshLocation(ctx)
                if (l == null) app.toast("Couldn't find your location. Turn on location and try again.")
                else {
                    addRecord(Record(kind = "PARKING", title = car.name, category = car.id.orEmpty(), notes = addressOf(ctx, l.latitude, l.longitude), lat = l.latitude, lon = l.longitude))
                    app.toast("Parking spot saved", good = true)
                }
            } finally { busy = false }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onPermission()
        if (ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) store() else app.toast("Allow precise location to save where you parked")
    }
    return ParkingSaver(busy) { if (ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) store() else ask.launch(LocationPermissions) }
}

private fun walkIntent(to: LatLng) = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${to.latitude},${to.longitude}&mode=w"))

// ---------------- Map ----------------

/** Google Map in the app's colors with the car's spot as an amber pin and, when allowed, the phone's blue dot. */
@Composable
private fun NightMap(modifier: Modifier, camera: CameraPositionState, pin: LatLng?, pinIcon: ImageVector, showMe: Boolean) {
    val ctx = LocalContext.current
    val style = remember { MapStyleOptions.loadRawResourceStyle(ctx, R.raw.map_night) }
    GoogleMap(
        // Dark from the first frame instead of the white grid shown while tiles load.
        modifier, cameraPositionState = camera, googleMapOptionsFactory = { GoogleMapOptions().backgroundColor(G.Surface.toArgb()) },
        properties = MapProperties(mapStyleOptions = style, isMyLocationEnabled = showMe),
        uiSettings = MapUiSettings(zoomControlsEnabled = false, myLocationButtonEnabled = false, mapToolbarEnabled = false, compassEnabled = false),
    ) {
        if (pin != null) Pin(pin, pinIcon)
    }
}

/** Amber round marker with an icon. */
@Composable
@GoogleMapComposable
private fun Pin(at: LatLng, icon: ImageVector) {
    val state = rememberMarkerState(key = "${at.latitude},${at.longitude}", position = at)
    MarkerComposable(icon, state = state, anchor = androidx.compose.ui.geometry.Offset(0.5f, 0.5f)) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(G.Bg).padding(3.dp).clip(CircleShape).background(G.Amber), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = G.OnAmber, modifier = Modifier.size(20.dp))
        }
    }
}

private val MapShape = RoundedCornerShape(20.dp)

/** Map with round buttons that jump to the car and to the phone. Starts at the car, or at the phone without one. */
@Composable
private fun ParkingMap(modifier: Modifier, pin: LatLng?, pinIcon: ImageVector, me: LatLng?, allowed: Boolean, onAllow: () -> Unit) {
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(pin ?: me ?: LatLng(25.0, 45.0), if ((pin ?: me) != null) 16f else 2f) }
    val scope = rememberCoroutineScope()
    fun show(at: LatLng) { scope.launch {
        // Before the map exists there is nothing to animate; it then simply starts there.
        if (camera.projection == null) camera.position = CameraPosition.fromLatLngZoom(at, 16f)
        else runCatching { camera.animate(CameraUpdateFactory.newLatLngZoom(at, 17f), 600) }
    } }
    // Jump once the first position is known, and again when a new spot is saved; otherwise leave the map where it was moved to.
    var placed by rememberSaveable { mutableStateOf(pin != null || me != null) }
    var lastPin by remember { mutableStateOf(pin) }
    LaunchedEffect(pin, me != null) {
        val to = pin ?: me
        if (to != null && (!placed || (pin != null && pin != lastPin))) { placed = true; show(to) }
        lastPin = pin
    }
    Box(modifier.clip(MapShape).background(G.Surface).border(1.dp, G.Line, MapShape)) {
        // Creating a map holds up the main thread, so the screen slides in first and the map follows.
        var ready by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(350); ready = true }
        if (ready) NightMap(Modifier.fillMaxSize(), camera, pin, pinIcon, allowed)
        Column(Modifier.align(Alignment.TopEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MapButton(Icons.Filled.MyLocation, "Show my location") { if (!allowed) onAllow() else if (me != null) show(me) }
            if (pin != null) MapButton(Icons.Filled.DirectionsCar, "Show my car") { show(pin) }
        }
    }
}

@Composable
private fun MapButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(46.dp).clip(CircleShape).background(G.Raised).border(1.dp, G.Line, CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = G.Amber, modifier = Modifier.size(22.dp))
    }
}

/** Permission state that follows changes made in the dialog or in system settings, with a way to ask. */
@Composable
private fun rememberLocationAccess(app: AppModel): Triple<Boolean, () -> Unit, () -> Unit> {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(ctx.canLocate()) }
    val refresh = { allowed = ctx.canLocate() }
    LifecycleResumeEffect(Unit) { refresh(); onPauseOrDispose {} }
    // Once Android stops asking, the permissions screen leads to system settings.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh(); if (!allowed) app.go("permissions") }
    return Triple(allowed, { ask.launch(LocationPermissions) }, refresh)
}

/** Real road route shown as the example trip: 19 km across Lahore. Route data © OpenStreetMap contributors. */
internal val ExampleRoute = doubleArrayOf(
    31.58777, 74.30910, 31.58726, 74.30922, 31.58710, 74.30903, 31.58675, 74.31005, 31.58593, 74.31659,
    31.58873, 74.31768, 31.58852, 74.31828, 31.58865, 74.31815, 31.58880, 74.31832, 31.58777, 74.32119,
    31.58719, 74.32449, 31.58575, 74.32753, 31.58263, 74.33091, 31.58041, 74.33302, 31.57842, 74.33426,
    31.57696, 74.33445, 31.57550, 74.33516, 31.57540, 74.33602, 31.56736, 74.34105, 31.55653, 74.35437,
    31.55421, 74.35793, 31.55254, 74.35942, 31.55216, 74.36018, 31.55023, 74.37345, 31.55000, 74.37996,
    31.55021, 74.38027, 31.54993, 74.38072, 31.54878, 74.40408, 31.54819, 74.40922, 31.54774, 74.41155,
    31.54629, 74.41613, 31.54617, 74.41611, 31.54734, 74.41276, 31.54737, 74.41194, 31.54211, 74.41193,
    31.54190, 74.41227, 31.54131, 74.41728, 31.54084, 74.41778, 31.54076, 74.41893, 31.53994, 74.42274,
    31.53948, 74.42328, 31.53720, 74.42477, 31.52413, 74.42396, 31.51593, 74.42373, 31.51651, 74.42178,
    31.51660, 74.41481, 31.51640, 74.41370, 31.51659, 74.41349, 31.51831, 74.41343, 31.51843, 74.41329,
    31.51843, 74.41162, 31.51862, 74.41135, 31.52038, 74.41134,
).toList().chunked(2) { LatLng(it[0], it[1]) }

/** A still map inside a scrolling page: a [route] with its two ends, or [pins] marking places, or else where the phone is. */
@OptIn(MapsComposeExperimentalApi::class)
@Composable
internal fun StillMap(modifier: Modifier, route: List<LatLng> = emptyList(), pins: List<LatLng> = emptyList(), pinIcon: ImageVector = Icons.Filled.LocalParking) {
    val ctx = LocalContext.current
    val me = if (route.isEmpty() && pins.isEmpty()) rememberPhoneLocation(remember { ctx.canLocate() }) else null
    val style = remember { MapStyleOptions.loadRawResourceStyle(ctx, R.raw.map_night) }
    val points = route + pins
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(points.firstOrNull() ?: LatLng(25.0, 45.0), if (points.isEmpty()) 2f else 15f) }
    var loaded by remember { mutableStateOf(false) }
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 34.dp.roundToPx() }
    // A finished map is kept as a picture: it shows at once next time and costs nothing while on screen.
    val key = remember(route, pins, pinIcon) { if (points.isEmpty()) null else listOf(route, pins, pinIcon) }
    var picture by remember(key) { mutableStateOf(key?.let(StillShots::get)) }
    var placed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(loaded, points, me != null) {
        if (!loaded) return@LaunchedEffect
        if (points.distinct().size > 1) runCatching { camera.move(CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().apply { points.forEach(::include) }.build(), margin)) }
        else (points.firstOrNull() ?: me)?.let { camera.move(CameraUpdateFactory.newLatLngZoom(it, 15f)) }
        placed = true
    }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(350); ready = true }
    Box(modifier.fillMaxWidth().clip(MapShape).background(G.Surface).border(1.dp, G.Line, MapShape)) {
        val shown = picture
        if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (ready) GoogleMap(
            Modifier.fillMaxSize(), cameraPositionState = camera,
            googleMapOptionsFactory = { GoogleMapOptions().backgroundColor(G.Surface.toArgb()).liteMode(Device.isWeak(ctx)) },
            properties = MapProperties(mapStyleOptions = style, isMyLocationEnabled = me != null),
            uiSettings = StillSettings, onMapLoaded = { loaded = true },
        ) {
            if (route.isNotEmpty()) {
                Polyline(route, color = G.Amber.copy(alpha = 0.25f), width = 26f, jointType = JointType.ROUND, startCap = RoundCap(), endCap = RoundCap())
                Polyline(route, color = G.Amber, width = 9f, jointType = JointType.ROUND, startCap = RoundCap(), endCap = RoundCap())
                Pin(route.first(), Icons.Filled.DirectionsCar)
                Pin(route.last(), Icons.Filled.Flag)
            }
            pins.forEach { Pin(it, pinIcon) }
            if (key != null) MapEffect(key, placed) { map ->
                if (!placed) return@MapEffect
                delay(500) // Tiles and pins of the final position.
                map.setOnMapLoadedCallback { map.snapshot { it?.let { b -> b.asImageBitmap().let { i -> StillShots.put(key, i); picture = i } } } }
            }
        }
        // Takes the touches, so dragging over the map scrolls the page.
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled = true) {})
    }
}

/** Pictures of the last few still maps, for as long as the app runs. */
private val StillShots = android.util.LruCache<Any, ImageBitmap>(4)

private val StillSettings = MapUiSettings(
    compassEnabled = false, indoorLevelPickerEnabled = false, mapToolbarEnabled = false, myLocationButtonEnabled = false, rotationGesturesEnabled = false,
    scrollGesturesEnabled = false, scrollGesturesEnabledDuringRotateOrZoom = false, tiltGesturesEnabled = false, zoomControlsEnabled = false, zoomGesturesEnabled = false,
)

// ---------------- Screens ----------------

@Composable
internal fun VehicleLocation(app: AppModel) {
    val car = rememberCar(app)
    val local = rememberLocal(app)
    val open = rememberOpener(app)
    val s = car.state
    val spot = local.parking(car.id).firstOrNull()
    val reported = if (s?.hasLocation == true) LatLng(s.latitude!!, s.longitude!!) else null
    val (allowed, ask, refresh) = rememberLocationAccess(app)
    val me = rememberPhoneLocation(allowed)
    val saver = rememberParkingSaver(app, car, refresh)
    AppScreen("Drive", scroll = false, action = { ProfileAvatar(app) }) {
        ParkingMap(Modifier.fillMaxWidth().weight(1f), spot?.at ?: reported, if (spot != null) Icons.Filled.LocalParking else Icons.Filled.DirectionsCar, me, allowed, ask)
        ParkingCard {
            Row(Modifier.fillMaxWidth().clickable { app.go("parking") }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(G.Amber.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.LocalParking, null, tint = G.Amber, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (spot == null) "No parking spot saved" else spot.notes.ifBlank { "Parked here" },
                        style = MaterialTheme.typography.titleMedium, color = G.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val to = spot?.at
                    Subtle(
                        if (to == null) "Tap the button when you park"
                        else listOfNotNull(friendlyDateTime(spot.date), me?.let { away(metres(it, to), local.distanceUnit) }).joinToString(" • "),
                    )
                }
                if (spot != null) Text("All", style = MaterialTheme.typography.labelLarge, color = G.Amber)
            }
            Spacer(Modifier.height(12.dp))
            val to = spot?.at
            if (to == null) PrimaryButton("I parked here", saver.save, busy = saver.busy)
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Walk to car", { open(walkIntent(to)) }, Modifier.weight(1f))
                SecondaryButton(if (saver.busy) "Saving…" else "I parked here", saver.save, Modifier.weight(1f), enabled = !saver.busy)
            }
        }
        if (reported != null) RowCard("Last reported by the car", if (car.demo) "Sample" else updatedLabel(car.ui.updatedAt)) { open(geoIntent(reported.latitude, reported.longitude, car.name)) }
        RowCard("Nearby services", "Fuel, charging, repair and parking") { app.go("nearby") }
    }
}

@Composable
private fun ParkingCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MapShape).background(G.Surface).border(1.dp, G.Line, MapShape).padding(14.dp), content = content)
}

/** Every saved spot of this car. Tapping one shows it on the map; the bin removes it. */
@Composable
internal fun SavedParking(app: AppModel) {
    val car = rememberCar(app)
    val spots = rememberLocal(app).parking(car.id)
    val (allowed, ask, refresh) = rememberLocationAccess(app)
    val me = rememberPhoneLocation(allowed)
    val saver = rememberParkingSaver(app, car, refresh)
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = spots.firstOrNull { it.id == chosen } ?: spots.firstOrNull()
    AppScreen("Saved parking", scroll = false, onBack = { app.back() }, footer = { PrimaryButton("I parked here", { chosen = null; saver.save() }, busy = saver.busy) }) {
        ParkingMap(Modifier.fillMaxWidth().weight(1f), shown?.at, Icons.Filled.LocalParking, me, allowed, ask)
        if (spots.isEmpty()) EmptyNote("No parking spots yet. Tap the button when you park.")
        else androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(spots.size, key = { spots[it].id }) { i ->
                val p = spots[i]
                val shape = RoundedCornerShape(16.dp)
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(G.Surface).border(1.dp, if (p.id == shown?.id) G.Amber else G.Line, shape)
                        .clickable { chosen = p.id }.heightIn(min = 64.dp).padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.notes.ifBlank { Formatters.coordinates(p.lat, p.lon) }, style = MaterialTheme.typography.titleMedium, color = G.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Subtle("${p.title} • ${friendlyDateTime(p.date)}")
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable { app.local.run { deleteRecord(p.id) } }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Delete, "Delete this spot", tint = G.Muted, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}
