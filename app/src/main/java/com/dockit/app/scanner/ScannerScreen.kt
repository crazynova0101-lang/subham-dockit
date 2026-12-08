package com.dockit.app.scanner

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import com.dockit.app.pdftools.PdfTools
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.BusyState
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.ui.ProgressDialog
import com.dockit.app.ui.ResultCard
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val SCAN_MAX_DIM = 2400

/** One scanned page; [filter] null means "use the global filter". */
private data class ScanPage(val uri: Uri, val rotation: Int = 0, val filter: ScanFilter? = null, val key: Long = System.nanoTime())

private enum class ScanMode { FULL, BASIC }

@Composable
fun ScannerScreen(onBack: () -> Unit, onOpenPdf: (File) -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val prefs = remember { Prefs(context) }
    val busy = remember { BusyState() }

    val pages = remember { mutableStateListOf<ScanPage>() }
    var filter by remember { mutableStateOf(ScanFilter.ORIGINAL) }
    var mode by remember { mutableStateOf(ScanMode.FULL) }
    var searchable by remember { mutableStateOf(true) }
    var compress by remember { mutableStateOf(true) }
    var ocrText by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<File>>(emptyList()) }
    var editing by remember { mutableStateOf<Int?>(null) }

    val msgUnavailable = stringResource(R.string.scan_unavailable, "%s")
    val msgError = stringResource(R.string.error_generic, "%s")
    val msgOcr = stringResource(R.string.ocr_running)
    val msgCopied = stringResource(R.string.copied)
    val msgSaving = stringResource(R.string.scan_save_pdf)
    val msgOptimizing = stringResource(R.string.optimizing)

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages?.let { list ->
                pages.addAll(list.map { ScanPage(it.imageUri) })
            }
        }
    }

    fun startScan() {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(100)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(if (mode == ScanMode.FULL) GmsDocumentScannerOptions.SCANNER_MODE_FULL else GmsDocumentScannerOptions.SCANNER_MODE_BASE)
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnSuccessListener { sender -> scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            .addOnFailureListener { e -> scope.launch { snackbar.showSnackbar(msgUnavailable.replace("%s", e.message ?: "")) } }
    }

    suspend fun processed(p: ScanPage): Bitmap = withContext(Dispatchers.IO) {
        ScanProcessing.applyFilter(Bitmaps.rotate(Bitmaps.decode(context, p.uri, SCAN_MAX_DIM), p.rotation), p.filter ?: filter)
    }

    fun savePdf() {
        busy.start(msgSaving)
        results = emptyList()
        busy.job = scope.launch {
            val out = OutputStore.newFile(context, OutputStore.Kind.PDF, "Scan_${OutputStore.timestamp()}")
            try {
                val size = prefs.pageSize.takeIf { it != PageSize.FIT } ?: PageSize.A4
                PdfBuilder(size).use { builder ->
                    for ((i, p) in pages.withIndex()) {
                        busy.message = "$msgSaving ${i + 1}/${pages.size}"
                        busy.progress = i.toFloat() / pages.size * 0.85f
                        val bmp = processed(p)
                        val text = if (searchable) runCatching { ScanProcessing.recognize(bmp) }.getOrNull() else null
                        builder.addImage(bmp, margin = 0f) { canvas, dst ->
                            if (text != null) ScanProcessing.drawTextLayer(canvas, dst, bmp.width, bmp.height, text)
                        }
                        bmp.recycle()
                    }
                    withContext(Dispatchers.IO) { builder.writeTo(out) }
                }
                if (compress) {
                    busy.message = msgOptimizing; busy.progress = 0.9f
                    val q = prefs.quality
                    runCatching { PdfTools.compressFile(out, q.maxDim, q.jpeg) }
                }
                OutputStore.publish(context, out, OutputStore.Kind.PDF)
                results = listOf(out)
            } catch (e: CancellationException) {
                out.delete(); throw e
            } catch (e: Exception) {
                out.delete()
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
            } finally { busy.finish() }
        }
    }

    fun saveImages() {
        busy.start(msgSaving)
        results = emptyList()
        busy.job = scope.launch {
            try {
                val base = "Scan_${OutputStore.timestamp()}"
                val out = ArrayList<File>()
                for ((i, p) in pages.withIndex()) {
                    busy.progress = i.toFloat() / pages.size
                    val bmp = processed(p)
                    val f = OutputStore.newFile(context, OutputStore.Kind.IMAGE, "${base}_${i + 1}")
                    withContext(Dispatchers.IO) {
                        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, prefs.quality.jpeg, it) }
                        OutputStore.publish(context, f, OutputStore.Kind.IMAGE)
                    }
                    bmp.recycle()
                    out.add(f)
                }
                results = out
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
            } finally { busy.finish() }
        }
    }

    fun extractText(only: Int? = null) {
        busy.start(msgOcr)
        busy.job = scope.launch {
            try {
                val sb = StringBuilder()
                val targets = if (only != null) listOf(only) else pages.indices.toList()
                for ((n, i) in targets.withIndex()) {
                    busy.progress = n.toFloat() / targets.size
                    val bmp = withContext(Dispatchers.IO) { Bitmaps.rotate(Bitmaps.decode(context, pages[i].uri, SCAN_MAX_DIM), pages[i].rotation) }
                    val text = ScanProcessing.recognize(bmp).text
                    bmp.recycle()
                    if (targets.size > 1) sb.append("--- ${i + 1} ---\n")
                    sb.append(text.trim()).append("\n\n")
                }
                ocrText = sb.toString().trim()
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
            } finally { busy.finish() }
        }
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.home_scan_title), onBack) }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            if (pages.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(140.dp).clip(RoundedCornerShape(40.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.DocumentScanner, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(stringResource(R.string.scan_hint), style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(24.dp))
                    ChoiceRow(stringResource(R.string.scan_mode), ScanMode.entries, mode, {
                        stringResource(if (it == ScanMode.FULL) R.string.scan_mode_full else R.string.scan_mode_basic)
                    }) { mode = it }
                    Button(onClick = { startScan() }, modifier = Modifier.padding(top = 16.dp).height(56.dp).fillMaxWidth()) {
                        Text(stringResource(R.string.scan_start))
                    }
                }
            } else {
                Text(stringResource(R.string.scan_pages, pages.size) + " · " + stringResource(R.string.scan_tap_edit),
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 8.dp))
                LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(pages, key = { _, p -> p.key }) { index, p ->
                        Box(Modifier.aspectRatio(0.72f).clip(RoundedCornerShape(10.dp)).background(Color.LightGray).clickable { editing = index }) {
                            AsyncImage(model = p.uri, contentDescription = null, contentScale = ContentScale.Fit,
                                colorFilter = previewFilter(p.filter ?: filter), modifier = Modifier.fillMaxSize().rotate(p.rotation.toFloat()))
                            Text("${index + 1}", color = Color.White,
                                modifier = Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(horizontal = 6.dp))
                            FilledTonalIconButton(onClick = { pages.removeAt(index) }, Modifier.align(Alignment.TopEnd).size(30.dp)) {
                                Icon(Icons.Default.Close, stringResource(R.string.remove), Modifier.size(16.dp))
                            }
                        }
                    }
                }
                ChoiceRow(stringResource(R.string.scan_filter), ScanFilter.entries, filter, { filterName(it) }) { filter = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = searchable, onCheckedChange = { searchable = it })
                    Text(stringResource(R.string.scan_searchable), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Checkbox(checked = compress, onCheckedChange = { compress = it })
                    Text(stringResource(R.string.compress_short), style = MaterialTheme.typography.bodySmall)
                }
                results.firstOrNull()?.let { ResultCard(it, onOpenPdf) }
                if (results.size > 1) Text(stringResource(R.string.saved_files, results.size), color = MaterialTheme.colorScheme.primary)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { startScan() }, enabled = !busy.active, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.scan_more_short)) }
                    OutlinedButton(onClick = { extractText() }, enabled = !busy.active, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ocr_short)) }
                    OutlinedButton(onClick = { saveImages() }, enabled = !busy.active, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.save_images)) }
                }
                Button(onClick = { savePdf() }, enabled = !busy.active,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).height(52.dp)) { Text(stringResource(R.string.scan_save_pdf)) }
            }
        }
    }
    ProgressDialog(busy)

    editing?.let { i ->
        val p = pages.getOrNull(i)
        if (p == null) { editing = null; return@let }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.edit_page, i + 1)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AsyncImage(model = p.uri, contentDescription = null, contentScale = ContentScale.Fit,
                        colorFilter = previewFilter(p.filter ?: filter),
                        modifier = Modifier.fillMaxWidth().height(240.dp).rotate(p.rotation.toFloat()))
                    ChoiceRow(stringResource(R.string.scan_filter), listOf<ScanFilter?>(null) + ScanFilter.entries, p.filter, {
                        if (it == null) stringResource(R.string.filter_same_as_all) else filterName(it)
                    }) { pages[i] = p.copy(filter = it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalIconButton(onClick = { pages[i] = p.copy(rotation = (p.rotation + 90) % 360) }) {
                            Icon(Icons.Default.RotateRight, stringResource(R.string.rotate))
                        }
                        FilledTonalIconButton(onClick = { if (i > 0) { pages.add(i - 1, pages.removeAt(i)); editing = i - 1 } }, enabled = i > 0) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.move_up))
                        }
                        FilledTonalIconButton(onClick = { if (i < pages.size - 1) { pages.add(i + 1, pages.removeAt(i)); editing = i + 1 } },
                            enabled = i < pages.size - 1) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.move_down))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null; extractText(i) }) { Text(stringResource(R.string.ocr_short)) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.done)) } },
        )
    }

    ocrText?.let { text ->
        AlertDialog(
            onDismissRequest = { ocrText = null },
            title = { Text(stringResource(R.string.ocr_title)) },
            text = {
                SelectionContainer(Modifier.height(360.dp).verticalScroll(rememberScrollState())) { Text(text.ifBlank { "—" }) }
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
                        results = listOf(f)
                        ocrText = null
                    }) { Text(stringResource(R.string.ocr_save_txt)) }
                    TextButton(onClick = { Share.sendText(context, text) }) { Text(stringResource(R.string.share)) }
                }
            },
        )
    }
}

@Composable
private fun filterName(f: ScanFilter): String = stringResource(when (f) {
    ScanFilter.ORIGINAL -> R.string.filter_original
    ScanFilter.GRAY -> R.string.filter_gray
    ScanFilter.BW -> R.string.filter_bw
    ScanFilter.ENHANCE -> R.string.filter_enhance
})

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
