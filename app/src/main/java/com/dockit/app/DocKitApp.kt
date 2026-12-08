package com.dockit.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.webkit.WebView
import com.dockit.app.core.Prefs
import com.dockit.app.core.UiSettings
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DocKitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        // Must run before any WebView is created: lets us draw the full HTML document into PDF pages.
        WebView.enableSlowWholeDocumentDraw()
        PDFBoxResourceLoader.init(applicationContext)
        UiSettings.load(Prefs(this))
        com.dockit.app.monetize.Pro.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(REC_CHANNEL, getString(R.string.rec_channel), NotificationManager.IMPORTANCE_LOW)
        )
    }

    /** Writes the last crash to files/crash.txt so the user can share it from Settings. */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                val info = packageManager.getPackageInfo(packageName, 0)
                crashFile(this).writeText(
                    "DocKit ${info.versionName} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
                        "${Build.MANUFACTURER} ${Build.MODEL}\n" +
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + " thread=${thread.name}\n\n" + sw
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        const val REC_CHANNEL = "recording"
        fun crashFile(context: android.content.Context): File = File(context.filesDir, "crash.txt")
    }
}
