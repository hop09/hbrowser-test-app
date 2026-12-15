package com.hstech.hsbrowser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

class AuthExpiredException(message: String) : IllegalStateException(message)

/**
 * Backend client for hbrowser.app with encrypted multi-account switching.
 * Profile launches are strictly read-only; only explicit user profile creation
 * uploads a desktop-compatible profile definition.
 */
class ApiClient(context: Context) {
    private val appContext = context.applicationContext
    private val store = SecureStore(appContext)
    private val apiBase = "https://hbrowser.app"
    private val authBase = "$apiBase/api/auth"

    data class SavedAccount(
        val key: String,
        val username: String,
        val email: String,
        val displayName: String,
        val token: String,
        val userJson: String,
        val profilesCacheJson: String = "[]",
        val lastActiveAt: Long = System.currentTimeMillis(),
    ) {
        val label: String
            get() = displayName.ifBlank { username }.ifBlank { email }.ifBlank { "HS User" }

        val handle: String
            get() = username.ifBlank { email }

        val initial: String
            get() = label.firstOrNull()?.uppercase() ?: "H"
    }

    init {
        migrateLegacySessionIfNeeded()
    }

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

    fun activeAccountKey(): String? = store.getString(KEY_ACTIVE_ACCOUNT)

    fun getSavedAccounts(): List<SavedAccount> {
        val activeKey = activeAccountKey()
        val list = readSavedAccountsMutable()
        return list.sortedWith(
            compareByDescending<SavedAccount> { it.key == activeKey }
                .thenByDescending { it.lastActiveAt },
        )
    }

    fun switchAccount(key: String): Boolean {
        val list = readSavedAccountsMutable()
        val idx = list.indexOfFirst { it.key == key }
        if (idx < 0) return false
        val target = list[idx].copy(lastActiveAt = System.currentTimeMillis())
        list[idx] = target
        writeSavedAccounts(list)
        applyActiveSession(target)
        return true
    }

    fun removeAccount(key: String): Boolean {
        val list = readSavedAccountsMutable()
        val removed = list.removeAll { it.key == key }
        if (!removed) return false
        writeSavedAccounts(list)
        if (activeAccountKey() == key) {
            val fallback = list.maxByOrNull { it.lastActiveAt }
            if (fallback != null) {
                applyActiveSession(fallback)
            } else {
                clearActiveSession()
            }
        }
        return true
    }

    /** Logs out of only the active account; switches to another saved account if available. */
    fun logoutCurrentAccount(): SavedAccount? {
        val activeKey = activeAccountKey()
        val list = readSavedAccountsMutable()
        if (!activeKey.isNullOrBlank()) {
            list.removeAll { it.key == activeKey }
            writeSavedAccounts(list)
        }
        val next = list.maxByOrNull { it.lastActiveAt }
        if (next != null) {
            applyActiveSession(next)
            return next
        }
        clearActiveSession()
        return null
    }

    fun logout() {
        logoutCurrentAccount()
    }

    fun logoutAll() {
        store.remove(KEY_SAVED_ACCOUNTS)
        clearActiveSession()
    }

    fun login(username: String, password: String): JSONObject {
        val body = JSONObject().put("username", username).put("password", password)
        val data = request("POST", "$authBase/login", body, auth = false)
        val newToken = ProfileParser.optCleanString(data, "token").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Login token missing")
        val newUser = data.optJSONObject("user") ?: JSONObject().put("username", username)
        val key = deriveAccountKey(newUser, username)

        val list = readSavedAccountsMutable()
        val existingIdx = list.indexOfFirst { it.key == key }
        val existingCache = if (existingIdx >= 0) list[existingIdx].profilesCacheJson else "[]"
        val account = SavedAccount(
            key = key,
            username = ProfileParser.optCleanString(newUser, "username").ifBlank { username.trim() },
            email = ProfileParser.optCleanString(newUser, "email"),
            displayName = ProfileParser.optCleanString(newUser, "name"),
            token = newToken,
            userJson = newUser.toString(),
            profilesCacheJson = existingCache,
            lastActiveAt = System.currentTimeMillis(),
        )
        if (existingIdx >= 0) {
            list[existingIdx] = account
        } else {
            list += account
        }
        writeSavedAccounts(list)
        applyActiveSession(account)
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
        val rawStr = rawRemotes.toString()
        store.putString("profiles_cache_raw", rawStr)
        updateActiveAccountProfilesCache(rawStr)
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
        val cloudBundle = downloadProfileSyncData(profile.id)
        val cookies = cloudBundle?.cookies ?: (profile.rawObject().optJSONArray("cookies") ?: JSONArray())
        val bookmarks = when {
            cloudBundle != null && cloudBundle.bookmarks.isNotEmpty() -> cloudBundle.bookmarks
            else -> BookmarkParser.fromMetadata(profile.rawObject())
        }
        return ProfileSyncBundle(cookies, bookmarks, cloudBundle?.hasBookmarksFile == true)
    }

    fun cookiesForProfile(profile: Profile): JSONArray = syncDataForProfile(profile).cookies ?: JSONArray()

    fun downloadProfileCookies(profileId: String): JSONArray? = downloadProfileSyncData(profileId)?.cookies

    fun downloadProfileSyncData(profileId: String): ProfileSyncBundle? {
        val authToken = token
        if (authToken.isNullOrBlank()) return null
        val targetUrl = "$apiBase/api/profiles/${enc(profileId)}/sync"
        val url = URL(targetUrl)
        require(url.protocol.equals("https", ignoreCase = true)) { "HTTPS required" }
        val conn = (url.openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20000
            readTimeout = 60000
            useCaches = false
            setRequestProperty("Cache-Control", "no-store")
            setRequestProperty("Accept", "application/zip")
            setRequestProperty("Authorization", "Bearer $authToken")
        }
        try {
            val code = conn.responseCode
            if (code == 401) {
                throw AuthExpiredException("Session expired (401). Please sign in again.")
            }
            if (code == 404 || code !in 200..299) {
                return null
            }
            var parsedCookies: JSONArray? = null
            var cookiesHandled = false
            var primaryBookmarks: List<BookmarkItem>? = null
            var backupBookmarks: List<BookmarkItem>? = null

            ZipInputStream(conn.inputStream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    when (name) {
                        "cookies.json", "Default/cookies.json" -> {
                            cookiesHandled = true
                            val bytes = readZipEntry(zip, 8 * 1024 * 1024)
                            val text = bytes.toString(StandardCharsets.UTF_8)
                            parsedCookies = runCatching { JSONArray(text) }.getOrNull()
                        }
                        "Bookmarks", "Default/Bookmarks" -> {
                            val bytes = readZipEntry(zip, 4 * 1024 * 1024)
                            primaryBookmarks = BookmarkParser.fromChromiumBytes(bytes)
                        }
                        "Bookmarks.bak", "Default/Bookmarks.bak" -> {
                            if (primaryBookmarks == null) {
                                val bytes = readZipEntry(zip, 4 * 1024 * 1024)
                                backupBookmarks = BookmarkParser.fromChromiumBytes(bytes)
                            }
                        }
                    }
                    if (cookiesHandled && primaryBookmarks != null) break
                    entry = zip.nextEntry
                }
            }
            val finalBookmarks = primaryBookmarks ?: backupBookmarks ?: emptyList()
            return ProfileSyncBundle(
                cookies = parsedCookies,
                bookmarks = finalBookmarks,
                hasBookmarksFile = primaryBookmarks != null || backupBookmarks != null,
            )
        } finally {
            conn.disconnect()
        }
    }

    data class CreateProfileInput(
        val name: String,
        val osPreset: String = "windows", // "windows" | "macos" | "linux"
        val startUrl: String = "https://www.google.com",
        val tags: List<String> = emptyList(),
        val notes: String = "",
        val proxyEnabled: Boolean = false,
        val proxyType: String = "http",
        val proxyHost: String = "",
        val proxyPort: String = "",
        val proxyUsername: String = "",
        val proxyPassword: String = "",
    )

    fun createProfile(input: CreateProfileInput): Profile {
        val cleanName = input.name.trim()
        require(cleanName.isNotEmpty()) { "Profile name is required" }
        if (input.proxyEnabled) {
            require(input.proxyHost.trim().isNotEmpty() && input.proxyPort.trim().isNotEmpty()) {
                "Proxy host and port are required when proxy is enabled"
            }
        }
        val safeStartUrl = normalizeStartUrl(input.startUrl)
        val id = UUID.randomUUID().toString()
        val nowIso = isoUtcNow()
        val rng = SecureRandom()

        val (platform, ua, webglVendor, webglRenderer) = when (input.osPreset.lowercase(Locale.US)) {
            "macos", "mac" -> arrayOf(
                "MacIntel",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
                "Apple Inc.",
                "Apple M2",
            )
            "linux" -> arrayOf(
                "Linux x86_64",
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36",
                "Google Inc. (AMD)",
                "ANGLE (AMD, AMD Radeon Graphics, OpenGL 4.6)",
            )
            else -> arrayOf(
                "Win32",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
                "Google Inc. (NVIDIA)",
                "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)",
            )
        }
        val screens = arrayOf(1920 to 1080, 1536 to 864, 1440 to 900, 1600 to 900)
        val (sw, sh) = screens[rng.nextInt(screens.size)]
        val coresChoices = intArrayOf(4, 8, 12, 16)
        val cpuCores = coresChoices[rng.nextInt(coresChoices.size)]
        val ramChoices = intArrayOf(8, 16)
        val ramGb = ramChoices[rng.nextInt(ramChoices.size)]
        val seedHex = ByteArray(8).also { rng.nextBytes(it) }.joinToString("") { "%02x".format(it) }

        val fingerprint = JSONObject()
            .put("seed", "${System.currentTimeMillis().toString(36)}-$seedHex")
            .put("userAgent", ua)
            .put("platform", platform)
            .put("vendor", "Google Inc.")
            .put("language", "en-US")
            .put("languages", JSONArray().put("en-US").put("en"))
            .put("locale", "en_US")
            .put("timezone", "America/New_York")
            .put("languagesMode", "auto")
            .put("timezoneMode", "auto")
            .put("geolocationMode", "auto")
            .put("webrtcMode", "based_on_ip")
            .put("fontsMode", "masked")
            .put("fontsCount", 130)
            .put("customDns", "")
            .put("audioMode", "noise")
            .put(
                "screen",
                JSONObject()
                    .put("width", sw)
                    .put("height", sh)
                    .put("availWidth", sw)
                    .put("availHeight", sh - 40)
                    .put("colorDepth", 24)
                    .put("pixelDepth", 24)
                    .put("devicePixelRatio", 1),
            )
            .put(
                "webgl",
                JSONObject()
                    .put("vendor", "WebKit")
                    .put("renderer", "WebKit WebGL")
                    .put("unmaskedVendor", webglVendor)
                    .put("unmaskedRenderer", webglRenderer),
            )
            .put(
                "canvas",
                JSONObject()
                    .put("enabled", true)
                    .put("noise", (1 + rng.nextInt(8)) / 100.0)
                    .put("mode", "noise"),
            )
            .put(
                "audio",
                JSONObject()
                    .put("enabled", true)
                    .put("noise", (1 + rng.nextInt(8)) / 100000.0)
                    .put("mode", "noise"),
            )
            .put(
                "hardware",
                JSONObject()
                    .put("cpuCores", cpuCores)
                    .put("memory", ramGb)
                    .put("deviceMemory", ramGb)
                    .put("concurrency", cpuCores),
            )
            .put(
                "webrtc",
                JSONObject()
                    .put("mode", "disable")
                    .put("publicIp", JSONObject.NULL)
                    .put("localIp", JSONObject.NULL),
            )
            .put(
                "geolocation",
                JSONObject()
                    .put("enabled", true)
                    .put("mode", "custom")
                    .put("latitude", 40.7128)
                    .put("longitude", -74.006)
                    .put("accuracy", 20 + rng.nextInt(30)),
            )
            .put(
                "mediaDevices",
                JSONObject()
                    .put("enabled", true)
                    .put("mode", "masked")
                    .put("videoinput", 0)
                    .put("audioinput", 0)
                    .put("audiooutput", 0),
            )
            .put("clientRects", JSONObject().put("noise", (1 + rng.nextInt(8)) / 100.0))

        val proxy = JSONObject()
            .put("enabled", input.proxyEnabled)
            .put("type", input.proxyType.lowercase(Locale.US).ifBlank { "http" })
            .put("host", if (input.proxyEnabled) input.proxyHost.trim() else "")
            .put("port", if (input.proxyEnabled) input.proxyPort.trim() else "")
            .put("username", if (input.proxyEnabled) input.proxyUsername.trim() else "")
            .put("password", if (input.proxyEnabled) input.proxyPassword else "")

        val storage = JSONObject()
            .put("lockSession", false)
            .put("saveTabs", true)
            .put("saveHistory", true)
            .put("saveBookmarks", true)
            .put("enableGoogleServices", false)
            .put("savePasswords", true)
            .put("enableLocalStorage", false)
            .put("browserPlugins", true)
            .put("allowExtensions", true)

        val launchFlags = JSONObject()
            .put("appMode", false)
            .put("disableNotifications", true)
            .put("disableInfobars", true)
            .put("disablePopupBlocking", true)
            .put("disablePasswordBubble", true)
            .put("muteAudio", false)
            .put("hideCrashRestore", true)
            .put("allowDevTools", false)
            .put("lockScreenSize", false)

        val defaultBookmarks = JSONArray()
            .put(JSONObject().put("name", "Google").put("url", "https://www.google.com/"))
            .put(JSONObject().put("name", "YouTube").put("url", "https://www.youtube.com/"))
            .put(JSONObject().put("name", "Gmail").put("url", "https://mail.google.com/"))
            .put(JSONObject().put("name", "Twitter/X").put("url", "https://x.com/"))
            .put(JSONObject().put("name", "Facebook").put("url", "https://www.facebook.com/"))
            .put(JSONObject().put("name", "Instagram").put("url", "https://www.instagram.com/"))

        val tagsArr = JSONArray()
        input.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { tagsArr.put(it) }

        val cleanNotes = input.notes.trim()
        val profilePayload = JSONObject()
            .put("id", id)
            .put("name", cleanName)
            .put("pinned", false)
            .put("notes", cleanNotes)
            .put("noteColor", "gold")
            .put("createdAt", nowIso)
            .put("updatedAt", nowIso)
            .put("lastUsed", JSONObject.NULL)
            .put("lastSession", JSONObject.NULL)
            .put("startUrl", safeStartUrl)
            .put("proxy", proxy)
            .put("fingerprint", fingerprint)
            .put("storage", storage)
            .put("launchFlags", launchFlags)
            .put("cookies", JSONArray())
            .put("bookmarks", defaultBookmarks)
            .put("tags", tagsArr)
            .put("metadata", JSONObject())

        val body = JSONObject()
            .put("id", id)
            .put("name", cleanName)
            .put("notes", if (cleanNotes.isBlank()) JSONObject.NULL else cleanNotes)
            .put("metadata", profilePayload)

        val resp = request("POST", "$apiBase/api/profiles", body, auth = true)
        val serverProfile = resp.optJSONObject("data") ?: resp.optJSONObject("profile")
        return if (serverProfile != null) {
            ProfileParser.fromRemote(serverProfile)
        } else {
            ProfileParser.fromRemote(profilePayload)
        }
    }

    private fun normalizeStartUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://www.google.com"
        return if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun isoUtcNow(): String {
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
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

    private fun migrateLegacySessionIfNeeded() {
        val existingRaw = store.getString(KEY_SAVED_ACCOUNTS)
        val currentToken = store.getString("token").orEmpty()
        if (!existingRaw.isNullOrBlank() || currentToken.isBlank()) return
        val uObj = store.getString("user")?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val key = deriveAccountKey(uObj, "default")
        val cache = store.getString("profiles_cache_raw") ?: store.getString("profiles_cache") ?: "[]"
        val migrated = SavedAccount(
            key = key,
            username = ProfileParser.optCleanString(uObj, "username"),
            email = ProfileParser.optCleanString(uObj, "email"),
            displayName = ProfileParser.optCleanString(uObj, "name"),
            token = currentToken,
            userJson = uObj.toString(),
            profilesCacheJson = cache,
            lastActiveAt = System.currentTimeMillis(),
        )
        writeSavedAccounts(listOf(migrated))
        store.putString(KEY_ACTIVE_ACCOUNT, key)
    }

    private fun deriveAccountKey(u: JSONObject, fallbackHandle: String): String {
        val id = ProfileParser.optCleanString(u, "id").ifBlank { ProfileParser.optCleanString(u, "_id") }
        val handle = ProfileParser.optCleanString(u, "username")
            .ifBlank { ProfileParser.optCleanString(u, "email") }
            .ifBlank { fallbackHandle.trim() }
        return (if (id.isNotBlank()) "id:$id" else "user:$handle").lowercase(Locale.US)
    }

    private fun applyActiveSession(account: SavedAccount) {
        token = account.token
        user = runCatching { JSONObject(account.userJson) }.getOrNull()
        store.putString(KEY_ACTIVE_ACCOUNT, account.key)
        store.putString("profiles_cache_raw", account.profilesCacheJson.ifBlank { "[]" })
    }

    private fun clearActiveSession() {
        token = null
        user = null
        store.remove(KEY_ACTIVE_ACCOUNT)
        store.remove("profiles_cache_raw")
        store.remove("profiles_cache")
    }

    private fun updateActiveAccountProfilesCache(rawProfilesJson: String) {
        val activeKey = activeAccountKey() ?: return
        val list = readSavedAccountsMutable()
        val idx = list.indexOfFirst { it.key == activeKey }
        if (idx >= 0) {
            list[idx] = list[idx].copy(profilesCacheJson = rawProfilesJson, lastActiveAt = System.currentTimeMillis())
            writeSavedAccounts(list)
        }
    }

    private fun readSavedAccountsMutable(): MutableList<SavedAccount> {
        val raw = store.getString(KEY_SAVED_ACCOUNTS) ?: return mutableListOf()
        return runCatching {
            val arr = JSONArray(raw)
            val out = mutableListOf<SavedAccount>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val t = o.optString("token")
                val k = o.optString("key")
                if (t.isBlank() || k.isBlank()) continue
                out += SavedAccount(
                    key = k,
                    username = o.optString("username"),
                    email = o.optString("email"),
                    displayName = o.optString("displayName"),
                    token = t,
                    userJson = o.optString("userJson", "{}"),
                    profilesCacheJson = o.optString("profilesCacheJson", "[]"),
                    lastActiveAt = o.optLong("lastActiveAt", 0L),
                )
            }
            out
        }.getOrElse { mutableListOf() }
    }

    private fun writeSavedAccounts(list: List<SavedAccount>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject()
                    .put("key", a.key)
                    .put("username", a.username)
                    .put("email", a.email)
                    .put("displayName", a.displayName)
                    .put("token", a.token)
                    .put("userJson", a.userJson)
                    .put("profilesCacheJson", a.profilesCacheJson)
                    .put("lastActiveAt", a.lastActiveAt),
            )
        }
        store.putString(KEY_SAVED_ACCOUNTS, arr.toString())
    }

    private fun request(method: String, url: String, body: JSONObject?, auth: Boolean): JSONObject {
        val parsedUrl = URL(url)
        require(parsedUrl.protocol.equals("https", ignoreCase = true)) { "HTTPS required" }
        val conn = (parsedUrl.openConnection() as HttpsURLConnection).apply {
            requestMethod = method
            connectTimeout = 20000
            readTimeout = 30000
            useCaches = false
            setRequestProperty("Cache-Control", "no-store")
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

    companion object {
        private const val KEY_SAVED_ACCOUNTS = "saved_accounts_v1"
        private const val KEY_ACTIVE_ACCOUNT = "active_account_key"
    }
}
