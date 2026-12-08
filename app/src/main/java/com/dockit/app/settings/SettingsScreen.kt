package com.dockit.app.settings

import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.dockit.app.DocKitApp
import com.dockit.app.R
import com.dockit.app.core.Accent
import com.dockit.app.core.PageSize
import com.dockit.app.core.Prefs
import com.dockit.app.core.Quality
import com.dockit.app.core.Share
import com.dockit.app.core.ThemeMode
import com.dockit.app.core.UiSettings
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.BuildConfig
import com.dockit.app.monetize.Ads
import com.dockit.app.monetize.Pro
import com.dockit.app.monetize.findActivity
import android.os.Build

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, onShowIntro: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var key by remember { mutableStateOf(prefs.cloudConvertKey) }
    var pageSize by remember { mutableStateOf(prefs.pageSize) }
    var quality by remember { mutableStateOf(prefs.quality) }
    var lang by remember { mutableStateOf(AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-')) }
    val saved = stringResource(R.string.settings_saved)
    val crash = remember { DocKitApp.crashFile(context) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section(stringResource(R.string.pro_title)) {
            if (Pro.isPro) {
                Text(stringResource(R.string.pro_active), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            } else {
                Text(stringResource(R.string.pro_desc), style = MaterialTheme.typography.bodyMedium)
                val price = Pro.price
                if (Pro.available && price != null) {
                    Button(onClick = { context.findActivity()?.let { Pro.buy(it) } }) { Text(stringResource(R.string.pro_buy, price)) }
                } else {
                    Text(stringResource(R.string.pro_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            OutlinedButton(onClick = {
                Pro.restore()
                Toast.makeText(context, R.string.pro_restoring, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.pro_restore)) }
        }

        Section(stringResource(R.string.appearance)) {
            ChoiceRow(stringResource(R.string.theme), ThemeMode.entries, UiSettings.themeMode, {
                stringResource(when (it) { ThemeMode.SYSTEM -> R.string.theme_system; ThemeMode.LIGHT -> R.string.theme_light; ThemeMode.DARK -> R.string.theme_dark })
            }) { UiSettings.themeMode = it; prefs.themeMode = it }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.dynamic_color), Modifier.weight(1f))
                    Switch(UiSettings.dynamicColor, { UiSettings.dynamicColor = it; prefs.dynamicColor = it })
                }
            }
            if (!UiSettings.dynamicColor || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                Text(stringResource(R.string.accent_color), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Accent.entries.forEach { a ->
                        val c = Color(a.argb)
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(c)
                                .border(if (a == UiSettings.accent) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { UiSettings.accent = a; prefs.accent = a },
                            contentAlignment = Alignment.Center,
                        ) { if (a == UiSettings.accent) Icon(Icons.Default.Check, null, tint = Color.White) }
                    }
                }
            }
            ChoiceRow(stringResource(R.string.language), listOf("", "en", "hi"), lang, {
                when (it) { "en" -> "English"; "hi" -> "हिंदी"; else -> stringResource(R.string.theme_system) }
            }) {
                lang = it
                AppCompatDelegate.setApplicationLocales(
                    if (it.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(it)
                )
            }
        }

        Section(stringResource(R.string.pdf_settings)) {
            ChoiceRow(stringResource(R.string.settings_default_page), PageSize.entries, pageSize, { it.label }) { pageSize = it; prefs.pageSize = it }
            ChoiceRow(stringResource(R.string.image_quality), Quality.entries, quality, {
                stringResource(when (it) { Quality.LOW -> R.string.quality_low; Quality.MEDIUM -> R.string.quality_medium; Quality.HIGH -> R.string.quality_high })
            }) { quality = it; prefs.quality = it }
            Text(stringResource(R.string.image_quality_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }

        Section(stringResource(R.string.settings_api_key)) {
            Text(stringResource(R.string.settings_api_help), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = key, onValueChange = { key = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = {
                prefs.cloudConvertKey = key
                Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.save)) }
        }

        Section(stringResource(R.string.about)) {
            val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
            Text("DocKit $version", style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            OutlinedButton(onClick = onShowIntro) { Text(stringResource(R.string.show_intro)) }
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(BuildConfig.PRIVACY_URL)))
                }
            }) { Text(stringResource(R.string.privacy_policy)) }
            if (Ads.privacyOptionsRequired && !Pro.isPro) {
                OutlinedButton(onClick = { context.findActivity()?.let { Ads.showPrivacyOptions(it) } }) { Text(stringResource(R.string.ad_privacy)) }
            }
            if (crash.exists()) {
                OutlinedButton(onClick = { Share.send(context, crash) }) { Text(stringResource(R.string.share_crash)) }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}
