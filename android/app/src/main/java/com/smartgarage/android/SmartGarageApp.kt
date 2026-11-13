package com.smartgarage.android

import android.app.Application
import com.smartgarage.android.data.VehicleRepository
import com.smartgarage.android.data.remote.BackendApi
import com.smartgarage.android.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * App entry point + tiny manual DI container (no Hilt, to keep the build lean and robust).
 * ViewModels pull [AppContainer] from the Application via CreationExtras.
 */
class SmartGarageApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class AppContainer(app: Application) {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settingsStore = SettingsStore(app)

    /** Kept in sync with the user's chosen backend URL so the API always hits the right host. */
    @Volatile
    var backendUrl: String = BuildConfig.BACKEND_BASE_URL
        private set

    private val api = BackendApi { backendUrl }

    val repository = VehicleRepository(api)

    init {
        appScope.launch {
            settingsStore.settings.map { it.backendUrl }.collect { url ->
                if (url.isNotBlank()) backendUrl = url
            }
        }
    }
}
