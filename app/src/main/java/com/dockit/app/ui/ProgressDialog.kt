package com.dockit.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.dockit.app.R
import kotlinx.coroutines.Job

/** Holds the state of a long-running job: message, progress (null = indeterminate) and the job to cancel. */
@Stable
class BusyState {
    var message by mutableStateOf<String?>(null)
    var progress by mutableStateOf<Float?>(null)
    var job: Job? = null
    val active get() = message != null

    fun start(msg: String) { message = msg; progress = null }
    fun finish() { message = null; progress = null; job = null }
}

@Composable
fun ProgressDialog(state: BusyState) {
    val msg = state.message ?: return
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.please_wait)) },
        text = {
            Column {
                Text(msg, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                val p = state.progress
                if (p != null) {
                    LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
                    Text("${(p * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            if (state.job != null) TextButton(onClick = { state.job?.cancel(); state.finish() }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
