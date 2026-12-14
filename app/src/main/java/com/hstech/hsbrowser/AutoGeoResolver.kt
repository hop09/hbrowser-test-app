package com.hstech.hsbrowser

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Resolves "auto" profile fields (timezone, language, geolocation) in memory from the
 * current Android device IP without mutating or uploading profile data to the server.
 */
object AutoGeoResolver {
    data class GeoData(
        val ip: String,
        val countryCode: String,
        val timezone: String,
        val language: String,
        val languages: List<String>,
        val lat: Double?,
        val lng: Double?,
    )

    private val countryLanguages = mapOf(
        "US" to "en-US", "GB" to "en-GB", "CA" to "en-CA", "AU" to "en-AU",
        "ES" to "es-ES", "MX" to "es-MX", "AR" to "es-ES",
        "BR" to "pt-BR", "PT" to "pt-PT",
        "FR" to "fr-FR", "BE" to "fr-FR",
        "DE" to "de-DE", "AT" to "de-AT", "CH" to "de-DE",
        "IT" to "it-IT", "NL" to "nl-NL",
        "RU" to "ru-RU", "UA" to "uk-UA", "PL" to "pl-PL", "TR" to "tr-TR",
        "SA" to "ar-SA", "EG" to "ar-EG", "AE" to "ar-SA",
        "IL" to "he-IL", "IR" to "fa-IR",
        "IN" to "hi-IN", "BD" to "bn-BD", "PK" to "ur-PK",
        "TH" to "th-TH", "VN" to "vi-VN", "ID" to "id-ID", "MY" to "ms-MY",
        "CN" to "zh-CN", "TW" to "zh-TW", "HK" to "zh-TW",
        "JP" to "ja-JP", "KR" to "ko-KR", "SG" to "en-US",
    )

    fun resolveForLaunch(context: Context, profile: Profile): Profile {
        val needsTz = profile.timezoneMode == "auto"
        val needsLang = profile.languagesMode == "auto"
        val needsGeo = profile.geolocationAutoRequested()
        if (!needsTz && !needsLang && !needsGeo) {
            return profile
        }

        AppLog.log(
            context,
            "GEO",
            "Auto-detecting on current device IP (tz=$needsTz lang=$needsLang geo=$needsGeo)",
        )
        val geo = detectCurrentIp(context)
        if (geo == null) {
            AppLog.log(context, "GEO", "Auto-detect failed; falling back to synced metadata values")
            return profile
        }

        val resolvedTz = if (needsTz && geo.timezone.isNotBlank()) geo.timezone else profile.timezone
        val resolvedLang = if (needsLang && geo.language.isNotBlank()) geo.language else profile.language
        val resolvedLangs = if (needsLang && geo.languages.isNotEmpty()) geo.languages else profile.languages
        val useResolvedGeo = needsGeo && geo.lat != null && geo.lng != null

        AppLog.log(
            context,
            "GEO",
            "Auto-detected IP country=${geo.countryCode} tz=$resolvedTz lang=$resolvedLang geo=${if (useResolvedGeo) "${geo.lat},${geo.lng}" else "unchanged"}",
        )
        return profile.copy(
            timezone = resolvedTz,
            language = resolvedLang,
            languages = resolvedLangs,
            geoEnabled = if (useResolvedGeo) true else profile.geoEnabled,
            geoMode = if (useResolvedGeo) "custom" else profile.geoMode,
            geoLat = if (useResolvedGeo) geo.lat.toString() else profile.geoLat,
            geoLng = if (useResolvedGeo) geo.lng.toString() else profile.geoLng,
            geoAccuracy = if (useResolvedGeo) 30 else profile.geoAccuracy,
        )
    }

    private fun Profile.geolocationAutoRequested(): Boolean =
        geolocationMode == "auto" || geoMode == "auto"

    private fun detectCurrentIp(context: Context): GeoData? {
        fetchIpApiCo(context)?.let { return it }
        return fetchIpWhoIs(context)
    }

    private fun fetchIpApiCo(context: Context): GeoData? = runCatching {
        val json = fetchJson("https://ipapi.co/json/")
        if (json.optBoolean("error", false)) return null
        val ip = ProfileParser.optCleanString(json, "ip")
        if (ip.isBlank()) return null
        val cc = ProfileParser.optCleanString(json, "country_code").uppercase()
        val lang = countryLanguages[cc] ?: "en-US"
        val base = lang.substringBefore("-")
        GeoData(
            ip = ip,
            countryCode = cc,
            timezone = ProfileParser.optCleanString(json, "timezone"),
            language = lang,
            languages = if (base != lang) listOf(lang, base) else listOf(lang),
            lat = json.optDouble("latitude").takeIf { !it.isNaN() },
            lng = json.optDouble("longitude").takeIf { !it.isNaN() },
        )
    }.onFailure {
        AppLog.log(context, "GEO", "ipapi.co failed: ${it.javaClass.simpleName}")
    }.getOrNull()

    private fun fetchIpWhoIs(context: Context): GeoData? = runCatching {
        val json = fetchJson("https://ipwho.is/")
        if (json.has("success") && !json.optBoolean("success", true)) return null
        val ip = ProfileParser.optCleanString(json, "ip")
        if (ip.isBlank()) return null
        val cc = ProfileParser.optCleanString(json, "country_code").uppercase()
        val lang = countryLanguages[cc] ?: "en-US"
        val base = lang.substringBefore("-")
        val tzId = ProfileParser.optCleanString(json.optJSONObject("timezone"), "id")
        GeoData(
            ip = ip,
            countryCode = cc,
            timezone = tzId,
            language = lang,
            languages = if (base != lang) listOf(lang, base) else listOf(lang),
            lat = json.optDouble("latitude").takeIf { !it.isNaN() },
            lng = json.optDouble("longitude").takeIf { !it.isNaN() },
            )
    }.onFailure {
        AppLog.log(context, "GEO", "ipwho.is failed: ${it.javaClass.simpleName}")
    }.getOrNull()

    private fun fetchJson(url: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val body = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
            return JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }
}
