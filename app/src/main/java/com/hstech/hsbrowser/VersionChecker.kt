package com.hstech.hsbrowser

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection

object VersionChecker {

    private const val VERSION_CHECK_URL =
        "https://raw.githubusercontent.com/hop09/hbrowser-test-app/main/version.json"
    private const val FALLBACK_DOWNLOAD_URL =
        "https://github.com/hop09/hbrowser-test-app"

    data class UpdateInfo(
        val currentCode: Long,
        val currentName: String,
        val latestCode: Long,
        val latestName: String,
        val minVersionCode: Long,
        val forceUpdate: Boolean,
        val downloadUrl: String,
        val releaseNotes: String,
        val isUpdateAvailable: Boolean,
        val isRequired: Boolean,
    )

    fun getInstalledVersion(context: Context): Pair<Long, String> {
        return try {
            val pm = context.packageManager
            val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            val code = PackageInfoCompat.getLongVersionCode(pInfo)
            val name = pInfo.versionName?.takeIf { it.isNotBlank() } ?: "1.0.0"
            code to name
        } catch (_: Throwable) {
            1L to "1.0.0"
        }
    }

    fun check(context: Context): Result<UpdateInfo> {
        val (currentCode, currentName) = getInstalledVersion(context)
        var conn: HttpsURLConnection? = null
        return try {
            val url = URL(VERSION_CHECK_URL)
            require(url.protocol.equals("https", ignoreCase = true)) { "HTTPS required" }
            conn = (url.openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache, no-store")
                setRequestProperty("Pragma", "no-cache")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return Result.failure(IllegalStateException("Version check HTTP $code"))
            }
            val raw = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use {
                it.readText()
            }
            val json = JSONObject(raw)
            val latestCode = json.optLong("versionCode", currentCode)
            val latestName = json.optString("versionName", currentName)
                .takeIf { it.isNotBlank() } ?: currentName
            val minVersionCode = json.optLong("minVersionCode", 0L)
            val forceUpdate = json.optBoolean("forceUpdate", false)
            val candidateUrl = json.optString("downloadUrl", FALLBACK_DOWNLOAD_URL).trim()
            val safeDownloadUrl = if (candidateUrl.startsWith("https://")) {
                candidateUrl
            } else {
                FALLBACK_DOWNLOAD_URL
            }
            val releaseNotes = json.optString("releaseNotes", "").trim()

            val updateAvailable = latestCode > currentCode
            val required = updateAvailable && (forceUpdate || currentCode < minVersionCode)

            Result.success(
                UpdateInfo(
                    currentCode = currentCode,
                    currentName = currentName,
                    latestCode = latestCode,
                    latestName = latestName,
                    minVersionCode = minVersionCode,
                    forceUpdate = forceUpdate,
                    downloadUrl = safeDownloadUrl,
                    releaseNotes = releaseNotes,
                    isUpdateAvailable = updateAvailable,
                    isRequired = required,
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            conn?.disconnect()
        }
    }
}
