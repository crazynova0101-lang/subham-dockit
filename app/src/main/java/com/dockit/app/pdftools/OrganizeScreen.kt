package com.dockit.app.pdftools

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.PdfPageLoader
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.BusyState
import com.dockit.app.ui.ProgressDialog
import com.dockit.app.ui.ResultCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

private data class OrgPage(val source: Int, val rotation: Int, val key: Int)

/** Reorder, rotate and delete pages with thumbnails. */
@Composable
fun OrganizeScreen(initialPath: String?, onBack: () -> Unit, onOpenPdf: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val busy = remember { BusyState() }
    var picked by remember { mutableStateOf<PickedPdf?>(null) }
    var loader by remember { mutableStateOf<PdfPageLoader?>(null) }
    val pages = remember { mutableStateListOf<OrgPage>() }
    var result by remember { mutableStateOf<File?>(null) }
    val msgError = stringResource(R.string.error_generic, "%s")
    val msgEncrypted = stringResource(R.string.pdf_is_encrypted)
    val msgWorking = stringResource(R.string.working)

    fun open(uri: Uri) = scope.launch {
        busy.start(msgWorking)
        try {
            val p = pickPdf(context, uri)
            if (p.encrypted) { snackbar.showSnackbar(msgEncrypted); return@launch }
            loader?.close()
            loader = PdfPageLoader(p.file)
            picked = p
            pages.clear()
            repeat(p.pages) { pages.add(OrgPage(it, 0, it)) }
            result = null
        } catch (e: Exception) {
            snackbar.showSnackbar(msgError.replace("%s", e.message ?: ""))
        } finally { busy.finish() }
    }

    DisposableEffect(Unit) { onDispose { loader?.close() } }
    LaunchedEffect(initialPath) { if (initialPath != null) open(Uri.fromFile(File(initialPath))) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::open) }

    fun save() {
        val p = picked ?: return
        busy.start(msgWorking)
        busy.job = scope.launch {
            try {
                result = PdfTools.organize(context, p.file, pages.map { PageEdit(it.source, it.rotation) },
                    p.name.substringBeforeLast('.') + "_organized")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(msgError.replace("%s", e.message ?: ""))
            } finally { busy.finish() }
        }
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.tool_organize), onBack) }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
            if (picked == null) {
                Text(stringResource(R.string.tool_organize_desc), modifier = Modifier.padding(vertical = 16.dp))
                Button(onClick = { picker.launch(arrayOf("application/pdf")) }) { Text(stringResource(R.string.pick_pdf)) }
            } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.scan_pages, pages.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }) { Text(stringResource(R.string.change_pdf)) }
            }
            LazyVerticalGrid(GridCells.Adaptive(120.dp), Modifier.weight(1f).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(pages, key = { _, p -> p.key }) { i, p ->
                    Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).padding(6.dp), contentAlignment = Alignment.Center) {
                            val l = loader
                            val bmp by produceState<Bitmap?>(null, l, p.source) { value = l?.render(p.source, 240) }
                            val b = bmp
                            if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().rotate(p.rotation.toFloat()))
                            else CircularProgressIndicator(Modifier.size(24.dp))
                            Text("${i + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.TopStart))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            IconButton(onClick = { pages.add(i - 1, pages.removeAt(i)) }, enabled = i > 0, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.move_up), Modifier.size(18.dp))
                            }
                            IconButton(onClick = { pages[i] = p.copy(rotation = (p.rotation + 90) % 360) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.RotateRight, stringResource(R.string.rotate), Modifier.size(18.dp))
                            }
                            IconButton(onClick = { pages.removeAt(i) }, enabled = pages.size > 1, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Delete, stringResource(R.string.delete), Modifier.size(18.dp))
                            }
                            IconButton(onClick = { pages.add(i + 1, pages.removeAt(i)) }, enabled = i < pages.size - 1, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.move_down), Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            result?.let { ResultCard(it, onOpenPdf) }
            Button(onClick = { save() }, enabled = !busy.active && pages.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(52.dp)) {
                Text(stringResource(R.string.save_pdf))
            }
            }
        }
    }
    ProgressDialog(busy)
}
