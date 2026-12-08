package com.dockit.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.webkit.WebView

class DocKitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Must run before any WebView is created: lets us draw the full HTML document into PDF pages.
        WebView.enableSlowWholeDocumentDraw()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(REC_CHANNEL, getString(R.string.rec_channel), NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val REC_CHANNEL = "recording"
    }
}
