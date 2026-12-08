package com.dockit.app.pdf

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.dockit.app.R
import com.dockit.app.core.HtmlRenderer
import com.dockit.app.core.OutputStore
import com.dockit.app.core.PageSize
import com.dockit.app.core.Prefs
import com.dockit.app.core.Quality
import com.dockit.app.pdftools.PdfTools
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.BusyState
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.ui.ProgressDialog
import com.dockit.app.ui.ResultCard
import com.dockit.app.ui.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

/** PDF Maker: any supported files (or files shared from other apps) → one PDF. */
@Composable
fun PdfMakerScreen(initialUris: List<Uri>, onBack: () -> Unit, onOpenPdf: (File) -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val busy = remember { BusyState() }

    val items = remember { mutableStateListOf<InputFile>() }
    var outName by remember { mutableStateOf("") }
    var pageSize by remember { mutableStateOf(prefs.pageSize) }
    var quality by remember { mutableStateOf(prefs.quality) }
    val hasKey = remember { prefs.cloudConvertKey.isNotBlank() }
    var online by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<File?>(null) }

    fun addUris(uris: List<Uri>) {
        for (uri in uris) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            items.add(InputFile.from(context, uri))
        }
        if (outName.isBlank()) items.firstOrNull()?.let { outName = it.name.substringBeforeLast('.') }
    }

    LaunchedEffect(Unit) { if (initialUris.isNotEmpty() && items.isEmpty()) addUris(initialUris) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addUris(it) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { addUris(it) }

    val msgError = stringResource(R.string.error_generic, "%s")
    val msgUnsupported = stringResource(R.string.error_unsupported, "%s")
    val msgConverting = stringResource(R.string.pdf_converting, "%s")
    val msgCompressing = stringResource(R.string.optimizing)

    fun create() {
        val inputs = items.toList()
        result = null
        busy.start(msgConverting.replace("%s", inputs.first().name))
        busy.job = scope.launch {
            val out = OutputStore.newFile(context, OutputStore.Kind.PDF, outName)
            try {
                val converter = PdfConverter(activity, pageSize, quality.maxDim, cloudKey = if (online) prefs.cloudConvertKey else null)
                converter.convert(inputs, out) { name, f ->
                    busy.message = msgConverting.replace("%s", name)
                    busy.progress = f * 0.9f
                }
                if (inputs.any { it.kind == InputKind.IMAGE }) {
                    busy.message = msgCompressing
                    runCatching { PdfTools.compressFile(out, quality.maxDim, quality.jpeg) }
                }
                busy.progress = 1f
                OutputStore.publish(context, out, OutputStore.Kind.PDF)
                result = out
            } catch (e: CancellationException) {
                out.delete(); throw e
            } catch (e: UnsupportedInputException) {
                out.delete(); snackbar.showSnackbar(msgUnsupported.replace("%s", e.fileName))
            } catch (e: Exception) {
                out.delete(); snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
            } finally {
                busy.finish()
            }
        }
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.home_pdf_title), onBack) }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AddButton(Icons.Default.PhotoLibrary, stringResource(R.string.add_photos), Modifier.weight(1f)) {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        AddButton(Icons.Default.UploadFile, stringResource(R.string.pdf_add_files), Modifier.weight(1f)) {
                            picker.launch(arrayOf("*/*"))
                        }
                    }
                }
                if (items.isEmpty()) item {
                    Text(stringResource(R.string.pdf_empty), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
                }
                itemsIndexed(items, key = { i, it -> "${it.uri}#$i" }) { index, item ->
                    FileRow(
                        item = item,
                        canUp = index > 0,
                        canDown = index < items.size - 1,
                        onUp = { items.add(index - 1, items.removeAt(index)) },
                        onDown = { items.add(index + 1, items.removeAt(index)) },
                        onRotate = { items[index] = item.copy(rotation = (item.rotation + 90) % 360) },
                        onRemove = { items.removeAt(index) },
                    )
                }
                if (items.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = outName, onValueChange = { outName = it },
                            label = { Text(stringResource(R.string.pdf_output_name)) },
                            singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                        ChoiceRow(stringResource(R.string.pdf_page_size), PageSize.entries, pageSize, { it.label }) { pageSize = it }
                        if (items.any { it.kind == InputKind.IMAGE }) {
                            ChoiceRow(stringResource(R.string.image_quality), Quality.entries, quality, {
                                stringResource(when (it) { Quality.LOW -> R.string.quality_low; Quality.MEDIUM -> R.string.quality_medium; Quality.HIGH -> R.string.quality_high })
                            }) { quality = it }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.pdf_online))
                                if (!hasKey) Text(stringResource(R.string.pdf_online_need_key),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                            }
                            Switch(checked = online, onCheckedChange = { online = it }, enabled = hasKey)
                        }
                        val single = items.singleOrNull()
                        if (single != null && single.kind in setOf(InputKind.DOCX, InputKind.XLSX, InputKind.PPTX, InputKind.HTML, InputKind.TEXT)) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        runCatching { PdfConverter(activity, pageSize).htmlFor(single) }
                                            .onSuccess { r -> r?.let { HtmlRenderer.systemPrint(activity, it.first, outName.ifBlank { "DocKit" }, it.second) } }
                                            .onFailure { snackbar.showSnackbar(msgError.replace("%s", it.message ?: "")) }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.pdf_print)) }
                        }
                        result?.let { ResultCard(it, onOpenPdf) }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
            Button(
                onClick = { create() },
                enabled = items.isNotEmpty() && !busy.active,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(52.dp),
            ) { Text(stringResource(R.string.pdf_create) + if (items.size > 1) " (${items.size})" else "") }
        }
    }
    ProgressDialog(busy)
}

@Composable
private fun AddButton(icon: ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier.height(84.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun FileRow(item: InputFile, canUp: Boolean, canDown: Boolean, onUp: () -> Unit, onDown: () -> Unit, onRotate: () -> Unit, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center) {
                if (item.kind == InputKind.IMAGE) {
                    AsyncImage(item.uri, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().rotate(item.rotation.toFloat()))
                } else Icon(iconFor(item.kind), null, tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                val extra = if (item.needsOnline) " · online" else ""
                Text("${item.kind.name.lowercase()} ${formatSize(item.size)}$extra",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            if (item.kind == InputKind.IMAGE) IconButton(onClick = onRotate) { Icon(Icons.Default.RotateRight, stringResource(R.string.rotate)) }
            Column {
                IconButton(onClick = onUp, enabled = canUp, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.move_up)) }
                IconButton(onClick = onDown, enabled = canDown, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.move_down)) }
            }
            IconButton(onClick = onRemove) { Icon(Icons.Default.Close, stringResource(R.string.remove)) }
        }
    }
}

private fun iconFor(kind: InputKind): ImageVector = when (kind) {
    InputKind.IMAGE -> Icons.Default.Image
    InputKind.PDF -> Icons.Default.PictureAsPdf
    InputKind.XLSX -> Icons.Default.TableChart
    InputKind.PPTX -> Icons.Default.Slideshow
    InputKind.HTML -> Icons.Default.Web
    else -> Icons.Default.Description
}
