package com.smartgarage.android.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs every backend call: off the main thread, checked before it is sent, and with failures turned into a
 * [BackendException] whose message can be shown to the user.
 */
class Reach(private val context: Context) {

    suspend operator fun <T> invoke(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        // Fails at once when a call can't work, instead of leaving the user waiting for a timeout.
        if (!online()) throw BackendException("No internet connection. Check your Wi-Fi or mobile data.", "offline")
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw explain(e)
        }
    }

    private fun online(): Boolean {
        val m = context.getSystemService(ConnectivityManager::class.java) ?: return true
        return m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}
