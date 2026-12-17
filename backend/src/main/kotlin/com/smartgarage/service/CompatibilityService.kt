package com.smartgarage.service

import com.smartgarage.ApiException
import com.smartgarage.BrandDto
import com.smartgarage.BrandsResponse
import com.smartgarage.CountryDto
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Which car brands Smartcar supports, per market. Reads Smartcar's public Compatibility API
 * (`/v3/compatible-vehicles`, no credentials) and caches it for 24 h, as Smartcar asks. If the API
 * can't be reached, a bundled snapshot (`resources/brands-fallback.json`) is served instead.
 */
class CompatibilityService(
    // The API answers gzip even when not asked, so decompression is required.
    private val http: HttpClient = HttpClient(CIO) {
        install(HttpTimeout) { requestTimeoutMillis = 20_000 }
        install(ContentEncoding) { gzip(); deflate() }
    },
    private val baseUrl: String = "https://compatibility.api.smartcar.com/v3/compatible-vehicles",
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val log = LoggerFactory.getLogger("compatibility")
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, Pair<Long, List<BrandDto>>>()
    private val mutex = Mutex()

    private val fallback: Map<String, List<BrandDto>> by lazy {
        val text = javaClass.getResourceAsStream("/brands-fallback.json")!!.bufferedReader().use { it.readText() }
        json.parseToJsonElement(text).jsonObject.mapValues { (_, v) -> v.jsonArray.map { json.decodeFromJsonElement<BrandDto>(it) } }
    }

    suspend fun brands(region: String): BrandsResponse {
        val r = region.uppercase()
        if (r !in REGIONS) throw ApiException(400, "invalid_region", "Region must be one of ${REGIONS.joinToString()}.")
        cache[r]?.takeIf { clock() - it.first < TTL_MS }?.let { return BrandsResponse(r, "smartcar", it.second) }
        return mutex.withLock {
            cache[r]?.takeIf { clock() - it.first < TTL_MS }?.let { return@withLock BrandsResponse(r, "smartcar", it.second) }
            val live = runCatching { fetch(r) }.onFailure { log.warn("compatibility_fetch_failed region={} {}", r, it.javaClass.simpleName) }.getOrNull()
            if (!live.isNullOrEmpty()) {
                cache[r] = clock() to live
                BrandsResponse(r, "smartcar", live)
            } else {
                BrandsResponse(r, "bundled", fallback[r].orEmpty())
            }
        }
    }

    /** Folds model-level rows into one entry per make. The make code (e.g. MERCEDES_BENZ) is the id prefix, as Connect's `make` expects. */
    private suspend fun fetch(region: String): List<BrandDto> {
        val res = http.get(baseUrl) { parameter("filter[region]", region) }
        check(res.status.isSuccess()) { "HTTP ${res.status.value}" }
        val data = json.parseToJsonElement(res.bodyAsText()).jsonObject["data"] as? JsonArray ?: return emptyList()
        data class Acc(val name: String, var lock: Boolean = false, var charge: Boolean = false, var models: Int = 0, val pts: MutableSet<String> = sortedSetOf())
        val byMake = linkedMapOf<String, Acc>()
        for (el in data) {
            val o = el as? JsonObject ?: continue
            val code = o["id"]?.jsonPrimitive?.contentOrNull?.substringBefore('-')?.takeIf { MAKE_CODE.matches(it) } ?: continue
            val a = o["attributes"] as? JsonObject ?: continue
            val acc = byMake.getOrPut(code) { Acc(a["make"]?.jsonPrimitive?.contentOrNull ?: code) }
            val commands = (a["capabilities"] as? JsonArray).orEmpty().mapNotNull { c ->
                (c as? JsonObject)?.takeIf { it["type"]?.jsonPrimitive?.contentOrNull == "command" }?.get("capability")?.jsonPrimitive?.contentOrNull
            }.toSet()
            acc.lock = acc.lock || "closure-lock" in commands
            acc.charge = acc.charge || "charge-start" in commands
            acc.models++
            a["powertrainType"]?.jsonPrimitive?.contentOrNull?.let { acc.pts += it }
        }
        return byMake.map { (code, a) -> BrandDto(code, a.name, a.lock, a.charge, a.models, a.pts.toList()) }.sortedBy { it.name.lowercase() }
    }

    fun countries(): List<CountryDto> = COUNTRIES

    companion object {
        const val TTL_MS = 24 * 60 * 60_000L
        val REGIONS = listOf("US", "CA", "EUROPE")
        val MAKE_CODE = Regex("^[A-Z][A-Z0-9_]{1,30}$")

        /** Countries Smartcar officially supports (smartcar.com/global), with the market their brand list comes from. */
        val COUNTRIES: List<CountryDto> = listOf("US" to "United States", "CA" to "Canada").map { (c, n) -> CountryDto(c, n, c) } + listOf(
            "AT" to "Austria", "BE" to "Belgium", "BG" to "Bulgaria", "HR" to "Croatia", "CY" to "Cyprus", "CZ" to "Czech Republic",
            "DK" to "Denmark", "EE" to "Estonia", "FI" to "Finland", "FR" to "France", "DE" to "Germany", "GR" to "Greece",
            "HU" to "Hungary", "IS" to "Iceland", "IE" to "Ireland", "IT" to "Italy", "LV" to "Latvia", "LT" to "Lithuania",
            "LU" to "Luxembourg", "MT" to "Malta", "NL" to "Netherlands", "NO" to "Norway", "PL" to "Poland", "PT" to "Portugal",
            "RO" to "Romania", "SK" to "Slovakia", "SI" to "Slovenia", "ES" to "Spain", "SE" to "Sweden", "CH" to "Switzerland",
            "GB" to "United Kingdom",
        ).map { (c, n) -> CountryDto(c, n, "EUROPE") }

        fun isSupportedCountry(code: String?) = code != null && COUNTRIES.any { it.code == code }
    }
}
