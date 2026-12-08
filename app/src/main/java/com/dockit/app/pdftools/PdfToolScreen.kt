package com.dockit.app.pdftools

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.OutputStore
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.BusyState
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.ui.ProgressDialog
import com.dockit.app.ui.ResultCard
import com.dockit.app.ui.formatSize
import com.dockit.convert.PageRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Copies a picked PDF into the cache and reads its page count / encryption. */
suspend fun pickPdf(context: Context, uri: Uri): PickedPdf = withContext(Dispatchers.IO) {
    val name = com.dockit.app.pdf.InputFile.from(context, uri).name
    val f = OutputStore.copyToCache(context, uri)
    val encrypted = PdfTools.isEncrypted(f)
    val pages = if (encrypted) 0 else runCatching { PdfTools.pageCount(f) }.getOrDefault(0)
    PickedPdf(name, f, pages, encrypted)
}

private enum class SplitMode { EXTRACT, RANGES, EVERY }
private enum class Strength(val maxDim: Int, val jpeg: Int) { STRONG(1000, 45), BALANCED(1600, 65), LIGHT(2400, 85) }

@Composable
fun PdfToolScreen(tool: PdfTool, initialPath: String?, onBack: () -> Unit, onOpenPdf: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val busy = remember { BusyState() }
    val pdfs = remember { mutableStateListOf<PickedPdf>() }
    val results = remember { mutableStateListOf<File>() }
    var outName by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<String?>(null) }

    // Options
    var splitMode by remember { mutableStateOf(SplitMode.EXTRACT) }
    var ranges by remember { mutableStateOf("") }
    var everyN by remember { mutableStateOf("1") }
    var strength by remember { mutableStateOf(Strength.BALANCED) }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var allowPrint by remember { mutableStateOf(true) }
    var wmText by remember { mutableStateOf("CONFIDENTIAL") }
    var wmOpacity by remember { mutableFloatStateOf(0.25f) }
    var wmAngle by remember { mutableStateOf(45f) }
    var wmColor by remember { mutableStateOf(0xFF888888.toInt()) }
    var corner by remember { mutableStateOf(Corner.BOTTOM_CENTER) }
    var numFormat by remember { mutableStateOf(NumberFormat.OF_TOTAL) }
    var startAt by remember { mutableStateOf("1") }
    var dpi by remember { mutableStateOf(150) }

    val msgError = stringResource(R.string.error_generic, "%s")
    val msgWorking = stringResource(R.string.working)
    val msgEncrypted = stringResource(R.string.pdf_is_encrypted)
    val msgWrongPw = stringResource(R.string.wrong_password)
    val msgPwMismatch = stringResource(R.string.password_mismatch)

    fun addUris(uris: List<Uri>) {
        scope.launch {
            busy.start(msgWorking)
            try {
                for (u in uris) {
                    val p = pickPdf(context, u)
                    if (tool != PdfTool.MERGE) pdfs.clear()
                    pdfs.add(p)
                    if (outName.isBlank()) outName = p.name.substringBeforeLast('.') + "_" + tool.name.lowercase()
                    if (tool != PdfTool.MERGE) break
                }
            } catch (e: Exception) {
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
            } finally { busy.finish() }
        }
    }

    LaunchedEffect(initialPath) {
        if (initialPath != null && pdfs.isEmpty()) addUris(listOf(Uri.fromFile(File(initialPath))))
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addUris(it) }

    fun execute() {
        val first = pdfs.firstOrNull() ?: return
        if (tool != PdfTool.UNLOCK && pdfs.any { it.encrypted }) {
            scope.launch { snackbar.showSnackbar(msgEncrypted) }; return
        }
        results.clear()
        info = null
        busy.start(msgWorking)
        busy.job = scope.launch {
            try {
                val name = outName.ifBlank { first.name.substringBeforeLast('.') }
                val out: List<File> = when (tool) {
                    PdfTool.MERGE -> listOf(PdfTools.merge(context, pdfs.map { it.file }, name) { busy.progress = it })
                    PdfTool.SPLIT -> when (splitMode) {
                        SplitMode.EXTRACT -> listOf(PdfTools.extract(context, first.file, PageRange.pages(PageRange.parse(ranges, first.pages)), name))
                        SplitMode.RANGES -> PdfTools.split(context, first.file, PageRange.parse(ranges, first.pages), name)
                        SplitMode.EVERY -> PdfTools.split(context, first.file,
                            PageRange.chunks(first.pages, everyN.toIntOrNull()?.takeIf { it > 0 } ?: 1), name)
                    }
                    PdfTool.COMPRESS -> {
                        val f = PdfTools.compress(context, first.file, strength.maxDim, strength.jpeg, name) { busy.progress = it }
                        info = "${formatSize(first.file.length())} → ${formatSize(f.length())}"
                        listOf(f)
                    }
                    PdfTool.PROTECT -> {
                        if (password != password2) throw IllegalArgumentException(msgPwMismatch)
                        listOf(PdfTools.protect(context, first.file, password, "", allowPrint, name))
                    }
                    PdfTool.UNLOCK -> listOf(PdfTools.unlock(context, first.file, password, name))
                    PdfTool.WATERMARK -> listOf(PdfTools.watermark(context, first.file, wmText, wmOpacity, wmAngle, wmColor, name))
                    PdfTool.PAGE_NUMBERS -> listOf(PdfTools.pageNumbers(context, first.file, corner, numFormat,
                        startAt.toIntOrNull() ?: 1, 11f, name))
                    PdfTool.TO_IMAGES -> PdfTools.toImages(context, first.file, dpi, name) { busy.progress = it }
                    PdfTool.ORGANIZE, PdfTool.SIGN -> emptyList()
                }
                results.addAll(out)
                snackbar.showSnackbar(context.getString(R.string.saved_files, out.size))
            } catch (e: CancellationException) {
                throw e
            } catch (e: WrongPasswordException) {
                snackbar.showSnackbar(msgWrongPw)
            } catch (e: Exception) {
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
            } finally {
                busy.finish()
            }
        }
    }

    Scaffold(topBar = { BackTopBar(stringResource(tool.title), onBack) }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(tool.desc), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)

                pdfs.forEachIndexed { i, p ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PictureAsPdf, null, tint = MaterialTheme.colorScheme.error)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (if (p.encrypted) "🔒 " else "${stringResource(R.string.scan_pages, p.pages)} · ") + formatSize(p.file.length()),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                                )
                            }
                            if (tool == PdfTool.MERGE) {
                                IconButton(onClick = { pdfs.add(i - 1, pdfs.removeAt(i)) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, null) }
                                IconButton(onClick = { pdfs.add(i + 1, pdfs.removeAt(i)) }, enabled = i < pdfs.size - 1) { Icon(Icons.Default.KeyboardArrowDown, null) }
                            }
                            IconButton(onClick = { pdfs.removeAt(i) }) { Icon(Icons.Default.Close, stringResource(R.string.remove)) }
                        }
                    }
                }
                OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(if (pdfs.isEmpty() || tool == PdfTool.MERGE) R.string.pick_pdf else R.string.change_pdf))
                }

                if (pdfs.isNotEmpty()) {
                    when (tool) {
                        PdfTool.SPLIT -> {
                            ChoiceRow(stringResource(R.string.split_mode), SplitMode.entries, splitMode, {
                                stringResource(when (it) {
                                    SplitMode.EXTRACT -> R.string.split_extract
                                    SplitMode.RANGES -> R.string.split_ranges
                                    SplitMode.EVERY -> R.string.split_every
                                })
                            }) { splitMode = it }
                            if (splitMode == SplitMode.EVERY) {
                                OutlinedTextField(everyN, { everyN = it.filter(Char::isDigit) }, singleLine = true,
                                    label = { Text(stringResource(R.string.split_every_n)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                            } else {
                                OutlinedTextField(ranges, { ranges = it }, singleLine = true,
                                    label = { Text(stringResource(R.string.page_ranges)) },
                                    placeholder = { Text("1-3, 5, 8-") },
                                    supportingText = { Text(stringResource(R.string.page_ranges_help)) }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        PdfTool.COMPRESS -> ChoiceRow(stringResource(R.string.compress_level), Strength.entries, strength, {
                            stringResource(when (it) {
                                Strength.STRONG -> R.string.compress_strong
                                Strength.BALANCED -> R.string.compress_balanced
                                Strength.LIGHT -> R.string.compress_light
                            })
                        }) { strength = it }
                        PdfTool.PROTECT -> {
                            PasswordField(password, { password = it }, stringResource(R.string.password))
                            PasswordField(password2, { password2 = it }, stringResource(R.string.password_confirm))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(allowPrint, { allowPrint = it })
                                Text(stringResource(R.string.allow_print))
                            }
                        }
                        PdfTool.UNLOCK -> PasswordField(password, { password = it }, stringResource(R.string.password))
                        PdfTool.WATERMARK -> {
                            OutlinedTextField(wmText, { wmText = it }, singleLine = true, label = { Text(stringResource(R.string.watermark_text)) },
                                modifier = Modifier.fillMaxWidth())
                            Text(stringResource(R.string.opacity) + " ${(wmOpacity * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                            Slider(wmOpacity, { wmOpacity = it }, valueRange = 0.05f..0.8f)
                            ChoiceRow(stringResource(R.string.angle), listOf(0f, 30f, 45f, 90f), wmAngle, { "${it.toInt()}°" }) { wmAngle = it }
                            ChoiceRow(stringResource(R.string.color), listOf(0xFF888888.toInt(), 0xFFD32F2F.toInt(), 0xFF1E5BD8.toInt(), 0xFF000000.toInt()), wmColor, {
                                when (it) {
                                    0xFFD32F2F.toInt() -> stringResource(R.string.color_red)
                                    0xFF1E5BD8.toInt() -> stringResource(R.string.color_blue)
                                    0xFF000000.toInt() -> stringResource(R.string.color_black)
                                    else -> stringResource(R.string.color_gray)
                                }
                            }) { wmColor = it }
                        }
                        PdfTool.PAGE_NUMBERS -> {
                            CornerChoice(corner) { corner = it }
                            ChoiceRow(stringResource(R.string.number_format), NumberFormat.entries, numFormat, {
                                when (it) { NumberFormat.PLAIN -> "1"; NumberFormat.OF_TOTAL -> "1 / 10"; NumberFormat.PAGE_OF -> "Page 1 of 10" }
                            }) { numFormat = it }
                            OutlinedTextField(startAt, { startAt = it.filter(Char::isDigit) }, singleLine = true,
                                label = { Text(stringResource(R.string.start_at)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                        }
                        PdfTool.TO_IMAGES -> ChoiceRow(stringResource(R.string.image_dpi), listOf(100, 150, 200, 300), dpi, { "$it dpi" }) { dpi = it }
                        else -> {}
                    }
                    if (tool != PdfTool.TO_IMAGES) {
                        OutlinedTextField(outName, { outName = it }, singleLine = true,
                            label = { Text(stringResource(R.string.pdf_output_name)) }, modifier = Modifier.fillMaxWidth())
                    }
                }

                info?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
                results.forEach { f -> ResultCard(f, onOpenPdf) }
                Spacer(Modifier.height(16.dp))
            }
            val enough = if (tool == PdfTool.MERGE) pdfs.size >= 2 else pdfs.isNotEmpty()
            Button(onClick = { execute() }, enabled = enough && !busy.active,
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp)) {
                Text(stringResource(tool.title))
            }
        }
    }
    ProgressDialog(busy)
}

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(value, onChange, singleLine = true, label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
}

@Composable
fun CornerChoice(corner: Corner, onSelect: (Corner) -> Unit) {
    ChoiceRow(stringResource(R.string.position), Corner.entries, corner, {
        stringResource(when (it) {
            Corner.BOTTOM_RIGHT -> R.string.pos_bottom_right
            Corner.BOTTOM_CENTER -> R.string.pos_bottom_center
            Corner.BOTTOM_LEFT -> R.string.pos_bottom_left
            Corner.TOP_RIGHT -> R.string.pos_top_right
            Corner.TOP_CENTER -> R.string.pos_top_center
            Corner.TOP_LEFT -> R.string.pos_top_left
        })
    }, onSelect)
}
