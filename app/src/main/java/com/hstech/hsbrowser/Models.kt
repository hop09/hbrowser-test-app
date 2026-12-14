package com.hstech.hsbrowser

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class SharedEntry(
    val username: String,
    val permission: String,
)

data class BookmarkItem(
    val name: String,
    val url: String,
    val folder: String = "",
)

data class Profile(
    val id: String,
    val name: String,
    val notes: String,
    val noteColor: String,
    val tags: List<String>,
    val startUrl: String,
    val createdAt: String,
    val updatedAt: String,
    val lastUsed: String,
    val sharedBy: String,
    val permission: String,
    val sharedWith: List<SharedEntry>,
    val proxyEnabled: Boolean,
    val proxyType: String,
    val proxyHost: String,
    val proxyPort: String,
    val proxyUser: String,
    val proxyPass: String,
    val userAgent: String,
    val platform: String,
    val vendor: String,
    val language: String,
    val languages: List<String>,
    val languagesMode: String,
    val timezone: String,
    val timezoneMode: String,
    val geoEnabled: Boolean,
    val geoMode: String,
    val geolocationMode: String,
    val geoLat: String,
    val geoLng: String,
    val geoAccuracy: Int,
    val webrtcMode: String,
    val webrtcInnerMode: String,
    val webrtcPublicIp: String,
    val webrtcLocalIp: String,
    val canvasEnabled: Boolean,
    val canvasMode: String,
    val canvasNoiseValue: Double,
    val audioEnabled: Boolean,
    val audioMode: String,
    val audioNoiseValue: Double,
    val clientRectsMode: String,
    val fontsMode: String,
    val webglVendor: String,
    val webglRenderer: String,
    val webglMetaMode: String,
    val webglImageMode: String,
    val cpuCores: Int,
    val deviceMemory: Int,
    val screenWidth: Int,
    val screenHeight: Int,
    val pixelRatio: Double,
    val doNotTrack: String,
    val seed: String,
    val savePasswords: Boolean,
    val saveTabs: Boolean,
    val saveHistory: Boolean,
    val saveBookmarks: Boolean,
    val allowExtensions: Boolean,
    val allowDevTools: Boolean,
    val rawJson: String,
) {
    val initial: String get() = name.trim().firstOrNull()?.uppercase() ?: "H"
    val group: String get() = tags.firstOrNull().orEmpty()
    val isProxied: Boolean get() = proxyEnabled && proxyHost.isNotBlank()
    val hasProxyAuth: Boolean get() = isProxied && proxyUser.isNotBlank() && proxyPass.isNotBlank()
    val usesUnsupportedSocksAuth: Boolean
        get() = isProxied &&
            (proxyType.equals("socks4", ignoreCase = true) || proxyType.equals("socks5", ignoreCase = true)) &&
            proxyUser.isNotBlank()
    val isSharedByOther: Boolean get() = sharedBy.isNotBlank()
    val isSharedWithOthers: Boolean get() = sharedWith.isNotEmpty()
    val isReadOnly: Boolean get() = isSharedByOther && permission == "read"
    val osName: String get() = ProfileParser.parseOS(userAgent, platform)
    val browserName: String get() = ProfileParser.parseBrowser(userAgent)
    val screenLabel: String get() = if (screenWidth > 0 && screenHeight > 0) "${screenWidth}×${screenHeight}" else "Auto"
    val routeLabel: String get() = if (isProxied) "${proxyType.uppercase()} $proxyHost:$proxyPort" else "Direct"
    val tzLabel: String get() = when {
        timezoneMode == "auto" && timezone.isBlank() -> "Auto (Device IP)"
        timezoneMode == "auto" -> "$timezone (Auto)"
        timezone.isNotBlank() -> timezone
        else -> "Auto (Device IP)"
    }
    val geoLabel: String get() = when {
        geolocationMode == "block" || geoMode == "block" -> "Blocked"
        geolocationMode == "auto" && geoLat.isBlank() -> "Auto (Device IP)"
        geolocationMode == "auto" -> "$geoLat, $geoLng (Auto)"
        geoEnabled && geoLat.isNotBlank() && geoLng.isNotBlank() -> "$geoLat, $geoLng"
        geoEnabled -> "Allowed"
        else -> "Off"
    }
    val effectiveWebRtc: String
        get() = when {
            webrtcMode == "disable" || (webrtcMode.isBlank() && webrtcInnerMode == "disable") -> "disable"
            webrtcMode == "real" || webrtcInnerMode == "real" -> "real"
            else -> "based_on_ip"
        }
    val rtcLabel: String
        get() = when (effectiveWebRtc) {
            "disable" -> "Disabled"
            "real" -> "Real IP"
            else -> "Proxied / Masked"
        }
    val canvasNoise: Boolean get() = canvasEnabled && canvasMode != "off"
    val audioNoise: Boolean get() = audioEnabled && audioMode != "off"
    val timeLabel: String get() = ProfileParser.formatRelativeTime(lastUsed.ifBlank { updatedAt })

    fun rawObject(): JSONObject = runCatching { JSONObject(rawJson) }.getOrElse { JSONObject() }

    /** Computes active protection count (out of 8) for the Profile Details readiness bar. */
    fun readinessScore(): Pair<Int, Int> {
        var active = 0
        if (userAgent.isNotBlank()) active++
        if (language.isNotBlank() || languagesMode == "auto") active++
        if (timezone.isNotBlank() || timezoneMode == "auto") active++
        if (geoMode == "block" || geoEnabled || geoMode == "auto") active++
        if (effectiveWebRtc != "real") active++
        if (canvasNoise) active++
        if (audioNoise) active++
        if (isProxied) active++
        return active to 8
    }
}

object ProfileParser {
    private const val DEFAULT_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"

    fun optCleanString(obj: JSONObject?, key: String, fallback: String = ""): String {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return fallback
        val value = obj.opt(key)?.toString()?.trim().orEmpty()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    fun fromRemote(remote: JSONObject): Profile {
        val raw = when {
            remote.optJSONObject("metadata") != null -> JSONObject(remote.optJSONObject("metadata")!!.toString())
            optCleanString(remote, "metadata").startsWith("{") ->
                runCatching { JSONObject(optCleanString(remote, "metadata")) }.getOrElse { JSONObject(remote.toString()) }
            remote.optJSONObject("data") != null -> JSONObject(remote.optJSONObject("data")!!.toString())
            else -> JSONObject(remote.toString())
        }
        val id = optCleanString(remote, "id").ifBlank { optCleanString(raw, "id") }.ifBlank { UUID.randomUUID().toString() }
        raw.put("id", id)
        val outerName = optCleanString(remote, "name")
        if (outerName.isNotBlank() && optCleanString(raw, "name").isBlank()) {
            raw.put("name", outerName)
        }
        if (remote.has("notes") && !remote.isNull("notes") && optCleanString(raw, "notes").isBlank()) {
            raw.put("notes", optCleanString(remote, "notes"))
        }
        val outerUpdated = optCleanString(remote, "updated_at").ifBlank { optCleanString(remote, "updatedAt") }
        if (outerUpdated.isNotBlank() && optCleanString(raw, "updatedAt").isBlank()) {
            raw.put("updatedAt", outerUpdated)
        }
        // Sharing is owned by the server; prefer outer server fields when present.
        for (key in listOf("sharedBy", "shared_by", "sharedWith", "shared_with", "permission")) {
            if (remote.has(key) && !remote.isNull(key)) {
                raw.put(key, remote.get(key))
            }
        }
        return fromRaw(raw)
    }

    fun fromRaw(raw: JSONObject): Profile {
        val proxy = raw.optJSONObject("proxy")
        val fp = raw.optJSONObject("fingerprint")
        val geo = fp?.optJSONObject("geolocation")
        val webrtc = fp?.optJSONObject("webrtc")
        val canvas = fp?.optJSONObject("canvas")
        val audio = fp?.optJSONObject("audio")
        val clientRects = fp?.optJSONObject("clientRects")
        val webgl = fp?.optJSONObject("webgl")
        val hardware = fp?.optJSONObject("hardware")
        val screen = fp?.optJSONObject("screen")
        val storage = raw.optJSONObject("storage")
        val flags = raw.optJSONObject("launchFlags")

        val tagsList = mutableListOf<String>()
        val tagsArr = raw.optJSONArray("tags")
        if (tagsArr != null) {
            for (i in 0 until tagsArr.length()) {
                val tag = tagsArr.optString(i).trim()
                if (tag.isNotBlank() && !tag.equals("null", ignoreCase = true) && !tagsList.contains(tag)) {
                    tagsList += tag
                }
            }
        }
        val groupFallback = optCleanString(raw, "group")
        if (tagsList.isEmpty() && groupFallback.isNotBlank()) tagsList += groupFallback

        val langsList = mutableListOf<String>()
        val langsArr = fp?.optJSONArray("languages")
        if (langsArr != null) {
            for (i in 0 until langsArr.length()) {
                val code = langsArr.optString(i).trim()
                if (code.isNotBlank() && !code.equals("null", ignoreCase = true) && !langsList.contains(code)) {
                    langsList += code
                }
            }
        }
        val language = optCleanString(fp, "language").ifBlank { langsList.firstOrNull().orEmpty() }.ifBlank { "en-US" }
        if (langsList.isEmpty()) {
            langsList += language
            val baseLang = language.substringBefore("-")
            if (baseLang.isNotBlank() && baseLang != language) langsList += baseLang
        }

        val sharedBy = extractSharedBy(raw)
        val sharedWith = extractSharedWith(raw)
        val rawPerm = optCleanString(raw, "permission")
        val permission = when {
            rawPerm == "read" || rawPerm == "write" -> rawPerm
            sharedBy.isNotBlank() -> "read"
            else -> ""
        }

        val geolocationMode = optCleanString(fp, "geolocationMode").ifBlank {
            when (optCleanString(geo, "mode")) {
                "block" -> "block"
                "custom", "allow", "real" -> "manual"
                else -> if (geo?.optBoolean("enabled", false) == true) "manual" else "block"
            }
        }
        val geoMode = optCleanString(geo, "mode").ifBlank { geolocationMode }
        val geoEnabled = geo?.optBoolean("enabled", false) == true && geoMode != "block" && geolocationMode != "block"
        val canvasMode = optCleanString(fp, "canvasMode").ifBlank { optCleanString(canvas, "mode", "noise") }
        val audioMode = optCleanString(fp, "audioMode").ifBlank { optCleanString(audio, "mode", "noise") }

        return Profile(
            id = optCleanString(raw, "id").ifBlank { UUID.randomUUID().toString() },
            name = optCleanString(raw, "name", "Profile"),
            notes = optCleanString(raw, "notes"),
            noteColor = optCleanString(raw, "noteColor", "gold"),
            tags = tagsList,
            startUrl = optCleanString(raw, "startUrl", "https://www.google.com"),
            createdAt = optCleanString(raw, "createdAt"),
            updatedAt = optCleanString(raw, "updatedAt"),
            lastUsed = optCleanString(raw, "lastUsed"),
            sharedBy = sharedBy,
            permission = permission,
            sharedWith = sharedWith,
            proxyEnabled = proxy?.optBoolean("enabled", false) == true,
            proxyType = optCleanString(proxy, "type", "http").lowercase(Locale.US),
            proxyHost = optCleanString(proxy, "host"),
            proxyPort = optCleanString(proxy, "port"),
            proxyUser = optCleanString(proxy, "username"),
            proxyPass = optCleanString(proxy, "password"),
            userAgent = optCleanString(fp, "userAgent", DEFAULT_UA),
            platform = optCleanString(fp, "platform"),
            vendor = optCleanString(fp, "vendor", "Google Inc."),
            language = language,
            languages = langsList,
            languagesMode = optCleanString(fp, "languagesMode", "manual"),
            timezone = optCleanString(fp, "timezone"),
            timezoneMode = optCleanString(fp, "timezoneMode", "manual"),
            geoEnabled = geoEnabled,
            geoMode = geoMode.ifBlank { if (geoEnabled) "custom" else "block" },
            geolocationMode = geolocationMode,
            geoLat = optCleanString(geo, "latitude").ifBlank { optCleanString(geo, "lat") },
            geoLng = optCleanString(geo, "longitude").ifBlank { optCleanString(geo, "lng") },
            geoAccuracy = geo?.optInt("accuracy", 30)?.takeIf { it > 0 } ?: 30,
            webrtcMode = optCleanString(fp, "webrtcMode"),
            webrtcInnerMode = optCleanString(webrtc, "mode"),
            webrtcPublicIp = optCleanString(webrtc, "publicIp"),
            webrtcLocalIp = optCleanString(webrtc, "localIp"),
            canvasEnabled = canvas?.optBoolean("enabled", canvasMode != "off") ?: (canvasMode != "off"),
            canvasMode = canvasMode,
            canvasNoiseValue = canvas?.optDouble("noise", 0.05)?.takeIf { !it.isNaN() } ?: 0.05,
            audioEnabled = audio?.optBoolean("enabled", audioMode != "off") ?: (audioMode != "off"),
            audioMode = audioMode,
            audioNoiseValue = audio?.optDouble("noise", 0.0001)?.takeIf { !it.isNaN() } ?: 0.0001,
            clientRectsMode = optCleanString(clientRects, "mode", "noise"),
            fontsMode = optCleanString(fp, "fontsMode", "masked"),
            webglVendor = optCleanString(webgl, "vendor"),
            webglRenderer = optCleanString(webgl, "renderer"),
            webglMetaMode = optCleanString(webgl, "metaMode", "noise"),
            webglImageMode = optCleanString(webgl, "imageMode", "noise"),
            cpuCores = hardware?.optInt("cpuCores", hardware.optInt("concurrency", 4))?.takeIf { it > 0 } ?: 4,
            deviceMemory = hardware?.optInt("deviceMemory", hardware.optInt("memory", 8))?.takeIf { it > 0 } ?: 8,
            screenWidth = screen?.optInt("width", 0) ?: 0,
            screenHeight = screen?.optInt("height", 0) ?: 0,
            pixelRatio = screen?.optDouble("pixelRatio", screen.optDouble("deviceScaleFactor", 1.0))
                ?.takeIf { !it.isNaN() && it > 0.0 } ?: 1.0,
            doNotTrack = optCleanString(fp, "doNotTrack"),
            seed = optCleanString(fp, "seed"),
            savePasswords = storage?.optBoolean("savePasswords", true) ?: true,
            saveTabs = storage?.optBoolean("saveTabs", true) ?: true,
            saveHistory = storage?.optBoolean("saveHistory", true) ?: true,
            saveBookmarks = storage?.optBoolean("saveBookmarks", true) ?: true,
            allowExtensions = storage?.optBoolean("allowExtensions", true) ?: true,
            allowDevTools = flags?.optBoolean("allowDevTools", false) ?: false,
            rawJson = raw.toString(),
        )
    }

    private fun extractSharedBy(raw: JSONObject): String {
        val value = when {
            raw.has("sharedBy") && !raw.isNull("sharedBy") -> raw.opt("sharedBy")
            raw.has("shared_by") && !raw.isNull("shared_by") -> raw.opt("shared_by")
            else -> null
        }
        return when (value) {
            is JSONObject -> optCleanString(value, "username").ifBlank { optCleanString(value, "email") }.ifBlank { optCleanString(value, "name") }
            is String -> if (value.equals("null", ignoreCase = true)) "" else value.trim()
            else -> ""
        }
    }

    private fun extractSharedWith(raw: JSONObject): List<SharedEntry> {
        val arr = raw.optJSONArray("sharedWith") ?: raw.optJSONArray("shared_with") ?: return emptyList()
        val seen = LinkedHashMap<String, SharedEntry>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i) ?: continue
            val entry = when (item) {
                is JSONObject -> {
                    val name = optCleanString(item, "username")
                        .ifBlank { optCleanString(item, "email") }
                        .ifBlank { optCleanString(item, "name") }
                    val perm = optCleanString(item, "permission", "read").let { if (it == "write") "write" else "read" }
                    if (name.isBlank()) null else SharedEntry(name, perm)
                }
                is String -> item.trim().takeIf { it.isNotBlank() && !it.equals("null", true) }?.let { SharedEntry(it, "read") }
                else -> null
            } ?: continue
            val key = entry.username.lowercase(Locale.US)
            val prev = seen[key]
            if (prev == null || entry.permission == "write") {
                seen[key] = entry
            }
        }
        return seen.values.toList()
    }

    fun parseOS(ua: String, platform: String = ""): String {
        val combined = "$ua $platform".lowercase(Locale.US)
        return when {
            combined.contains("windows nt 11") || combined.contains("win11") -> "Windows 11"
            combined.contains("windows nt 10") || combined.contains("win10") -> "Windows 10"
            combined.contains("windows") || combined.contains("win32") -> "Windows"
            combined.contains("mac os x") || combined.contains("macos") || combined.contains("macintosh") -> "macOS"
            combined.contains("android") -> "Android"
            combined.contains("iphone") || combined.contains("ipad") -> "iOS"
            combined.contains("linux") -> "Linux"
            else -> "Desktop"
        }
    }

    fun parseBrowser(ua: String): String {
        Regex("Edg/([\\d]+)").find(ua)?.let { return "Edge ${it.groupValues[1]}" }
        Regex("Firefox/([\\d]+)").find(ua)?.let { return "Firefox ${it.groupValues[1]}" }
        Regex("Chrome/([\\d]+)").find(ua)?.let { return "Chrome ${it.groupValues[1]}" }
        Regex("Version/([\\d.]+).*Safari").find(ua)?.let { return "Safari ${it.groupValues[1]}" }
        return "Browser"
    }

    fun formatRelativeTime(iso: String): String {
        if (iso.isBlank()) return "Synced"
        val timeMs = parseIsoUtc(iso) ?: return "Synced"
        val diffMs = (System.currentTimeMillis() - timeMs).coerceAtLeast(0L)
        val mins = diffMs / 60_000L
        val hrs = diffMs / 3_600_000L
        val days = diffMs / 86_400_000L
        return when {
            mins < 1 -> "Just now"
            mins < 60 -> "${mins}m ago"
            hrs < 24 -> "${hrs}h ago"
            days < 7 -> "${days}d ago"
            else -> SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(timeMs))
        }
    }

    fun parseIsoUtc(iso: String): Long? {
        val clean = iso.trim().replace("Z", "")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
        )
        for (pattern in patterns) {
            runCatching {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = fmt.parse(clean.take(pattern.replace("'", "").length))
                if (parsed != null) return parsed.time
            }
        }
        return null
    }
}

object BookmarkParser {
    fun fromChromiumBytes(bytes: ByteArray): List<BookmarkItem> {
        val text = bytes.toString(Charsets.UTF_8).trim()
        if (text.isEmpty()) return emptyList()
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val roots = root.optJSONObject("roots") ?: return emptyList()
        val out = mutableListOf<BookmarkItem>()
        val seenUrls = HashSet<String>()

        fun normalizeUrl(raw: String): String {
            val clean = raw.trim()
            if (clean.isBlank()) return ""
            return if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
                clean
            } else ""
        }

        fun visitNode(node: JSONObject?, folderPath: String) {
            if (node == null || out.size >= 200) return
            val type = node.optString("type").lowercase(Locale.US)
            val title = ProfileParser.optCleanString(node, "name")
            if (type == "url") {
                val url = normalizeUrl(node.optString("url"))
                if (url.isNotBlank() && seenUrls.add(url)) {
                    val label = title.ifBlank { runCatching { java.net.URI(url).host ?: url }.getOrElse { url } }
                    out += BookmarkItem(label, url, folderPath)
                }
                return
            }
            val children = node.optJSONArray("children") ?: return
            val nextFolder = when {
                folderPath.isBlank() && (title.equals("Bookmarks bar", true) || title.isBlank()) -> ""
                folderPath.isBlank() -> title
                title.isBlank() -> folderPath
                else -> "$folderPath / $title"
            }
            for (i in 0 until children.length()) {
                visitNode(children.optJSONObject(i), nextFolder)
            }
        }

        visitNode(roots.optJSONObject("bookmark_bar"), "")
        visitNode(roots.optJSONObject("other"), "Other")
        visitNode(roots.optJSONObject("synced"), "Mobile")
        return out
    }

    fun fromMetadata(raw: JSONObject): List<BookmarkItem> {
        val arr = raw.optJSONArray("bookmarks") ?: return emptyList()
        val out = mutableListOf<BookmarkItem>()
        val seenUrls = HashSet<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= 200) break
            val obj = arr.optJSONObject(i) ?: continue
            val rawUrl = ProfileParser.optCleanString(obj, "url")
            if (rawUrl.isBlank()) continue
            val url = if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) {
                rawUrl
            } else "https://$rawUrl"
            if (!seenUrls.add(url)) continue
            val name = ProfileParser.optCleanString(obj, "name")
                .ifBlank { runCatching { java.net.URI(url).host ?: url }.getOrElse { url } }
            val folder = ProfileParser.optCleanString(obj, "folder")
            out += BookmarkItem(name, url, folder)
        }
        return out
    }
}
