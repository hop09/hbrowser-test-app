package com.hstech.hsbrowser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

class AuthExpiredException(message: String) : IllegalStateException(message)

/**
 * Backend client for hbrowser.app.
 * Strictly prohibits profile metadata/sync POST uploads so desktop profiles are never overwritten.
 */
class ApiClient(context: Context) {
    private val appContext = context.applicationContext
    private val store = SecureStore(appContext)
    private val apiBase = "https://hbrowser.app"
    private val authBase = "$apiBase/api/auth"

    var token: String?
        get() = store.getString("token")
        private set(value) {
            if (value.isNullOrBlank()) store.remove("token") else store.putString("token", value)
        }

    var user: JSONObject?
        get() = store.getString("user")?.let { runCatching { JSONObject(it) }.getOrNull() }
        private set(value) {
            if (value == null) store.remove("user") else store.putString("user", value.toString())
        }

    val isLoggedIn: Boolean get() = !token.isNullOrBlank()

    val userLabel: String
        get() {
            val u = user ?: return "HS User"
            return ProfileParser.optCleanString(u, "name")
                .ifBlank { ProfileParser.optCleanString(u, "username") }
                .ifBlank { ProfileParser.optCleanString(u, "email") }
                .ifBlank { "HS User" }
        }

    val userHandle: String
        get() {
            val u = user ?: return ""
            return ProfileParser.optCleanString(u, "username")
                .ifBlank { ProfileParser.optCleanString(u, "email") }
        }

    fun logout() {
        token = null
        user = null
        store.remove("profiles_cache_raw")
        store.remove("profiles_cache")
    }

    fun login(username: String, password: String): JSONObject {
        val body = JSONObject().put("username", username).put("password", password)
        val data = request("POST", "$authBase/login", body, auth = false)
        token = ProfileParser.optCleanString(data, "token").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Login token missing")
        user = data.optJSONObject("user")
        return data
    }

    fun register(username: String, email: String, password: String): JSONObject {
        val body = JSONObject().put("username", username).put("email", email).put("password", password)
        return request("POST", "$authBase/register", body, auth = false)
    }

    fun loadProfiles(): List<Profile> {
        val rawRemotes = JSONArray()
        val parsed = mutableListOf<Profile>()
        var page = 1
        var hasMore = true
        while (hasMore) {
            val result = request("GET", "$apiBase/api/profiles?page=$page&per_page=50", null, auth = true)
            val data: JSONArray = when {
                result.optJSONArray("data") != null -> result.optJSONArray("data")!!
                result.optJSONArray("profiles") != null -> result.optJSONArray("profiles")!!
                else -> JSONArray()
            }
            for (i in 0 until data.length()) {
                data.optJSONObject(i)?.let { item ->
                    rawRemotes.put(item)
                    parsed += ProfileParser.fromRemote(item)
                }
            }
            hasMore = result.optBoolean("has_more", false) ||
                (result.optInt("current_page", page) < result.optInt("last_page", page))
            page++
            if (page > 100) break
        }
        store.putString("profiles_cache_raw", rawRemotes.toString())
        return parsed
    }

    fun cachedProfiles(): List<Profile> {
        val raw = store.getString("profiles_cache_raw")
            ?: store.getString("profiles_cache")
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { ProfileParser.fromRemote(arr.getJSONObject(it)) }
        }.getOrElse { emptyList() }
    }

    data class ProfileSyncBundle(
        val cookies: JSONArray?,
        val bookmarks: List<BookmarkItem>,
        val hasBookmarksFile: Boolean,
    )

    fun syncDataForProfile(profile: Profile): ProfileSyncBundle {
        AppLog.log(appContext, "SYNC", "syncDataForProfile start profileId=${profile.id} name=${profile.name}")
        val cloudBundle = downloadProfileSyncData(profile.id)
        val cookies = cloudBundle?.cookies ?: run {
            val fallback = profile.rawObject().optJSONArray("cookies") ?: JSONArray()
            AppLog.log(appContext, "COOKIES", "Cloud cookies unavailable; using metadata fallback count=${fallback.length()}")
            fallback
        }
        val bookmarks = when {
            cloudBundle != null && cloudBundle.bookmarks.isNotEmpty() -> cloudBundle.bookmarks
            else -> BookmarkParser.fromMetadata(profile.rawObject())
        }
        AppLog.log(appContext, "SYNC", "Sync bundle ready cookies=${cookies.length()} bookmarks=${bookmarks.size}")
        return ProfileSyncBundle(cookies, bookmarks, cloudBundle?.hasBookmarksFile == true)
    }

    fun cookiesForProfile(profile: Profile): JSONArray = syncDataForProfile(profile).cookies ?: JSONArray()

    fun downloadProfileCookies(profileId: String): JSONArray? = downloadProfileSyncData(profileId)?.cookies

    fun downloadProfileSyncData(profileId: String): ProfileSyncBundle? {
        val authToken = token
        AppLog.log(appContext, "COOKIES", "downloadProfileSyncData start profileId=$profileId tokenPresent=${!authToken.isNullOrBlank()}")
        if (authToken.isNullOrBlank()) {
            AppLog.log(appContext, "COOKIES", "downloadProfileSyncData stopped: token missing")
            return null
        }
        val conn = (URL("$apiBase/api/profiles/${enc(profileId)}/sync").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20000
            readTimeout = 60000
            setRequestProperty("Accept", "application/zip")
            setRequestProperty("Authorization", "Bearer $authToken")
        }
        try {
            AppLog.log(appContext, "COOKIES", "Sync package request sent")
            val code = conn.responseCode
            AppLog.log(appContext, "COOKIES", "Sync package response code=$code")
            if (code == 401) {
                throw AuthExpiredException("Session expired (401). Please sign in again.")
            }
            if (code == 404) {
                AppLog.log(appContext, "COOKIES", "Sync package not found (404)")
                return null
            }
            if (code !in 200..299) {
                AppLog.log(appContext, "COOKIES", "Sync package request failed code=$code")
                return null
            }
            var scanned = 0
            var parsedCookies: JSONArray? = null
            var cookiesHandled = false
            var primaryBookmarks: List<BookmarkItem>? = null
            var backupBookmarks: List<BookmarkItem>? = null

            ZipInputStream(conn.inputStream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    scanned++
                    val name = entry.name.replace('\\', '/')
                    if (scanned <= 20) {
                        AppLog.log(appContext, "COOKIES", "Zip entry $scanned: $name size=${entry.size}")
                    }
                    when (name) {
                        "cookies.json", "Default/cookies.json" -> {
                            cookiesHandled = true
                            val bytes = readZipEntry(zip, 8 * 1024 * 1024)
                            AppLog.log(appContext, "COOKIES", "cookies.json found entry=$name bytes=${bytes.size}")
                            val text = bytes.toString(StandardCharsets.UTF_8)
                            val parsed = runCatching { JSONArray(text) }
                            parsed.onSuccess {
                                parsedCookies = it
                                AppLog.log(appContext, "COOKIES", "cookies.json parsed count=${it.length()}")
                            }
                            parsed.onFailure {
                                AppLog.log(appContext, "COOKIES", "cookies.json parse failed: ${it.javaClass.simpleName}: ${it.message}")
                            }
                        }
                        "Bookmarks", "Default/Bookmarks" -> {
                            val bytes = readZipEntry(zip, 4 * 1024 * 1024)
                            primaryBookmarks = BookmarkParser.fromChromiumBytes(bytes)
                            AppLog.log(appContext, "SYNC", "Bookmarks found entry=$name count=${primaryBookmarks?.size ?: 0}")
                        }
                        "Bookmarks.bak", "Default/Bookmarks.bak" -> {
                            if (primaryBookmarks == null) {
                                val bytes = readZipEntry(zip, 4 * 1024 * 1024)
                                backupBookmarks = BookmarkParser.fromChromiumBytes(bytes)
                                AppLog.log(appContext, "SYNC", "Bookmarks.bak parsed entry=$name count=${backupBookmarks?.size ?: 0}")
                            }
                        }
                    }
                    if (cookiesHandled && primaryBookmarks != null) break
                    entry = zip.nextEntry
                }
            }
            if (!cookiesHandled) {
                AppLog.log(appContext, "COOKIES", "cookies.json not found in sync zip scanned=$scanned")
            }
            val finalBookmarks = primaryBookmarks ?: backupBookmarks ?: emptyList()
            return ProfileSyncBundle(
                cookies = parsedCookies,
                bookmarks = finalBookmarks,
                hasBookmarksFile = primaryBookmarks != null || backupBookmarks != null,
            )
        } finally {
            conn.disconnect()
            AppLog.log(appContext, "COOKIES", "Sync package connection closed")
        }
    }

    fun deleteProfile(profileId: String): Boolean {
        request("DELETE", "$apiBase/api/profiles/${enc(profileId)}", null, auth = true)
        return true
    }

    fun shareProfile(profileId: String, username: String, permission: String = "read"): Boolean {
        val body = JSONObject()
            .put("username", username.trim())
            .put("permission", if (permission == "write") "write" else "read")
        request("POST", "$apiBase/api/profiles/${enc(profileId)}/share", body, auth = true)
        return true
    }

    fun unshareProfile(profileId: String, username: String): Boolean {
        val body = JSONObject().put("username", username.trim())
        request("DELETE", "$apiBase/api/profiles/${enc(profileId)}/share", body, auth = true)
        return true
    }

    private fun request(method: String, url: String, body: JSONObject?, auth: Boolean): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20000
            readTimeout = 30000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
            if (auth) token?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).use { r -> r.readText() } } ?: ""
            val json = if (text.isBlank()) JSONObject() else runCatching { JSONObject(text) }.getOrElse { JSONObject().put("raw", text) }
            if (code == 401) {
                val message = ProfileParser.optCleanString(json, "error")
                    .ifBlank { ProfileParser.optCleanString(json, "message") }
                    .ifBlank { "Session expired (401). Please sign in again." }
                throw AuthExpiredException(message)
            }
            if (code !in 200..299) {
                val message = ProfileParser.optCleanString(json, "error")
                    .ifBlank { ProfileParser.optCleanString(json, "message") }
                    .ifBlank { "Request failed ($code)" }
                throw IllegalStateException(message)
            }
            return json
        } finally {
            conn.disconnect()
        }
    }

    private fun readZipEntry(zip: ZipInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zip.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) throw IllegalStateException("cookies.json is too large")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
