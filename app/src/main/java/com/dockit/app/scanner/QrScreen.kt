package com.dockit.app.scanner

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.Prefs
import com.dockit.app.core.QrEntry
import com.dockit.app.core.Share
import com.dockit.app.ui.BackTopBar
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private fun formatName(b: Barcode): String = when (b.valueType) {
    Barcode.TYPE_URL -> "URL"
    Barcode.TYPE_WIFI -> "Wi-Fi"
    Barcode.TYPE_PHONE -> "Phone"
    Barcode.TYPE_EMAIL -> "Email"
    Barcode.TYPE_SMS -> "SMS"
    Barcode.TYPE_CONTACT_INFO -> "Contact"
    Barcode.TYPE_GEO -> "Location"
    Barcode.TYPE_PRODUCT, Barcode.TYPE_ISBN -> "Product"
    else -> if (b.format == Barcode.FORMAT_QR_CODE) "QR" else "Barcode"
}

/** An intent that "opens" the scanned value, if it is a link / phone / email / location. */
private fun actionFor(text: String): Intent? {
    val t = text.trim()
    val lower = t.lowercase()
    return when {
        lower.startsWith("http://") || lower.startsWith("https://") -> Intent(Intent.ACTION_VIEW, Uri.parse(t))
        lower.startsWith("tel:") -> Intent(Intent.ACTION_DIAL, Uri.parse(t))
        lower.startsWith("mailto:") -> Intent(Intent.ACTION_SENDTO, Uri.parse(t))
        lower.startsWith("geo:") -> Intent(Intent.ACTION_VIEW, Uri.parse(t))
        lower.startsWith("upi:") -> Intent(Intent.ACTION_VIEW, Uri.parse(t))
        lower.startsWith("smsto:") || lower.startsWith("sms:") -> Intent(Intent.ACTION_SENDTO, Uri.parse(t))
        else -> null
    }
}

@Composable
fun QrScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    var history by remember { mutableStateOf(prefs.qrHistory) }
    val msgError = stringResource(R.string.scan_unavailable, "%s")
    val msgCopied = stringResource(R.string.copied)

    fun scan() = scope.launch {
        try {
            val options = GmsBarcodeScannerOptions.Builder().enableAutoZoom().build()
            val code = GmsBarcodeScanning.getClient(context, options).startScan().await()
            val text = code.rawValue ?: code.displayValue ?: return@launch
            history = listOf(QrEntry(text, formatName(code), System.currentTimeMillis())) + history.filter { it.text != text }
            prefs.qrHistory = history
        } catch (e: Exception) {
            if (e !is kotlinx.coroutines.CancellationException && e.message?.contains("cancel", true) != true) {
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: ""))
            }
        }
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.home_qr_title), onBack) }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.QrCodeScanner, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(48.dp))
                    }
                    Text(stringResource(R.string.qr_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
                    Button(onClick = { scan() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.qr_scan)) }
                }
            }
            if (history.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { history = emptyList(); prefs.qrHistory = emptyList() }) { Text(stringResource(R.string.clear)) }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history, key = { it.time.toString() + it.text.hashCode() }) { e ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${e.format} · ${DateUtils.getRelativeTimeSpanString(e.time)}", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                            Text(e.text, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            Row {
                                val action = actionFor(e.text)
                                if (action != null) TextButton(onClick = {
                                    try { context.startActivity(action) } catch (_: ActivityNotFoundException) {}
                                }) { Text(stringResource(R.string.open)) }
                                TextButton(onClick = {
                                    clipboard.setText(AnnotatedString(e.text)); scope.launch { snackbar.showSnackbar(msgCopied) }
                                }) { Text(stringResource(R.string.copy)) }
                                TextButton(onClick = { Share.sendText(context, e.text) }) { Text(stringResource(R.string.share)) }
                                TextButton(onClick = { history = history - e; prefs.qrHistory = history }) { Text(stringResource(R.string.delete)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
