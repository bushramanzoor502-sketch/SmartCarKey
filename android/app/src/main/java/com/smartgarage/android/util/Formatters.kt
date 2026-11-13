package com.smartgarage.android.util

import java.util.Locale
import kotlin.math.roundToInt

object Formatters {

    fun percent(value: Double?): String =
        value?.let { "${it.roundToInt()}%" } ?: "—"

    fun distanceKm(valueKm: Double?): String =
        valueKm?.let { String.format(Locale.US, "%,d km", it.roundToInt()) } ?: "—"

    fun rangeKm(valueKm: Double?): String =
        valueKm?.let { "${it.roundToInt()} km" } ?: "—"

    fun pressure(kpa: Double?): String {
        if (kpa == null) return "—"
        val psi = kpa * 0.1450377
        return String.format(Locale.US, "%.0f kPa · %.1f psi", kpa, psi)
    }

    fun coordinates(lat: Double?, lon: Double?): String {
        if (lat == null || lon == null) return "—"
        return String.format(Locale.US, "%.5f, %.5f", lat, lon)
    }

    fun titleCase(raw: String?): String {
        if (raw.isNullOrBlank()) return "—"
        return raw.lowercase()
            .replace('_', ' ')
            .split(' ')
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }
}
