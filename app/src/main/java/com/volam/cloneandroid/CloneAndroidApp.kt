package com.volam.cloneandroid

import android.app.Application
import android.webkit.WebView

class CloneAndroidApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val procName = try {
            getProcessName()
        } catch (_: Throwable) {
            ""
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
