package com.dockit.app.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import org.json.JSONArray
import org.json.JSONObject

enum class PageSize(val widthPt: Int, val heightPt: Int, val label: String) {
    A4(595, 842, "A4"),
    LETTER(612, 792, "Letter"),
    LEGAL(612, 1008, "Legal"),
    FIT(0, 0, "Fit"),
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Image quality for created PDFs: max image side in px and JPEG quality used when compressing. */
enum class Quality(val maxDim: Int, val jpeg: Int) { LOW(1200, 55), MEDIUM(2000, 75), HIGH(3000, 92) }

enum class Accent(val argb: Long) { BLUE(0xFF1E5BD8), GREEN(0xFF1B8A5A), PURPLE(0xFF6A3DE8), ORANGE(0xFFE8710A), RED(0xFFD8343A) }

data class QrEntry(val text: String, val format: String, val time: Long)

class Prefs(context: Context) {
    private val plain = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val secure: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            "secure_settings",
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        Log.w("Prefs", "Encrypted prefs unavailable, falling back", e)
        context.getSharedPreferences("secure_fallback", Context.MODE_PRIVATE)
    }

    private inline fun <reified E : Enum<E>> enumPref(key: String, default: E): E =
        runCatching { enumValueOf<E>(plain.getString(key, default.name)!!) }.getOrDefault(default)

    var cloudConvertKey: String
        get() = secure.getString("cc_key", "") ?: ""
        set(v) = secure.edit().putString("cc_key", v.trim()).apply()

    var pageSize: PageSize
        get() = enumPref("page_size", PageSize.A4)
        set(v) = plain.edit().putString("page_size", v.name).apply()

    var quality: Quality
        get() = enumPref("quality", Quality.MEDIUM)
        set(v) = plain.edit().putString("quality", v.name).apply()

    var themeMode: ThemeMode
        get() = enumPref("theme", ThemeMode.SYSTEM)
        set(v) = plain.edit().putString("theme", v.name).apply()

    var accent: Accent
        get() = enumPref("accent", Accent.BLUE)
        set(v) = plain.edit().putString("accent", v.name).apply()

    var dynamicColor: Boolean
        get() = plain.getBoolean("dynamic", true)
        set(v) = plain.edit().putBoolean("dynamic", v).apply()

    var isPro: Boolean
        get() = plain.getBoolean("pro", false)
        set(v) = plain.edit().putBoolean("pro", v).apply()

    var onboarded: Boolean
        get() = plain.getBoolean("onboarded", false)
        set(v) = plain.edit().putBoolean("onboarded", v).apply()

    // Recorder defaults
    var recShortSide: Int
        get() = plain.getInt("rec_short", 1080)
        set(v) = plain.edit().putInt("rec_short", v).apply()
    var recFps: Int
        get() = plain.getInt("rec_fps", 30)
        set(v) = plain.edit().putInt("rec_fps", v).apply()
    var recAudio: Int
        get() = plain.getInt("rec_audio", 1)
        set(v) = plain.edit().putInt("rec_audio", v).apply()
    var recBitrate: Int // 0 low, 1 medium, 2 high
        get() = plain.getInt("rec_bitrate", 1)
        set(v) = plain.edit().putInt("rec_bitrate", v).apply()
    var recCountdown: Boolean
        get() = plain.getBoolean("rec_countdown", true)
        set(v) = plain.edit().putBoolean("rec_countdown", v).apply()
    var recFloating: Boolean
        get() = plain.getBoolean("rec_floating", true)
        set(v) = plain.edit().putBoolean("rec_floating", v).apply()

    var qrHistory: List<QrEntry>
        get() = runCatching {
            val arr = JSONArray(plain.getString("qr_history", "[]"))
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { QrEntry(it.getString("t"), it.optString("f"), it.optLong("time")) }
        }.getOrDefault(emptyList())
        set(v) {
            val arr = JSONArray()
            v.take(50).forEach { arr.put(JSONObject().put("t", it.text).put("f", it.format).put("time", it.time)) }
            plain.edit().putString("qr_history", arr.toString()).apply()
        }
}

/** Observable UI settings so theme changes apply immediately. */
object UiSettings {
    var themeMode by mutableStateOf(ThemeMode.SYSTEM)
    var accent by mutableStateOf(Accent.BLUE)
    var dynamicColor by mutableStateOf(true)

    fun load(prefs: Prefs) {
        themeMode = prefs.themeMode
        accent = prefs.accent
        dynamicColor = prefs.dynamicColor
    }
}
