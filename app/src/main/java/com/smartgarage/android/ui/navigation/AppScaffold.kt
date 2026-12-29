package com.smartgarage.android.ui.navigation

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.SnackbarDuration
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Garage
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Garage
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smartgarage.android.SmartGarageApp
import com.smartgarage.android.data.AccountRepository
import com.smartgarage.android.ui.LocalViewModel
import com.smartgarage.android.ui.components.Device
import com.smartgarage.android.ui.garage.GarageViewModel
import com.smartgarage.android.ui.screens.activityGraph
import com.smartgarage.android.ui.screens.entryGraph
import com.smartgarage.android.ui.screens.garageGraph
import com.smartgarage.android.ui.screens.homeGraph
import com.smartgarage.android.ui.screens.locationGraph
import com.smartgarage.android.ui.screens.onboardingGraph
import com.smartgarage.android.ui.screens.settingsGraph
import com.smartgarage.android.ui.settings.SettingsViewModel
import com.smartgarage.android.ui.theme.G
import com.smartgarage.android.ui.vehicle.VehicleViewModel
import kotlinx.coroutines.launch

/** Everything a screen needs: view models, navigation and a snackbar. */
class AppModel(
    val nav: NavHostController,
    val garage: GarageViewModel,
    val vehicle: VehicleViewModel,
    val local: LocalViewModel,
    val settings: SettingsViewModel,
    /** Email + password account on the backend, and the supported-brands catalog. */
    val accounts: AccountRepository,
    private val snackbar: SnackbarHostState,
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    /** Shows [msg] in a pill above the bottom bar; green when [good]. */
    fun toast(msg: String, good: Boolean = false) { scope.launch { snackbar.showSnackbar(StripMessage(msg, good)) } }
    /** True from asking a signed-out user to sign in until they have, or leave those screens. Sign in says why meanwhile. */
    var signInNeeded by mutableStateOf(false)
    fun go(route: String) { if (mayMove()) nav.navigate(route) { launchSingleTop = true } }
    fun back() { if (nav.previousBackStackEntry != null && mayMove()) nav.popBackStack() }

    private var movedAt = 0L
    private var moving = false
    /** False for the second of two quick taps, which would open a screen twice or close two. Several moves in one tap are fine. */
    private fun mayMove(): Boolean {
        if (moving) return true
        if (SystemClock.uptimeMillis() - movedAt < 300) return false
        moving = true
        Handler(Looper.getMainLooper()).post { moving = false; movedAt = SystemClock.uptimeMillis() }
        return true
    }
    /** Jump to a top-level tab, clearing anything stacked on top. */
    fun tab(route: String) = nav.navigate(route) {
        popUpTo(Routes.HOME) { inclusive = route == Routes.HOME }
        launchSingleTop = true
    }
    /** Clear the whole stack and land on [route] (e.g. after onboarding / sign-in). */
    fun reset(route: String) = nav.navigate(route) { popUpTo(0) { inclusive = true }; launchSingleTop = true }
}

private class StripMessage(override val message: String, val good: Boolean) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Indefinite
}

object Routes {
    const val SPLASH = "splash"
    const val HOME = "home"
    const val GARAGE = "garage"
    const val LOCATION = "location"
    const val ACTIVITY = "activity"
    const val SETTINGS = "settings"
    const val SIGN_IN = "signin"

    /** Where someone signs in. */
    val AUTH = setOf(SIGN_IN, "signup", "forgot")

    /** Screens reachable while signed out. */
    val ENTRY = setOf(SPLASH, "welcome", "make", SIGN_IN, "signup", "forgot")
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    VEHICLE(Routes.HOME, "Vehicle", Icons.Outlined.Garage, Icons.Filled.Garage),
    DRIVE(Routes.LOCATION, "Drive", Icons.Outlined.Speed, Icons.Filled.Speed),
    TRIPS(Routes.ACTIVITY, "Trips", Icons.Outlined.DirectionsCar, Icons.Filled.DirectionsCar),
}

@Composable
fun AppScaffold(widthSizeClass: WindowWidthSizeClass) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val weak = remember { Device.isWeak(context) }
    val hide = remember { tween<Float>(80) }
    val show = remember { tween<Float>(if (weak) 120 else 180, delayMillis = 70) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val garageVm: GarageViewModel = viewModel(factory = GarageViewModel.Factory)
    val vehicleVm: VehicleViewModel = viewModel(factory = VehicleViewModel.Factory)
    val localVm: LocalViewModel = viewModel(factory = LocalViewModel.Factory)
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
    val accounts = (LocalContext.current.applicationContext as SmartGarageApp).container.accounts
    val app = remember(nav) { AppModel(nav, garageVm, vehicleVm, localVm, settingsVm, accounts, snackbar, scope) }

    // Auth gate: signing in loads that account's cars; signing out (or an expired session) returns to Sign in.
    val account by accounts.account.collectAsStateWithLifecycle()
    var lastAccount by remember { mutableStateOf(account) }
    LaunchedEffect(account) {
        if (account == lastAccount) return@LaunchedEffect
        lastAccount = account
        if (account != null) {
            if (app.signInNeeded) { app.signInNeeded = false; app.toast("Signed in", good = true) }
            garageVm.refresh()
        } else {
            garageVm.clear(); vehicleVm.clear()
            val route = nav.currentDestination?.route
            if (route != null && route !in Routes.ENTRY) app.reset(Routes.SIGN_IN)
        }
    }

    // Keep the vehicle screen bound to the primary (or first) connected vehicle.
    val garage by garageVm.state.collectAsStateWithLifecycle()
    val local by localVm.state.collectAsStateWithLifecycle()
    val primary = garage.vehicles.firstOrNull { it.id == local?.primaryVehicleId } ?: garage.vehicles.firstOrNull()
    LaunchedEffect(primary?.id) { primary?.id?.let(vehicleVm::bind) }
    OdometerLog(app)

    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    LaunchedEffect(current) { if (current !in Routes.AUTH) app.signInNeeded = false }
    val showBar = Tab.entries.any { it.route == current }

    Box(Modifier.fillMaxSize().background(G.Bg), contentAlignment = Alignment.TopCenter) {
        // Phones use the full width; tablets/desktop windows get a centred, readable column.
        val maxW = if (widthSizeClass == WindowWidthSizeClass.Compact) 10_000.dp else 620.dp
        Box(Modifier.widthIn(max = maxW).fillMaxSize()) {
                NavHost(
                    nav, startDestination = Routes.SPLASH,
                    // The old screen is gone before the new one shows, so two pages never mix. Deeper screens also slide a little;
                    // tabs lie side by side and don't. Weak phones only fade.
                    enterTransition = { fadeIn(show).let { if (weak || isTab(targetState)) it else it + slideInHorizontally(tween(260)) { w -> w / 10 } } },
                    exitTransition = { fadeOut(hide) },
                    popEnterTransition = { fadeIn(show) },
                    popExitTransition = { fadeOut(hide).let { if (weak || isTab(initialState)) it else it + slideOutHorizontally(tween(260)) { w -> w / 10 } } },
                ) {
                    entryGraph(app)
                    onboardingGraph(app)
                    homeGraph(app)
                    garageGraph(app)
                    locationGraph(app)
                    activityGraph(app)
                    settingsGraph(app)
                }
            // Lies over the screens, which keep its room themselves, so nothing resizes when it comes or goes.
            AnimatedVisibility(
                showBar, Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(200)), exit = fadeOut(tween(120)),
            ) { BottomBar(if (showBar) current else null) { app.tab(it) } }
            Messages(snackbar, Modifier.align(Alignment.BottomCenter), aboveBar = showBar)
        }
    }
}

/** Daily odometer snapshots power the Activity tab (Smartcar has no trip log). On its own, so new readings don't redo the whole app. */
@Composable
private fun OdometerLog(app: AppModel) {
    val vehicle by app.vehicle.ui.collectAsStateWithLifecycle()
    val local by app.local.state.collectAsStateWithLifecycle()
    LaunchedEffect(vehicle.state?.odometerKm, local != null) { com.smartgarage.android.ui.screens.logOdometer(app, vehicle.state, local) }
}

private fun isTab(e: NavBackStackEntry) = Tab.entries.any { it.route == e.destination.route }

/** App messages: a slim pill that fades in place above the bottom bar. Nothing ever comes up from under the bar. */
@Composable
private fun Messages(host: SnackbarHostState, modifier: Modifier, aboveBar: Boolean) {
    val data = host.currentSnackbarData
    LaunchedEffect(data) { if (data != null) { delay(3500); data.dismiss() } }
    // The last message stays on the pill while it fades away.
    var text by remember { mutableStateOf("") }
    var good by remember { mutableStateOf(false) }
    if (data != null) { text = data.visuals.message; good = (data.visuals as? StripMessage)?.good == true }
    val room = if (aboveBar) Modifier.padding(bottom = barHeight()) else Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
    AnimatedVisibility(data != null, modifier.then(room), enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
        Text(
            text,
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(if (good) G.StripGood else G.Strip)
                .padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelMedium, color = Color.White, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BottomBar(current: String?, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(barHeight()).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(G.Raised).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Tab.entries.forEach { tab ->
            val sel = tab.route == current
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).selectable(sel, role = Role.Tab) { if (!sel) onSelect(tab.route) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.width(64.dp).height(34.dp).clip(CircleShape).background(if (sel) G.Amber.copy(alpha = 0.16f) else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) { Icon(if (sel) tab.selectedIcon else tab.icon, null, tint = if (sel) G.Amber else G.Text, modifier = Modifier.size(24.dp)) }
                Spacer(Modifier.height(4.dp))
                Text(tab.label, style = MaterialTheme.typography.labelLarge, color = if (sel) G.Amber else G.Muted)
            }
        }
    }
}

/** Full height of the bottom bar, gesture area included. */
@Composable
private fun barHeight() = 62.dp + with(LocalDensity.current) { 20.sp.toDp() + WindowInsets.navigationBars.getBottom(this).toDp() }

/**
 * A screen that keeps its own room at the bottom: for the bottom bar on tabs, else for the gesture area. The room belongs
 * to the screen and never changes, so nothing jumps while two screens cross over.
 */
fun NavGraphBuilder.screen(route: String, content: @Composable (NavBackStackEntry) -> Unit) = composable(route) {
    val room = if (Tab.entries.any { t -> t.route == route }) WindowInsets(bottom = barHeight()) else WindowInsets.navigationBars
    Box(Modifier.fillMaxSize().windowInsetsPadding(room)) { content(it) }
}
