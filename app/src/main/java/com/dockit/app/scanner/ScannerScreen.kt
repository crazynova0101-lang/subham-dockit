package com.dockit.app.scanner

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.dockit.app.R
import com.dockit.app.core.Bitmaps
import com.dockit.app.core.OutputStore
import com.dockit.app.core.PageSize
import com.dockit.app.core.PdfBuilder
import com.dockit.app.core.Prefs
import com.dockit.app.core.Share
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.ChoiceRow
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val SCAN_MAX_DIM = 2400

@Composable
fun ScannerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val prefs = remember { Prefs(context) }

    val pages = remember { mutableStateListOf<Uri>() }
    var filter by remember { mutableStateOf(ScanFilter.ORIGINAL) }
    var searchable by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    var ocrText by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<File?>(null) }

    val msgUnavailable = stringResource(R.string.scan_unavailable, "%s")
    val msgError = stringResource(R.string.error_generic, "%s")
    val msgDone = stringResource(R.string.pdf_done, "%s")
    val msgOcr = stringResource(R.string.ocr_running)
    val msgCopied = stringResource(R.string.copied)
    val msgSaving = stringResource(R.string.scan_save_pdf)

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages?.let { list ->
                pages.addAll(list.map { it.imageUri })
            }
        }
    }

    fun startScan() {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL) // edge detect, crop, filters, cleanup
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnSuccessListener { sender -> scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            .addOnFailureListener { e -> scope.launch { snackbar.showSnackbar(msgUnavailable.replace("%s", e.message ?: "")) } }
    }

    fun savePdf() = scope.launch {
        busy = msgSaving
        saved = null
        val out = OutputStore.newFile(context, OutputStore.Kind.PDF, "Scan_${OutputStore.timestamp()}")
        try {
            val size = prefs.pageSize.takeIf { it != PageSize.FIT } ?: PageSize.A4
            PdfBuilder(size).use { builder ->
                for ((i, uri) in pages.withIndex()) {
                    busy = "$msgSaving ${i + 1}/${pages.size}"
                    val bmp = withContext(Dispatchers.IO) {
                        ScanProcessing.applyFilter(Bitmaps.decode(context, uri, SCAN_MAX_DIM), filter)
                    }
                    val text = if (searchable) runCatching { ScanProcessing.recognize(bmp) }.getOrNull() else null
                    builder.addImage(bmp, margin = 0f) { canvas, dst ->
                        if (text != null) ScanProcessing.drawTextLayer(canvas, dst, bmp.width, bmp.height, text)
                    }
                    bmp.recycle()
                }
                withContext(Dispatchers.IO) { builder.writeTo(out) }
            }
            OutputStore.publish(context, out, OutputStore.Kind.PDF)
            saved = out
            snackbar.showSnackbar(msgDone.replace("%s", out.name))
        } catch (e: Exception) {
            out.delete()
            snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
        } finally {
            busy = null
        }
    }

    fun extractText() = scope.launch {
        busy = msgOcr
        try {
            val sb = StringBuilder()
            for ((i, uri) in pages.withIndex()) {
                val bmp = withContext(Dispatchers.IO) { Bitmaps.decode(context, uri, SCAN_MAX_DIM) }
                val text = ScanProcessing.recognize(bmp).text
                bmp.recycle()
                if (pages.size > 1) sb.append("--- ${i + 1} ---\n")
                sb.append(text.trim()).append("\n\n")
            }
            ocrText = sb.toString().trim()
        } catch (e: Exception) {
            snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
        } finally {
            busy = null
        }
    }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.home_scan_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            if (pages.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.DocumentScanner, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.scan_hint), style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(24.dp))
                    Button(onClick = { startScan() }, modifier = Modifier.height(52.dp)) { Text(stringResource(R.string.scan_start)) }
                }
            } else {

            Text(stringResource(R.string.scan_pages, pages.size), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp))
            LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(pages, key = { i, u -> "$u#$i" }) { index, uri ->
                    Box(Modifier.aspectRatio(0.72f).background(Color.LightGray)) {
                        AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Crop,
                            colorFilter = previewFilter(filter), modifier = Modifier.fillMaxSize())
                        Text("${index + 1}", color = Color.White,
                            modifier = Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(horizontal = 6.dp))
                        Row(Modifier.align(Alignment.TopEnd)) {
                            if (index > 0) FilledTonalIconButton(onClick = { pages.add(index - 1, pages.removeAt(index)) }, Modifier.size(32.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.move_up), Modifier.size(16.dp))
                            }
                            if (index < pages.size - 1) FilledTonalIconButton(onClick = { pages.add(index + 1, pages.removeAt(index)) }, Modifier.size(32.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.move_down), Modifier.size(16.dp))
                            }
                            FilledTonalIconButton(onClick = { pages.removeAt(index) }, Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, stringResource(R.string.remove), Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            ChoiceRow(stringResource(R.string.scan_filter), ScanFilter.entries, filter, { f ->
                stringResource(when (f) {
                    ScanFilter.ORIGINAL -> R.string.filter_original
                    ScanFilter.GRAY -> R.string.filter_gray
                    ScanFilter.BW -> R.string.filter_bw
                    ScanFilter.ENHANCE -> R.string.filter_enhance
                })
            }) { filter = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = searchable, onCheckedChange = { searchable = it })
                Text(stringResource(R.string.scan_searchable), style = MaterialTheme.typography.bodyMedium)
            }
            saved?.let { file ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Share.open(context, file) }, Modifier.weight(1f)) { Text(stringResource(R.string.open)) }
                    OutlinedButton(onClick = { Share.send(context, file) }, Modifier.weight(1f)) { Text(stringResource(R.string.share)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { startScan() }, enabled = busy == null, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.scan_more))
                }
                OutlinedButton(onClick = { extractText() }, enabled = busy == null, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.scan_extract_text))
                }
            }
            Button(onClick = { savePdf() }, enabled = busy == null,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).height(52.dp)) {
                if (busy != null) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.size(12.dp))
                    Text(busy!!)
                } else Text(stringResource(R.string.scan_save_pdf))
            }
            }
        }
    }

    ocrText?.let { text ->
        AlertDialog(
            onDismissRequest = { ocrText = null },
            title = { Text(stringResource(R.string.ocr_title)) },
            text = {
                SelectionContainer(Modifier.height(360.dp).verticalScroll(rememberScrollState())) {
                    Text(text.ifBlank { "—" })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(text))
                    scope.launch { snackbar.showSnackbar(msgCopied) }
                }) { Text(stringResource(R.string.copy)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val f = OutputStore.newFile(context, OutputStore.Kind.TEXT, "Scan_text_${OutputStore.timestamp()}")
                        f.writeText(text)
                        OutputStore.publish(context, f, OutputStore.Kind.TEXT)
                        scope.launch { snackbar.showSnackbar(msgDone.replace("%s", f.name)) }
                        ocrText = null
                    }) { Text(stringResource(R.string.ocr_save_txt)) }
                    TextButton(onClick = { Share.sendText(context, text) }) { Text(stringResource(R.string.share)) }
                }
            },
        )
    }
}

/** Approximate on-screen preview of the selected filter. */
private fun previewFilter(f: ScanFilter): ColorFilter? = when (f) {
    ScanFilter.ORIGINAL -> null
    ScanFilter.GRAY -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    ScanFilter.BW -> ColorFilter.colorMatrix(contrastMatrix(3.2f, 25f, 0f))
    ScanFilter.ENHANCE -> ColorFilter.colorMatrix(contrastMatrix(1.35f, 12f, 1.25f))
}

private fun contrastMatrix(c: Float, b: Float, sat: Float): ColorMatrix {
    val s = ColorMatrix().apply { setToSaturation(sat) }
    val t = 128f * (1 - c) + b
    val k = ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
    s.timesAssign(k)
    return s
}
