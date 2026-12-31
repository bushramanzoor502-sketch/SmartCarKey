package com.smartgarage.android.data.remote

import android.util.Log
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * The SmartGarage backend on Firebase: accounts (Authentication), cars and commands (the Cloud Functions in
 * `functions/`) and this phone's push token. The functions hold the Smartcar secret and find the user from
 * the ID token the SDK sends, so this client only ever sees clean DTOs.
 */
class FirebaseBackend(private val scope: CoroutineScope) {

    private val auth = FirebaseAuth.getInstance()
    private val functions by lazy { FirebaseFunctions.getInstance(REGION) }
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** The signed-in account's email, or null when signed out. Screens route to Sign in when this turns null. */
    private val _account = MutableStateFlow(auth.currentUser?.email)
    val account: StateFlow<String?> = _account.asStateFlow()

    init {
        auth.useAppLanguage()
        var last: String? = null
        auth.addAuthStateListener {
            val user = it.currentUser
            _account.value = user?.email
            if (user != null && user.uid != last) scope.launch { registerPush() }
            last = user?.uid
        }
    }

    // ---- Accounts ----

    suspend fun signUp(email: String, password: String) { auth.createUserWithEmailAndPassword(email.trim(), password).await() }

    suspend fun logIn(email: String, password: String) { auth.signInWithEmailAndPassword(email.trim(), password).await() }

    /** Stops pushes to this phone (best effort), then forgets the session. */
    suspend fun logOut() {
        val stopped = withTimeoutOrNull(5_000) { quietly { call("unregisterDevice", mapOf("fcmToken" to messaging.token.await())) } } == true
        // The server may still know the old token, so make it useless. Finishes on its own once there is a connection.
        if (!stopped) messaging.deleteToken()
        auth.signOut()
    }

    /** Signs out every other device; this one stays signed in. */
    suspend fun changePassword(current: String, new: String) { confirm(current).updatePassword(new).await() }

    /** Deletes the account: revokes Smartcar access to its cars and removes all server data. */
    suspend fun deleteAccount(password: String) {
        confirm(password).getIdToken(true).await() // The server deletes only after a fresh sign-in.
        call("deleteAccount")
        auth.signOut()
    }

    /** Emails a link that sets a new password. Never reveals whether the account exists. */
    suspend fun forgotPassword(email: String) {
        try { auth.sendPasswordResetEmail(email.trim()).await() } catch (_: FirebaseAuthInvalidUserException) { }
    }

    private suspend fun confirm(password: String): FirebaseUser {
        val user = auth.currentUser ?: throw sessionExpired()
        user.reauthenticate(EmailAuthProvider.getCredential(user.email.orEmpty(), password)).await()
        return user
    }

    // ---- Push ----

    private val messaging get() = FirebaseMessaging.getInstance()

    /** Lets the server push car updates to this phone. Runs after sign-in, at app start and when the token changes. */
    suspend fun registerPush() { quietly { call("registerDevice", mapOf("fcmToken" to messaging.token.await())) } }

    private suspend fun quietly(block: suspend () -> Unit): Boolean = try {
        block(); true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Push registration failed: ${e.javaClass.simpleName}"); false
    }

    // ---- Supported brands / countries (public) ----

    suspend fun brands(region: String): BrandsResponse = decode(call("brands", mapOf("region" to region)))
    suspend fun countries(): List<CountryDto> = decode(call("countries"))

    // ---- Cars ----

    suspend fun listVehicles(): List<VehicleSummary> = decode(call("listVehicles"))
    suspend fun getState(vehicleId: String): VehicleState = decode(call("getVehicle", mapOf("vehicleId" to vehicleId)))

    suspend fun lock(vehicleId: String) = command(vehicleId, "LOCK")
    suspend fun unlock(vehicleId: String) = command(vehicleId, "UNLOCK")
    suspend fun startCharge(vehicleId: String) = command(vehicleId, "CHARGE_START")
    suspend fun stopCharge(vehicleId: String) = command(vehicleId, "CHARGE_STOP")
    suspend fun setChargeLimit(vehicleId: String, percent: Int) = command(vehicleId, "CHARGE_LIMIT", percent)

    private suspend fun command(vehicleId: String, command: String, percent: Int? = null): CommandResult =
        decode(call("sendCommand", mapOf("vehicleId" to vehicleId, "command" to command, "percent" to percent)))

    /** Follows a PENDING command by its Smartcar execution id. */
    suspend fun commandStatus(vehicleId: String, executionId: String): CommandResult =
        decode(call("getExecution", mapOf("vehicleId" to vehicleId, "executionId" to executionId)))

    /** Revokes Smartcar access for the vehicle and removes it from this account. */
    suspend fun disconnect(vehicleId: String) { call("disconnect", mapOf("vehicleId" to vehicleId)) }

    /** Smartcar Connect, step 1: a single-use session (state + externalId, optional brand + country) for the official SDK. */
    suspend fun connectSession(make: String? = null, country: String? = null): ConnectSessionDto =
        decode(call("createConnectSession", mapOf("make" to make, "country" to country)))

    /** Smartcar Connect, step 2: the backend validates the state and links what Smartcar reports for this session. */
    suspend fun completeConnect(state: String, error: String?, errorDescription: String?): List<VehicleSummary> {
        if (error != null) Log.w(TAG, "Smartcar Connect ended with $error: ${errorDescription.orEmpty().take(300)}")
        return decode(call("linkVehicle", mapOf("state" to state, "error" to error)))
    }

    // ---- Calls ----

    /** Sends once. The SDK adds the ID token (renewing it when needed) and the App Check token. */
    private suspend fun call(name: String, data: Map<String, Any?> = emptyMap()): Any? = try {
        // Commands can wait for the car, so the limit is the functions' own.
        functions.getHttpsCallable(name).withTimeout(120, TimeUnit.SECONDS).call(data).await().getData()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The account was deleted or disabled, or its password was changed on another phone.
        val error = if (e is FirebaseAuthInvalidUserException) sessionExpired() else explain(e)
        Log.w(TAG, "$name failed: ${error.code}")
        if (error.code == "session_expired") auth.signOut()
        throw error
    }

    private inline fun <reified T> decode(data: Any?): T = json.decodeFromJsonElement(toJson(data))

    private fun toJson(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
        is List<*> -> JsonArray(v.map(::toJson))
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }

    private companion object {
        const val TAG = "FirebaseBackend"
        /** Must match REGION in functions/src/config.ts. */
        const val REGION = "us-central1"
    }
}
