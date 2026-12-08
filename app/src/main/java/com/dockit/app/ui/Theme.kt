package com.dockit.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dockit.app.core.ThemeMode
import com.dockit.app.core.UiSettings

/** Builds a full colour scheme from one accent colour. */
private fun schemeFor(accent: Color, dark: Boolean): ColorScheme {
    val tertiary = Color(0xFFE8505B)
    return if (dark) {
        val p = lerp(accent, Color.White, 0.45f)
        darkColorScheme(
            primary = p, onPrimary = Color(0xFF0B1220),
            primaryContainer = lerp(accent, Color.Black, 0.45f), onPrimaryContainer = lerp(accent, Color.White, 0.8f),
            secondary = lerp(accent, Color.Gray, 0.5f).let { lerp(it, Color.White, 0.4f) },
            tertiary = lerp(tertiary, Color.White, 0.3f),
            background = Color(0xFF111318), surface = Color(0xFF111318),
            surfaceContainer = Color(0xFF1D2026), surfaceContainerHigh = Color(0xFF272A31), surfaceContainerHighest = Color(0xFF32353C),
            surfaceVariant = Color(0xFF2C3038),
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = Color.White,
            primaryContainer = lerp(accent, Color.White, 0.82f), onPrimaryContainer = lerp(accent, Color.Black, 0.6f),
            secondary = lerp(accent, Color.Gray, 0.55f),
            secondaryContainer = lerp(accent, Color.White, 0.88f),
            tertiary = tertiary,
            background = Color(0xFFF8F9FF), surface = Color(0xFFF8F9FF),
            surfaceContainer = Color(0xFFEDEFF7), surfaceContainerHigh = Color(0xFFE7E9F2), surfaceContainerHighest = Color(0xFFE1E3EC),
            surfaceVariant = Color(0xFFE1E4EE),
        )
    }
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
private fun appTypography(): Typography {
    val base = Typography()
    return base.copy(
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun isDarkTheme(): Boolean = when (UiSettings.themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun DocKitTheme(content: @Composable () -> Unit) {
    val dark = isDarkTheme()
    val context = LocalContext.current
    val scheme = if (UiSettings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else schemeFor(Color(UiSettings.accent.argb), dark)
    MaterialTheme(colorScheme = scheme, typography = appTypography(), shapes = AppShapes, content = content)
}
