package com.smartgarage

import java.io.File

/**
 * Loads configuration from environment variables, falling back to a local `.env` file
 * (gitignored). The Smartcar client secret must live here on the server — never in the app.
 */
object Config {

    private val dotenv: Map<String, String> by lazy { loadDotEnv() }

    val clientId: String get() = require("SMARTCAR_CLIENT_ID")
    val clientSecret: String get() = require("SMARTCAR_CLIENT_SECRET")

    val port: Int get() = (optional("PORT") ?: "8080").toIntOrNull() ?: 8080
    val unitSystem: String get() = (optional("SC_UNIT_SYSTEM") ?: "metric").lowercase()

    /** "simulated" | "live" | "all" — which vehicles to surface from /connections. */
    val vehicleMode: String get() = (optional("SC_VEHICLE_MODE") ?: "simulated").lowercase()

    /**
     * Shared key the Android app must send as `X-App-Key` on every /api request.
     * Required whenever real (live) vehicles are reachable, because the API can unlock cars.
     */
    val appApiKey: String? get() = optional("APP_API_KEY")

    fun validateOrThrow() {
        val missing = listOf("SMARTCAR_CLIENT_ID", "SMARTCAR_CLIENT_SECRET").filter { optional(it).isNullOrBlank() }
        if (missing.isNotEmpty()) {
            throw IllegalStateException(
                "Missing Smartcar credentials: ${missing.joinToString()}. " +
                    "Copy backend/.env.example to backend/.env and fill them in, " +
                    "or set them as environment variables."
            )
        }
        if (vehicleMode != "simulated" && appApiKey.isNullOrBlank()) {
            throw IllegalStateException(
                "APP_API_KEY is required when SC_VEHICLE_MODE=$vehicleMode (live vehicles can be unlocked). " +
                    "Set it to a long random string and put the same value in the app's local.properties."
            )
        }
    }

    private fun optional(key: String): String? =
        System.getenv(key)?.takeIf { it.isNotBlank() } ?: dotenv[key]?.takeIf { it.isNotBlank() }

    private fun require(key: String): String =
        optional(key) ?: throw IllegalStateException("Missing required configuration: $key")

    private fun loadDotEnv(): Map<String, String> {
        // Look for .env in CWD and in the backend module root.
        val candidates = listOf(File(".env"), File("backend/.env"), File("../.env"))
        val file = candidates.firstOrNull { it.exists() } ?: return emptyMap()
        return file.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }
            .associate { line ->
                val idx = line.indexOf('=')
                val k = line.substring(0, idx).trim()
                var v = line.substring(idx + 1).trim()
                if (v.length >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
                    v = v.substring(1, v.length - 1)
                }
                k to v
            }
    }
}
