package com.volam.cloneandroid

import android.app.Application
import android.webkit.WebView
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CloneAndroidApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val procName = try {
            getProcessName()
        } catch (_: Throwable) {
            ""
        }
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val crashFile = File(filesDir, "crash.log")
                if (crashFile.exists() && crashFile.length() > 128L * 1024L) {
                    crashFile.writeText("")
                }
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val entry = "[$ts] proc=${procName.ifEmpty { "main" }} thread=${thread.name}\n$sw\n"
                crashFile.appendText(entry)
            } catch (_: Throwable) {
            }
            prevHandler?.uncaughtException(thread, throwable)
        }
        val colonIdx = procName.indexOf(':')
        if (colonIdx >= 0 && colonIdx + 1 < procName.length) {
            val suffix = procName.substring(colonIdx + 1).replace(Regex("[^a-zA-Z0-9_-]"), "_")
            if (suffix.isNotEmpty()) {
                try {
                    WebView.setDataDirectorySuffix(suffix)
                } catch (_: Throwable) {
                }
            }
        }
    }
}
