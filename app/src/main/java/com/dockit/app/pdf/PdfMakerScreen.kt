package com.dockit.app.pdf

import android.app.Activity
import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.HtmlRenderer
import com.dockit.app.core.OutputStore
import com.dockit.app.core.PageSize
import com.dockit.app.core.Prefs
import com.dockit.app.core.Share
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.ui.formatSize
import kotlinx.coroutines.launch
import java.io.File

/**
 * PDF Maker. In [mergeMode] only PDF files can be picked (Merge PDFs tool).
 * [initialUris] come from "Share to DocKit".
 */
@Composable
fun PdfMakerScreen(mergeMode: Boolean, initialUris: List<Uri>, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val items = remember { mutableStateListOf<InputFile>() }
    var outName by remember { mutableStateOf("") }
    var pageSize by remember { mutableStateOf(prefs.pageSize) }
    val hasKey = remember { prefs.cloudConvertKey.isNotBlank() }
    var online by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<File?>(null) }

    fun addUris(uris: List<Uri>) {
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val f = InputFile.from(context, uri)
            if (!mergeMode || f.kind == InputKind.PDF) items.add(f)
        }
        if (outName.isBlank()) items.firstOrNull()?.let { outName = it.name.substringBeforeLast('.') }
    }

    LaunchedEffect(Unit) { if (initialUris.isNotEmpty() && items.isEmpty()) addUris(initialUris) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        addUris(uris)
    }
    val mimeTypes = if (mergeMode) arrayOf("application/pdf") else arrayOf("*/*")

    val msgConverting = stringResource(R.string.pdf_converting, "%s")
    val msgDone = stringResource(R.string.pdf_done, "%s")
    val msgError = stringResource(R.string.error_generic, "%s")
    val msgUnsupported = stringResource(R.string.error_unsupported, "%s")

    fun create() {
        val inputs = items.toList()
        scope.launch {
            result = null
            val out = OutputStore.newFile(context, OutputStore.Kind.PDF, outName)
            try {
                val converter = PdfConverter(activity, pageSize, cloudKey = if (online) prefs.cloudConvertKey else null)
                converter.convert(inputs, out) { name -> busy = msgConverting.replace("%s", name) }
                OutputStore.publish(context, out, OutputStore.Kind.PDF)
                result = out
                snackbar.showSnackbar(msgDone.replace("%s", out.name))
            } catch (e: UnsupportedInputException) {
                out.delete()
                snackbar.showSnackbar(msgUnsupported.replace("%s", e.fileName))
            } catch (e: Exception) {
                out.delete()
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: e.javaClass.simpleName))
            } finally {
                busy = null
            }
        }
    }

    val title = stringResource(if (mergeMode) R.string.home_merge_title else R.string.home_pdf_title)
    Scaffold(
        topBar = { BackTopBar(title, onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            if (items.isEmpty()) {
                Text(
                    stringResource(if (mergeMode) R.string.pdf_merge_empty else R.string.pdf_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(items, key = { i, it -> "${it.uri}#$i" }) { index, item ->
                    FileRow(
                        item = item,
                        canUp = index > 0,
                        canDown = index < items.size - 1,
                        onUp = { items.add(index - 1, items.removeAt(index)) },
                        onDown = { items.add(index + 1, items.removeAt(index)) },
                        onRemove = { items.removeAt(index) },
                    )
                }
                item {
                    OutlinedButton(onClick = { picker.launch(mimeTypes) }, enabled = busy == null,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.pdf_add_files))
                    }
                }
                if (items.isNotEmpty()) item {
                    Column {
                        OutlinedTextField(
                            value = outName, onValueChange = { outName = it },
                            label = { Text(stringResource(R.string.pdf_output_name)) },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        if (!mergeMode) {
                            ChoiceRow(stringResource(R.string.pdf_page_size), PageSize.entries, pageSize, { it.label }) { pageSize = it }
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
                                    enabled = busy == null,
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                ) { Text(stringResource(R.string.pdf_print)) }
                            }
                        }
                        Spacer(Modifier.height(80.dp))
                    }
                }
            }

            result?.let { file ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Share.open(context, file) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.open)) }
                    OutlinedButton(onClick = { Share.send(context, file) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.share)) }
                }
            }
            Button(
                onClick = { create() },
                enabled = items.isNotEmpty() && busy == null && (!mergeMode || items.size >= 2),
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(52.dp),
            ) {
                if (busy != null) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.size(12.dp))
                    Text(busy!!, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Text(stringResource(if (mergeMode) R.string.pdf_merge_create else R.string.pdf_create))
                }
            }
        }
    }
}

@Composable
private fun FileRow(item: InputFile, canUp: Boolean, canDown: Boolean, onUp: () -> Unit, onDown: () -> Unit, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(iconFor(item.kind), null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                val extra = if (item.needsOnline) " · online" else ""
                Text("${item.kind.name.lowercase()} ${formatSize(item.size)}$extra",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            IconButton(onClick = onUp, enabled = canUp) { Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.move_up)) }
            IconButton(onClick = onDown, enabled = canDown) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.move_down)) }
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
