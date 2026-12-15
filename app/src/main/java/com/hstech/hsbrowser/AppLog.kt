package com.hstech.hsbrowser

import android.content.Context
import java.io.File

object AppLog {
    private const val FILE_NAME = "hs-browser-logs.txt"

    fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    fun clear(context: Context) {
        runCatching {
            val f = file(context)
            if (f.exists()) f.delete()
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun log(context: Context, area: String, message: String) {
        // Debug telemetry and file logging disabled for privacy & security.
    }

    fun redactUrl(url: String?): String = ""

    @Suppress("UNUSED_PARAMETER")
    fun read(context: Context): String = ""
}
