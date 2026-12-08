package com.dockit.app.pdftools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.BusyState
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.ui.ProgressDialog
import com.dockit.app.ui.ResultCard
import com.dockit.convert.PageRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max
import kotlin.math.min

private val inkColors = listOf(Color(0xFF111111), Color(0xFF1A3FB8), Color(0xFFB71C1C))

@Composable
fun SignatureScreen(initialPath: String?, onBack: () -> Unit, onOpenPdf: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val busy = remember { BusyState() }
    val savedSig = remember { File(context.filesDir, "signature.png") }

    var picked by remember { mutableStateOf<PickedPdf?>(null) }
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    var ink by remember { mutableStateOf(inkColors[0]) }
    var savedBitmap by remember { mutableStateOf(if (savedSig.exists()) BitmapFactory.decodeFile(savedSig.path) else null) }
    var useSaved by remember { mutableStateOf(savedBitmap != null) }
    var pagesSpec by remember { mutableStateOf("") }
    var corner by remember { mutableStateOf(Corner.BOTTOM_RIGHT) }
    var size by remember { mutableFloatStateOf(0.3f) }
    var result by remember { mutableStateOf<File?>(null) }

    val msgError = stringResource(R.string.error_generic, "%s")
    val msgEncrypted = stringResource(R.string.pdf_is_encrypted)
    val msgWorking = stringResource(R.string.working)
    val msgDraw = stringResource(R.string.sign_draw_first)

    fun open(uri: Uri) = scope.launch {
        busy.start(msgWorking)
        try {
            val p = pickPdf(context, uri)
            if (p.encrypted) snackbar.showSnackbar(msgEncrypted)
            else { picked = p; pagesSpec = p.pages.toString(); result = null }
        } catch (e: Exception) {
            snackbar.showSnackbar(msgError.replace("%s", e.message ?: ""))
        } finally { busy.finish() }
    }
    LaunchedEffect(initialPath) { if (initialPath != null) open(Uri.fromFile(File(initialPath))) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::open) }

    /** Renders the drawn strokes to a tightly-cropped transparent bitmap. */
    fun strokesBitmap(): Bitmap? {
        val all = strokes.flatten()
        if (all.isEmpty() || padSize.width == 0) return null
        val stroke = 6f
        val minX = max(0f, all.minOf { it.x } - 12); val minY = max(0f, all.minOf { it.y } - 12)
        val maxX = min(padSize.width.toFloat(), all.maxOf { it.x } + 12); val maxY = min(padSize.height.toFloat(), all.maxOf { it.y } + 12)
        val w = max(1, (maxX - minX).toInt()); val h = max(1, (maxY - minY).toInt())
        val bmp = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.scale(2f, 2f); c.translate(-minX, -minY)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink.toArgb(); style = Paint.Style.STROKE; strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        for (s in strokes) {
            val path = android.graphics.Path()
            s.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            if (s.size == 1) path.lineTo(s[0].x + 0.1f, s[0].y)
            c.drawPath(path, paint)
        }
        return bmp
    }

    fun apply() {
        val p = picked ?: return
        val sig = if (useSaved) savedBitmap else strokesBitmap()
        if (sig == null) { scope.launch { snackbar.showSnackbar(msgDraw) }; return }
        if (!useSaved) {
            runCatching { savedSig.outputStream().use { sig.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            savedBitmap = sig
        }
        busy.start(msgWorking)
        busy.job = scope.launch {
            try {
                val pages = PageRange.pages(PageRange.parse(pagesSpec, p.pages))
                result = PdfTools.sign(context, p.file, sig, pages, corner, size, p.name.substringBeforeLast('.') + "_signed")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: ""))
            } finally { busy.finish() }
        }
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.tool_sign), onBack) }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                Text(picked?.name ?: stringResource(R.string.pick_pdf))
            }

            val saved = savedBitmap
            if (saved != null) {
                ChoiceRow(stringResource(R.string.signature), listOf(true, false), useSaved, {
                    stringResource(if (it) R.string.sign_use_saved else R.string.sign_draw_new)
                }) { useSaved = it }
            }
            if (useSaved && saved != null) {
                Box(Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Image(saved.asImageBitmap(), null, Modifier.padding(12.dp))
                }
            } else {
                Text(stringResource(R.string.sign_draw_here), style = MaterialTheme.typography.labelLarge)
                Box(
                    Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .onSizeChanged { padSize = it }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { current = listOf(it) },
                                onDrag = { change, _ -> change.consume(); current = current + change.position },
                                onDragEnd = { strokes.add(current); current = emptyList() },
                                onDragCancel = { strokes.add(current); current = emptyList() },
                            )
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        for (s in strokes + listOf(current)) {
                            if (s.isEmpty()) continue
                            val path = Path().apply { s.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
                            drawPath(path, ink, style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    inkColors.forEach { c ->
                        TextButton(onClick = { ink = c }) {
                            Text(if (c == ink) "⬤" else "●", color = c, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { strokes.clear() }) { Text(stringResource(R.string.clear)) }
                }
            }

            picked?.let { p ->
                OutlinedTextField(pagesSpec, { pagesSpec = it }, singleLine = true,
                    label = { Text(stringResource(R.string.sign_pages)) }, supportingText = { Text("1-${p.pages}, all") },
                    modifier = Modifier.fillMaxWidth())
                CornerChoice(corner) { corner = it }
                Text(stringResource(R.string.size) + " ${(size * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                Slider(size, { size = it }, valueRange = 0.1f..0.6f)
            }
            result?.let { ResultCard(it, onOpenPdf) }
            Button(onClick = { apply() }, enabled = picked != null && !busy.active,
                modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.sign_apply)) }
        }
    }
    ProgressDialog(busy)
}
