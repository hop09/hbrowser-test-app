package com.hstech.hsbrowser

import android.content.Context
import android.util.Log
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {
    private const val FILE_NAME = "hs-browser-logs.txt"
    private const val TAG = "HSBrowserLog"
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    fun clear(context: Context) {
        synchronized(lock) {
            runCatching { file(context).writeText("") }
        }
    }

    fun log(context: Context, area: String, message: String) {
        val line = "${timeFormat.format(Date())} [$area] $message"
        Log.d(TAG, line)
        synchronized(lock) {
            runCatching { file(context).appendText(line + "\n") }
        }
    }

    /** Strips query parameters and fragments so redirect tokens are never written to logs. */
    fun redactUrl(url: String?): String {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        if (raw.startsWith("about:") || raw.startsWith("javascript:")) {
            return raw.substringBefore(":") + ":..."
        }
        return runCatching {
            val uri = URI(raw)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return@runCatching raw.substringBefore("?").substringBefore("#")
            val port = if (uri.port > 0) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty()
            val suffix = if (uri.rawQuery != null || uri.rawFragment != null) "?[redacted]" else ""
            "$scheme://$host$port$path$suffix"
        }.getOrElse {
            raw.substringBefore("?").substringBefore("#")
        }
    }

    fun read(context: Context): String {
        val text = runCatching { file(context).readText() }.getOrElse { "" }
        if (text.isBlank()) return "No logs yet. Launch a profile, then open Logs again."
        return if (text.length > 60000) text.takeLast(60000) else text
    }
}
