package com.smartgarage.android

import android.app.Application
import com.google.firebase.appcheck.FirebaseAppCheck
import com.smartgarage.android.data.AccountRepository
import com.smartgarage.android.data.VehicleRepository
import com.smartgarage.android.data.local.LocalStore
import com.smartgarage.android.data.remote.FirebaseBackend
import com.smartgarage.android.data.remote.Reach
import com.smartgarage.android.data.settings.SettingsStore
import com.smartgarage.android.push.createNotificationChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
        // Before any other Firebase use, so every backend call can prove it comes from this app.
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(appCheckProvider())
        createNotificationChannel(this)
        container = AppContainer(this)
    }
}

class AppContainer(app: Application) {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settingsStore = SettingsStore(app)

    private val api = FirebaseBackend(appScope)

    private val reach = Reach(app)

    val repository = VehicleRepository(api, reach)

    /** Email + password account and the supported-brands catalog. */
    val accounts = AccountRepository(api, reach)

    /** On-device profile, preferences and records (not part of the backend). */
    val localStore = LocalStore(app)

    /** Tells the server about a new push token. Signed out, that happens at the next sign-in. */
    fun registerPush() { if (accounts.account.value != null) appScope.launch { api.registerPush() } }
}
