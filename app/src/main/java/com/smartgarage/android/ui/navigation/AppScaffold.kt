package com.smartgarage.android.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smartgarage.android.SmartGarageApp
import com.smartgarage.android.data.AccountRepository
import com.smartgarage.android.ui.LocalViewModel
import com.smartgarage.android.ui.garage.GarageViewModel
import com.smartgarage.android.ui.screens.activityGraph
import com.smartgarage.android.ui.screens.entryGraph
import com.smartgarage.android.ui.screens.garageGraph
import com.smartgarage.android.ui.screens.homeGraph
import com.smartgarage.android.ui.screens.locationGraph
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
    fun toast(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }
    fun go(route: String) = nav.navigate(route) { launchSingleTop = true }
    fun back() { nav.popBackStack() }
    /** Jump to a top-level tab, clearing anything stacked on top. */
    fun tab(route: String) = nav.navigate(route) {
        popUpTo(Routes.HOME) { inclusive = route == Routes.HOME }
        launchSingleTop = true
    }
    /** Clear the whole stack and land on [route] (e.g. after onboarding / sign-in). */
    fun reset(route: String) = nav.navigate(route) { popUpTo(0) { inclusive = true }; launchSingleTop = true }
}

object Routes {
    const val SPLASH = "splash"
    const val HOME = "home"
    const val GARAGE = "garage"
    const val LOCATION = "location"
    const val ACTIVITY = "activity"
    const val SETTINGS = "settings"
    const val SIGN_IN = "signin"

    /** Screens reachable while signed out. */
    val ENTRY = setOf(SPLASH, "welcome", "onboarding", SIGN_IN, "signup", "forgot")
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME(Routes.HOME, "Home", Icons.Filled.Home),
    GARAGE(Routes.GARAGE, "Garage", Icons.Filled.DirectionsCar),
    LOCATION(Routes.LOCATION, "Location", Icons.Filled.LocationOn),
    ACTIVITY(Routes.ACTIVITY, "Activity", Icons.Filled.BarChart),
    SETTINGS(Routes.SETTINGS, "Settings", Icons.Filled.Settings),
}

@Composable
fun AppScaffold(widthSizeClass: WindowWidthSizeClass) {
    val nav = rememberNavController()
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
            garageVm.refresh()
        } else {
            garageVm.clear()
            val route = nav.currentDestination?.route
            if (route != null && route !in Routes.ENTRY) app.reset(Routes.SIGN_IN)
        }
    }

    // Keep the vehicle screen bound to the primary (or first) connected vehicle.
    val garage by garageVm.state.collectAsStateWithLifecycle()
    val local by localVm.state.collectAsStateWithLifecycle()
    val primary = garage.vehicles.firstOrNull { it.id == local?.primaryVehicleId } ?: garage.vehicles.firstOrNull()
    LaunchedEffect(primary?.id) { primary?.id?.let(vehicleVm::bind) }
    // Daily odometer snapshots power the Activity tab (Smartcar has no trip log).
    val vehicleUi by vehicleVm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(vehicleUi.state?.odometerKm, local != null) { com.smartgarage.android.ui.screens.logOdometer(app, vehicleUi.state, local) }

    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val showBar = Tab.entries.any { it.route == current }

    Box(Modifier.fillMaxSize().background(G.Bg), contentAlignment = Alignment.TopCenter) {
        // Phones use the full width; tablets/desktop windows get a centred, readable column.
        val maxW = if (widthSizeClass == WindowWidthSizeClass.Compact) 10_000.dp else 620.dp
        Column(Modifier.widthIn(max = maxW).fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                NavHost(
                    nav, startDestination = Routes.SPLASH,
                    enterTransition = { slideInHorizontally(tween(260)) { it / 6 } + fadeIn(tween(220)) },
                    exitTransition = { fadeOut(tween(160)) },
                    popEnterTransition = { fadeIn(tween(220)) },
                    popExitTransition = { slideOutHorizontally(tween(240)) { it / 6 } + fadeOut(tween(200)) },
                ) {
                    entryGraph(app)
                    homeGraph(app)
                    garageGraph(app)
                    locationGraph(app)
                    activityGraph(app)
                    settingsGraph(app)
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
            }
            if (showBar) BottomBar(current) { app.tab(it) }
        }
    }
}

@Composable
private fun BottomBar(current: String?, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(G.Bg).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(G.Surface).border(1.dp, G.Line, RoundedCornerShape(18.dp))
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Tab.entries.forEach { tab ->
            val sel = tab.route == current
            Column(
                Modifier.clip(RoundedCornerShape(12.dp)).clickable { if (!sel) onSelect(tab.route) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(tab.icon, tab.label, tint = if (sel) G.Amber else G.Text, modifier = Modifier.size(22.dp))
                Text(tab.label, style = MaterialTheme.typography.labelSmall, color = if (sel) G.Amber else G.Muted)
                Spacer(Modifier.height(3.dp))
                Box(Modifier.width(18.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(if (sel) G.Amber else G.Surface))
            }
        }
    }
}

/** Small helper so graphs read like a route table. */
fun NavGraphBuilder.screen(route: String, content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit) =
    composable(route) { content(it) }
