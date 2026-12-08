package com.dockit.app.ui

import com.dockit.app.monetize.findActivity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dockit.app.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        },
    )
}

/** A row of single-choice chips with a label above. */
@Composable
fun <T> ChoiceRow(label: String, options: List<T>, selected: T, text: @Composable (T) -> String, onSelect: (T) -> Unit) {
    if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { opt ->
            FilterChip(selected = opt == selected, onClick = { onSelect(opt) }, label = { Text(text(opt)) })
        }
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/** Card shown after a tool produced [file]: name, size and Open / Share buttons. */
@androidx.compose.runtime.Composable
fun ResultCard(file: java.io.File, onOpenPdf: (java.io.File) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(file) {
        kotlinx.coroutines.delay(700)
        context.findActivity()?.let { com.dockit.app.monetize.Ads.onTaskFinished(it) }
    }
    androidx.compose.material3.ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            FileThumb(file, Modifier.size(48.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)))
            androidx.compose.foundation.layout.Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(file.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(formatSize(file.length()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            androidx.compose.material3.TextButton(onClick = {
                if (com.dockit.app.core.OutputStore.kindOf(file) == com.dockit.app.core.OutputStore.Kind.PDF) onOpenPdf(file)
                else com.dockit.app.core.Share.open(context, file)
            }) { Text(stringResource(R.string.open)) }
            androidx.compose.material3.TextButton(onClick = { com.dockit.app.core.Share.send(context, file) }) { Text(stringResource(R.string.share)) }
        }
    }
}
