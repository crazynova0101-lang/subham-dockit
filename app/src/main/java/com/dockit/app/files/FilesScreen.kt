package com.dockit.app.files

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.OutputStore
import com.dockit.app.core.Share
import com.dockit.app.ui.ChoiceRow
import com.dockit.app.ui.formatSize
import java.io.File

@Composable
fun FilesScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var files by remember { mutableStateOf(emptyList<File>()) }
    var filter by remember { mutableStateOf<OutputStore.Kind?>(null) }
    var toDelete by remember { mutableStateOf<File?>(null) }
    var refresh by remember { mutableStateOf(0) }

    LaunchedEffect(refresh) { files = OutputStore.list(context) }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ChoiceRow("", listOf(null) + OutputStore.Kind.entries, filter, { k ->
            stringResource(when (k) {
                null -> R.string.files_all
                OutputStore.Kind.PDF -> R.string.files_pdf
                OutputStore.Kind.VIDEO -> R.string.files_video
                OutputStore.Kind.TEXT -> R.string.files_text
            })
        }) { filter = it }

        val shown = files.filter { filter == null || OutputStore.kindOf(it) == filter }
        if (shown.isEmpty()) {
            Text(stringResource(R.string.files_empty), style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(vertical = 32.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
            items(shown, key = { it.absolutePath }) { f ->
                Card(Modifier.fillMaxWidth().clickable { Share.open(context, f) }) {
                    Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (OutputStore.kindOf(f)) {
                                OutputStore.Kind.PDF -> Icons.Default.PictureAsPdf
                                OutputStore.Kind.VIDEO -> Icons.Default.Videocam
                                else -> Icons.Default.Description
                            }, null, tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                formatSize(f.length()) + " · " + DateUtils.getRelativeTimeSpanString(f.lastModified()),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                            )
                        }
                        IconButton(onClick = { Share.send(context, f) }) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
                        IconButton(onClick = { toDelete = f }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                    }
                }
            }
        }
    }

    toDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.delete)) },
            text = { Text(f.name) },
            confirmButton = { TextButton(onClick = { f.delete(); toDelete = null; refresh++ }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
