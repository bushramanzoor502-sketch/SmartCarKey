package com.smartgarage.android.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Intent
import android.net.Uri
import com.smartgarage.android.data.settings.ThemeMode
import com.smartgarage.android.ui.components.MessageState
import com.smartgarage.android.ui.connect.ConnectScreen
import com.smartgarage.android.ui.garage.GarageScreen
import com.smartgarage.android.ui.garage.GarageViewModel
import com.smartgarage.android.ui.settings.SettingsScreen
import com.smartgarage.android.ui.settings.SettingsViewModel
import com.smartgarage.android.ui.vehicle.VehicleScreen
import com.smartgarage.android.ui.vehicle.VehicleViewModel
import kotlinx.coroutines.launch

private enum class TopTab(val label: String, val icon: ImageVector) {
    GARAGE("Garage", Icons.Filled.DirectionsCar),
    CONNECT("Add", Icons.Filled.AddCircle),
    SETTINGS("Settings", Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    widthSizeClass: WindowWidthSizeClass,
    onThemeModeResolved: (ThemeMode) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    fun showMessage(msg: String) { scope.launch { snackbarHostState.showSnackbar(msg) } }

    val garageVm: GarageViewModel = viewModel(factory = GarageViewModel.Factory)
    val vehicleVm: VehicleViewModel = viewModel(factory = VehicleViewModel.Factory)
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)

    val garageState by garageVm.state.collectAsStateWithLifecycle()
    val vehicleUi by vehicleVm.ui.collectAsStateWithLifecycle()
    val settings by settingsVm.settings.collectAsStateWithLifecycle()

    // Propagate theme preference upward for the top-level theme wrapper.
    LaunchedEffect(settings?.themeMode) { settings?.themeMode?.let(onThemeModeResolved) }

    // One-shot command messages -> snackbar.
    LaunchedEffect(Unit) {
        vehicleVm.messages.collect { showMessage(it) }
    }

    var currentTab by rememberSaveable { mutableStateOf(TopTab.GARAGE) }
    var selectedVehicleId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedVehicleId) {
        selectedVehicleId?.let { vehicleVm.bind(it) }
    }

    val isExpanded = widthSizeClass == WindowWidthSizeClass.Expanded
    val useRail = widthSizeClass != WindowWidthSizeClass.Compact

    // In single-pane modes, a selected vehicle shows a detail screen with a back button.
    val showingDetailSinglePane = currentTab == TopTab.GARAGE && selectedVehicleId != null && !isExpanded
    BackHandler(enabled = showingDetailSinglePane) { selectedVehicleId = null }

    val title = when {
        showingDetailSinglePane -> vehicleUi.state?.displayName ?: "Vehicle"
        currentTab == TopTab.GARAGE -> "Garage"
        currentTab == TopTab.CONNECT -> "Add a vehicle"
        else -> "Settings"
    }

    fun openLocation(lat: Double, lon: Double) {
        val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(Vehicle)")
        val intent = Intent(Intent.ACTION_VIEW, uri)
        runCatching { ContextCompat.startActivity(context, intent, null) }
            .onFailure { showMessage("No map app available") }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (showingDetailSinglePane) {
                        IconButton(onClick = { selectedVehicleId = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!useRail) {
                NavigationBar {
                    TopTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab; if (tab != TopTab.GARAGE) selectedVehicleId = null },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Row(Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(Modifier.fillMaxHeight()) {
                    TopTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab; if (tab != TopTab.GARAGE) selectedVehicleId = null },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }

            Box(Modifier.fillMaxSize()) {
                when (currentTab) {
                    TopTab.GARAGE -> GarageTab(
                        isExpanded = isExpanded,
                        garageState = garageState,
                        vehicleUi = vehicleUi,
                        selectedVehicleId = selectedVehicleId,
                        contentPadding = innerPadding,
                        onSelect = { selectedVehicleId = it.id },
                        onRefreshGarage = garageVm::refresh,
                        onRefreshVehicle = vehicleVm::refresh,
                        onLock = vehicleVm::lock,
                        onUnlock = vehicleVm::unlock,
                        onStartCharge = vehicleVm::startCharge,
                        onStopCharge = vehicleVm::stopCharge,
                        onSetChargeLimit = vehicleVm::setChargeLimit,
                        onOpenLocation = ::openLocation,
                    )

                    TopTab.CONNECT -> ConnectScreen(
                        onConnected = garageVm::refresh,
                        onMessage = ::showMessage,
                        contentPadding = innerPadding,
                    )

                    TopTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        onBackendUrlChange = { settingsVm.setBackendUrl(it); garageVm.refresh() },
                        onThemeChange = settingsVm::setThemeMode,
                        onMessage = ::showMessage,
                        contentPadding = innerPadding,
                    )
                }
            }
        }
    }
}

@Composable
private fun GarageTab(
    isExpanded: Boolean,
    garageState: com.smartgarage.android.ui.garage.GarageUiState,
    vehicleUi: com.smartgarage.android.ui.vehicle.VehicleUiState,
    selectedVehicleId: String?,
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
    onSelect: (com.smartgarage.android.data.remote.VehicleSummary) -> Unit,
    onRefreshGarage: () -> Unit,
    onRefreshVehicle: () -> Unit,
    onLock: () -> Unit,
    onUnlock: () -> Unit,
    onStartCharge: () -> Unit,
    onStopCharge: () -> Unit,
    onSetChargeLimit: (Int) -> Unit,
    onOpenLocation: (Double, Double) -> Unit,
) {
    if (isExpanded) {
        // Two-pane list + detail for tablets / unfolded foldables / desktop windows.
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(380.dp).fillMaxHeight()) {
                GarageScreen(
                    state = garageState,
                    selectedVehicleId = selectedVehicleId,
                    onVehicleClick = onSelect,
                    onRefresh = onRefreshGarage,
                    contentPadding = contentPadding,
                )
            }
            VerticalDivider()
            Box(Modifier.fillMaxSize()) {
                if (selectedVehicleId == null) {
                    MessageState(
                        title = "Select a vehicle",
                        body = "Pick a vehicle from your garage to see its status and send commands.",
                        icon = Icons.Filled.DirectionsCar,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    VehicleScreen(
                        ui = vehicleUi,
                        onRefresh = onRefreshVehicle,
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
    } else {
        // Single pane: list, or detail when a vehicle is selected.
        if (selectedVehicleId == null) {
            GarageScreen(
                state = garageState,
                selectedVehicleId = null,
                onVehicleClick = onSelect,
                onRefresh = onRefreshGarage,
                contentPadding = contentPadding,
            )
        } else {
            VehicleScreen(
                ui = vehicleUi,
                onRefresh = onRefreshVehicle,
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
