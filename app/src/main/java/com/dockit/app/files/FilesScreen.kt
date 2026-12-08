package com.dockit.app.files

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.OutputStore
import com.dockit.app.core.Share
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.ui.FileThumb
import com.dockit.app.ui.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class SortBy { DATE, NAME, SIZE }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(modifier: Modifier = Modifier, onOpenPdf: (File) -> Unit) {
    val context = LocalContext.current
    var files by remember { mutableStateOf(emptyList<File>()) }
    var filter by remember { mutableStateOf<OutputStore.Kind?>(null) }
    var sort by remember { mutableStateOf(SortBy.DATE) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var toDelete by remember { mutableStateOf<List<File>>(emptyList()) }
    var toRename by remember { mutableStateOf<File?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(refresh) { files = withContext(Dispatchers.IO) { OutputStore.list(context) } }

    val shown = files
        .filter { filter == null || OutputStore.kindOf(it) == filter }
        .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        .let { list ->
            when (sort) {
                SortBy.DATE -> list.sortedByDescending { it.lastModified() }
                SortBy.NAME -> list.sortedBy { it.name.lowercase() }
                SortBy.SIZE -> list.sortedByDescending { it.length() }
            }
        }
    val selecting = selected.isNotEmpty()

    fun open(f: File) {
        if (OutputStore.kindOf(f) == OutputStore.Kind.PDF) onOpenPdf(f) else Share.open(context, f)
    }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (selecting) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
                Text(stringResource(R.string.selected_count, selected.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    val uris = ArrayList(files.filter { it.absolutePath in selected }.map { Share.uriFor(context, it) })
                    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(intent, null))
                }) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
                IconButton(onClick = { toDelete = files.filter { it.absolutePath in selected } }) {
                    Icon(Icons.Default.Delete, stringResource(R.string.delete))
                }
            }
        } else {
            OutlinedTextField(
                query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.search_files)) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                shape = RoundedCornerShape(24.dp),
            )
        }
        ChoiceRow("", listOf(null) + OutputStore.Kind.entries, filter, { k ->
            stringResource(when (k) {
                null -> R.string.files_all
                OutputStore.Kind.PDF -> R.string.files_pdf
                OutputStore.Kind.VIDEO -> R.string.files_video
                OutputStore.Kind.TEXT -> R.string.files_text
                OutputStore.Kind.IMAGE -> R.string.files_images
            })
        }) { filter = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.files_summary, shown.size, formatSize(shown.sumOf { it.length() })),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f),
            )
            ChoiceRow("", SortBy.entries, sort, {
                stringResource(when (it) { SortBy.DATE -> R.string.sort_date; SortBy.NAME -> R.string.sort_name; SortBy.SIZE -> R.string.sort_size })
            }) { sort = it }
        }

        if (shown.isEmpty()) {
            Text(stringResource(R.string.files_empty), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 32.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            items(shown, key = { it.absolutePath }) { f ->
                val isSel = f.absolutePath in selected
                var menu by remember { mutableStateOf(false) }
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    modifier = Modifier.fillMaxWidth().combinedClickable(
                        onClick = { if (selecting) selected = if (isSel) selected - f.absolutePath else selected + f.absolutePath else open(f) },
                        onLongClick = { selected = selected + f.absolutePath },
                    ),
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isSel) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dp))
                        else FileThumb(f, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                formatSize(f.length()) + " · " + DateUtils.getRelativeTimeSpanString(f.lastModified()),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                            )
                        }
                        if (!selecting) {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Default.Share, null) },
                                    onClick = { menu = false; Share.send(context, f) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null) },
                                    onClick = { menu = false; toRename = f })
                                DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    onClick = { menu = false; toDelete = listOf(f) })
                            }
                        }
                    }
                }
            }
        }
    }

    if (toDelete.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { toDelete = emptyList() },
            title = { Text(stringResource(R.string.delete)) },
            text = { Text(if (toDelete.size == 1) toDelete[0].name else stringResource(R.string.selected_count, toDelete.size)) },
            confirmButton = {
                TextButton(onClick = {
                    toDelete.forEach { it.delete() }
                    toDelete = emptyList(); selected = emptySet(); refresh++
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { toDelete = emptyList() }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    toRename?.let { f ->
        var name by remember(f) { mutableStateOf(f.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = { toRename = null },
            title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, suffix = { Text(".${f.extension}") }) },
            confirmButton = {
                TextButton(onClick = { OutputStore.rename(f, name); toRename = null; refresh++ }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { toRename = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
