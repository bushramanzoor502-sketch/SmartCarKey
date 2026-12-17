package com.smartgarage

import java.io.File

/**
 * Loads configuration from environment variables, falling back to a local `.env` file
 * (gitignored). The Smartcar client secret must live here on the server — never in the app.
 */
object Config {

    private val dotenv: Map<String, String> by lazy { loadDotEnv() }

    /** M2M API credential used to obtain application access tokens. */
    val clientId: String get() = require("SMARTCAR_CLIENT_ID")
    val clientSecret: String get() = require("SMARTCAR_CLIENT_SECRET")
    /** Existing OAuth client ID used by the Smartcar Connect flow. */
    val connectClientId: String? get() = optional("SMARTCAR_CONNECT_CLIENT_ID")

    val port: Int get() = (optional("PORT") ?: "8080").toIntOrNull() ?: 8080
    val unitSystem: String get() = (optional("SC_UNIT_SYSTEM") ?: "metric").lowercase()

    /** "simulated" | "live" | "all" — which vehicles to surface from /connections. */
    val vehicleMode: String get() = (optional("SC_VEHICLE_MODE") ?: "simulated").lowercase()

    /**
     * Shared key the Android app must send as `X-App-Key` on every /api request.
     * Required whenever real (live) vehicles are reachable, because the API can unlock cars.
     */
    val appApiKey: String? get() = optional("APP_API_KEY")

    /** Must be registered in the Smartcar Dashboard. */
    val redirectUri: String
        get() = optional("SMARTCAR_REDIRECT_URI")
            ?: connectClientId?.let { "sc$it://oauth" }
            ?: ""
    /** Smartcar Connect mode: live or simulated (Smartcar's Vehicle Simulator). Defaults from SC_VEHICLE_MODE. */
    val connectMode: String get() = (optional("SMARTCAR_MODE") ?: if (vehicleMode == "simulated") "simulated" else "live").lowercase()
    /** Application Management Token: verifies webhook signatures (optional). */
    val managementToken: String? get() = optional("SMARTCAR_MANAGEMENT_TOKEN")
    /** Signs the app's account sessions (at least 32 random bytes). */
    val jwtSecret: String get() = optional("JWT_SECRET") ?: ""
    val dbPath: String get() = optional("DB_PATH") ?: "./data/smartgarage"
    /**
     * Production database (e.g. Neon Postgres): `postgresql://user:pass@host/db?sslmode=require` as the
     * dashboard shows it, or a `jdbc:postgresql://...` URL. When unset, a local H2 file at DB_PATH is used.
     */
    val databaseUrl: String? get() = optional("DATABASE_URL")
    /** Password-reset emails via Resend (optional). Both must be set, or "Forgot password" is turned off. */
    val resendApiKey: String? get() = optional("RESEND_API_KEY")
    val emailFrom: String? get() = optional("EMAIL_FROM")

    fun validateOrThrow() {
        val missing = listOf("SMARTCAR_CLIENT_ID", "SMARTCAR_CLIENT_SECRET").filter { optional(it).isNullOrBlank() }
        if (missing.isNotEmpty()) {
            throw IllegalStateException(
                "Missing Smartcar credentials: ${missing.joinToString()}. " +
                    "Copy backend/.env.example to backend/.env and fill them in, " +
                    "or set them as environment variables."
            )
        }
        if (jwtSecret.toByteArray().size < 32) {
            throw IllegalStateException("JWT_SECRET must be at least 32 random bytes (it signs the app's account sessions). Add it to backend/.env.")
        }
        if (connectMode !in setOf("live", "simulated")) throw IllegalStateException("SMARTCAR_MODE must be live or simulated.")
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
