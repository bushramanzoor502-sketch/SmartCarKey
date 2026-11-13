package com.smartgarage.android.ui.garage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartgarage.android.data.remote.VehicleSummary
import com.smartgarage.android.ui.components.LoadingState
import com.smartgarage.android.ui.components.MessageState
import com.smartgarage.android.ui.components.StatusChip

@Composable
fun GarageScreen(
    state: GarageUiState,
    selectedVehicleId: String?,
    onVehicleClick: (VehicleSummary) -> Unit,
    onRefresh: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        when {
            state.loading -> LoadingState(Modifier.align(Alignment.Center), "Loading your garage…")

            state.error != null && state.vehicles.isEmpty() -> MessageState(
                title = "Can't reach the backend",
                body = state.error + "\n\nMake sure the SmartGarage backend is running and the URL in Settings is reachable from this device.",
                icon = Icons.Filled.Refresh,
                modifier = Modifier.align(Alignment.Center),
                action = { RetryButton(onRefresh) },
            )

            state.vehicles.isEmpty() -> MessageState(
                title = "No vehicles connected",
                body = "No vehicles are connected to your Smartcar application yet. Add one from the Connect tab, or create a Simulated vehicle in your Smartcar dashboard.",
                icon = Icons.Filled.DirectionsCar,
                modifier = Modifier.align(Alignment.Center),
                action = { RetryButton(onRefresh) },
            )

            else -> LazyVerticalGrid(
                // Adaptive: 1 column on a phone, more as width grows (tablets/foldables/desktop).
                columns = GridCells.Adaptive(minSize = 320.dp),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = contentPadding.calculateTopPadding() + 12.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(state.vehicles, key = { it.id }) { vehicle ->
                    VehicleCard(
                        vehicle = vehicle,
                        selected = vehicle.id == selectedVehicleId,
                        onClick = { onVehicleClick(vehicle) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RetryButton(onRefresh: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { onRefresh() },
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("Retry", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun VehicleCard(
    vehicle: VehicleSummary,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = if (selected) 6.dp else 2.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(18.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            ) {
                Icon(
                    imageVector = if (vehicle.isEv) Icons.Filled.ElectricCar else Icons.Filled.DirectionsCar,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(14.dp).size(30.dp),
                )
            }
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    vehicle.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vehicle.powertrainType?.let { StatusChip(text = it.uppercase()) }
                    when {
                        vehicle.mode.equals("simulated", true) ->
                            StatusChip(text = "SIMULATED", tint = MaterialTheme.colorScheme.secondary)
                        vehicle.mode.equals("live", true) ->
                            StatusChip(text = "LIVE", tint = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }
    }
}
