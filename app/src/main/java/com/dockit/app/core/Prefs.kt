package com.dockit.app.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

enum class PageSize(val widthPt: Int, val heightPt: Int, val label: String) {
    A4(595, 842, "A4"),
    LETTER(612, 792, "Letter"),
    LEGAL(612, 1008, "Legal"),
    FIT(0, 0, "Fit to image"),
}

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

    var cloudConvertKey: String
        get() = secure.getString("cc_key", "") ?: ""
        set(v) = secure.edit().putString("cc_key", v.trim()).apply()

    var pageSize: PageSize
        get() = runCatching { PageSize.valueOf(plain.getString("page_size", PageSize.A4.name)!!) }.getOrDefault(PageSize.A4)
        set(v) = plain.edit().putString("page_size", v.name).apply()
}
