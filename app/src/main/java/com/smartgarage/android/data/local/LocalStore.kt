package com.smartgarage.android.data.local

import android.content.Context

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID

private val Context.localStore by preferencesDataStore(name = "smartgarage_local")

/** On-device record. Smartcar doesn't provide trips/expenses/service/documents, so these live here only. */
@Serializable
data class Record(
    val id: String = UUID.randomUUID().toString(),
    val kind: String,            // SERVICE, EXPENSE, DOCUMENT, PARKING, EVENT, MANUAL_VEHICLE
    val title: String,
    val category: String = "",
    val amount: Double? = null,
    val odometerKm: Double? = null,
    val date: Long = System.currentTimeMillis(),
    val notes: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
)

data class LocalState(
    val onboarded: Boolean = false,
    val signedIn: Boolean = false,
    val name: String = "",
    val email: String = "",
    val hasAccount: Boolean = false,
    val distanceUnit: String = "km",
    val tempUnit: String = "°C",
    val vehicleAlerts: Boolean = true,
    val maintenanceReminders: Boolean = true,
    val appUpdates: Boolean = false,
    val confirmCommands: Boolean = true,
    val primaryVehicleId: String? = null,
    val records: List<Record> = emptyList(),
) {
    fun of(kind: String) = records.filter { it.kind == kind }.sortedByDescending { it.date }
}

/** Local profile, preferences and records. Never sent to the backend. */
class LocalStore(private val context: Context) {

    private object K {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val SIGNED_IN = booleanPreferencesKey("signed_in")
        val NAME = stringPreferencesKey("name")
        val EMAIL = stringPreferencesKey("email")
        val PW = stringPreferencesKey("pw_hash")
        val DIST = stringPreferencesKey("dist_unit")
        val TEMP = stringPreferencesKey("temp_unit")
        val ALERTS = booleanPreferencesKey("vehicle_alerts")
        val MAINT = booleanPreferencesKey("maint_reminders")
        val UPDATES = booleanPreferencesKey("app_updates")
        val CONFIRM = booleanPreferencesKey("confirm_commands")
        val PRIMARY = stringPreferencesKey("primary_vehicle")
        val RECORDS = stringPreferencesKey("records")
    }

    private val json = Json { ignoreUnknownKeys = true }

    val state: Flow<LocalState> = context.localStore.data.map { p ->
        LocalState(
            onboarded = p[K.ONBOARDED] ?: false,
            signedIn = p[K.SIGNED_IN] ?: false,
            name = p[K.NAME].orEmpty(),
            email = p[K.EMAIL].orEmpty(),
            hasAccount = p[K.PW] != null,
            distanceUnit = p[K.DIST] ?: "km",
            tempUnit = p[K.TEMP] ?: "°C",
            vehicleAlerts = p[K.ALERTS] ?: true,
            maintenanceReminders = p[K.MAINT] ?: true,
            appUpdates = p[K.UPDATES] ?: false,
            confirmCommands = p[K.CONFIRM] ?: true,
            primaryVehicleId = p[K.PRIMARY],
            records = p[K.RECORDS]?.let { runCatching { json.decodeFromString<List<Record>>(it) }.getOrNull() } ?: emptyList(),
        )
    }.flowOn(Dispatchers.Default)

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.localStore.edit(block)
    }

    suspend fun setOnboarded() = edit { it[K.ONBOARDED] = true }

    suspend fun createAccount(name: String, email: String, password: String) = edit {
        it[K.NAME] = name.trim(); it[K.EMAIL] = email.trim(); it[K.PW] = hash(password); it[K.SIGNED_IN] = true
    }

    /** Returns true when the credentials match the account stored on this device. */
    suspend fun signIn(email: String, password: String): Boolean {
        var ok = false
        edit { p ->
            ok = p[K.EMAIL].equals(email.trim(), ignoreCase = true) && p[K.PW] == hash(password)
            if (ok) p[K.SIGNED_IN] = true
        }
        return ok
    }

    suspend fun signOut() = edit { it[K.SIGNED_IN] = false }

    /** Local accounts have no server, so "forgot password" resets the on-device account. */
    suspend fun resetAccount() = edit { it.remove(K.PW); it.remove(K.EMAIL); it.remove(K.NAME); it[K.SIGNED_IN] = false }

    suspend fun updateProfile(name: String, email: String) = edit { it[K.NAME] = name.trim(); it[K.EMAIL] = email.trim() }

    suspend fun changePassword(password: String) = edit { it[K.PW] = hash(password) }

    suspend fun setDistanceUnit(v: String) = edit { it[K.DIST] = v }
    suspend fun setTempUnit(v: String) = edit { it[K.TEMP] = v }
    suspend fun setVehicleAlerts(v: Boolean) = edit { it[K.ALERTS] = v }
    suspend fun setMaintenanceReminders(v: Boolean) = edit { it[K.MAINT] = v }
    suspend fun setAppUpdates(v: Boolean) = edit { it[K.UPDATES] = v }
    suspend fun setConfirmCommands(v: Boolean) = edit { it[K.CONFIRM] = v }
    suspend fun setPrimaryVehicle(id: String) = edit { it[K.PRIMARY] = id }

    suspend fun addRecord(r: Record) = edit { p ->
        val list = p[K.RECORDS]?.let { runCatching { json.decodeFromString<List<Record>>(it) }.getOrNull() } ?: emptyList()
        p[K.RECORDS] = json.encodeToString((list + r).takeLast(500))
    }

    suspend fun deleteRecord(id: String) = edit { p ->
        val list = p[K.RECORDS]?.let { runCatching { json.decodeFromString<List<Record>>(it) }.getOrNull() } ?: emptyList()
        p[K.RECORDS] = json.encodeToString(list.filterNot { it.id == id })
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(("smartgarage:" + s).toByteArray()).joinToString("") { "%02x".format(it) }
}
