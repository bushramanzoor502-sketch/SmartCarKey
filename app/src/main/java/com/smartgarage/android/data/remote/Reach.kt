package com.smartgarage.android.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.URLParserException
import io.ktor.serialization.ContentConvertException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownServiceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

/**
 * Runs every backend call: off the main thread, checked before it is sent, and with failures turned into a
 * [BackendException] whose message can be shown to the user.
 */
class Reach(private val context: Context, private val baseUrl: () -> String) {

    suspend operator fun <T> invoke(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        check()
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackendException) {
            throw e
        } catch (e: Exception) {
            throw explain(e)
        }
    }

    /** Fails at once when a call can't work, instead of leaving the user waiting for a timeout. */
    private fun check() {
        val url = baseUrl().trim()
        val local = LOCAL.any { url.contains("//$it") }
        if (url.isBlank() || (url.contains("//$EMULATOR_HOST") && !onEmulator))
            throw BackendException("The app isn't connected to a server yet. Set its address in Profile, Backend connection.", "no_server")
        if (!local && !online()) throw BackendException("No internet connection. Check your Wi-Fi or mobile data.", "offline")
    }

    private fun online(): Boolean {
        val m = context.getSystemService(ConnectivityManager::class.java) ?: return true
        return m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun explain(e: Exception): Exception = when (e) {
        // These come from waiting for the answer, so the request may have arrived.
        is HttpRequestTimeoutException, is SocketTimeoutException -> BackendException("The server is taking too long to answer. Wait a moment and try again.", "timeout")
        is UnknownServiceException -> BackendException("The server address must start with https://.", "bad_address")
        is IOException -> BackendException("Can't reach the server right now. Try again in a moment.", "unreachable")
        is SerializationException, is ContentConvertException, is NoTransformationFoundException ->
            BackendException("The server sent an answer the app can't read. Check the server address.", "bad_answer")
        is URLParserException, is IllegalArgumentException -> BackendException("The server address isn't valid.", "bad_address")
        else -> e
    }

    private companion object {
        const val EMULATOR_HOST = "10.0.2.2"
        val LOCAL = listOf("localhost", "127.0.0.1", EMULATOR_HOST)
        val onEmulator = Build.FINGERPRINT.contains("generic") || Build.FINGERPRINT.contains("emulator") || Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish")
    }
}
