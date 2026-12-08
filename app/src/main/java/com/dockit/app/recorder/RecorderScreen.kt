package com.dockit.app.recorder

import android.Manifest
import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.Prefs
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.Switch
import com.dockit.app.core.Share
import com.dockit.app.ui.BackTopBar
import com.dockit.app.ui.ChoiceRow
import kotlinx.coroutines.delay

@Composable
fun RecorderScreen(autoStart: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by RecorderService.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    val prefs = remember { Prefs(context) }
    var shortSide by rememberSaveable { mutableStateOf(prefs.recShortSide) }
    var fps by rememberSaveable { mutableStateOf(prefs.recFps) }
    var audio by rememberSaveable { mutableStateOf(AudioMode.entries.getOrElse(prefs.recAudio) { AudioMode.MIC }) }
    var bitrate by rememberSaveable { mutableStateOf(prefs.recBitrate) }
    var countdown by rememberSaveable { mutableStateOf(prefs.recCountdown) }
    var floating by rememberSaveable { mutableStateOf(prefs.recFloating) }
    fun current() = RecordingSettings(shortSide, fps, audio, bitrate, countdown, floating)
    var pendingSettings by remember { mutableStateOf<RecordingSettings?>(null) }


    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val s = pendingSettings ?: return@rememberLauncherForActivityResult
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            RecorderService.start(context, res.resultCode, res.data!!, s)
        }
    }

    fun launchCapture(s: RecordingSettings) {
        pendingSettings = s
        val mpm = context.getSystemService(MediaProjectionManager::class.java)
        captureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        var s = current()
        if (audio != AudioMode.NONE && granted[Manifest.permission.RECORD_AUDIO] == false) {
            s = s.copy(audio = AudioMode.NONE)
            audio = AudioMode.NONE
        }
        launchCapture(s)
    }

    fun start() {
        RecorderService.clearResult()
        prefs.recShortSide = shortSide; prefs.recFps = fps; prefs.recAudio = audio.ordinal
        prefs.recBitrate = bitrate; prefs.recCountdown = countdown; prefs.recFloating = floating
        val perms = buildList {
            if (audio != AudioMode.NONE) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (perms.isEmpty()) launchCapture(current())
        else permLauncher.launch(perms.toTypedArray())
    }

    LaunchedEffect(autoStart) { if (autoStart && state !is RecState.Recording && state !is RecState.Countdown) start() }

    LaunchedEffect(state) {
        val s = state
        if (s is RecState.Failed) snackbar.showSnackbar(s.message)
    }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.home_rec_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (val s = state) {
                is RecState.Countdown -> StatusCard(stringResource(R.string.rec_countdown, s.seconds))
                is RecState.Recording -> {
                    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(s) { while (true) { now = System.currentTimeMillis(); delay(500) } }
                    val secs = ((now - s.startedAt) / 1000).coerceAtLeast(0)
                    StatusCard(
                        (if (s.paused) stringResource(R.string.rec_paused) else stringResource(R.string.rec_recording)) +
                            "  %02d:%02d".format(secs / 60, secs % 60)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (s.canPause) OutlinedButton(onClick = {
                            RecorderService.send(context, if (s.paused) RecorderService.ACTION_RESUME else RecorderService.ACTION_PAUSE)
                        }, Modifier.weight(1f)) { Text(stringResource(if (s.paused) R.string.rec_resume else R.string.rec_pause)) }
                        Button(
                            onClick = { RecorderService.send(context, RecorderService.ACTION_STOP) },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.rec_stop)) }
                    }
                }
                else -> {
                    if (s is RecState.Saved) {
                        StatusCard(stringResource(R.string.rec_saved, s.file.name))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { Share.open(context, s.file) }, Modifier.weight(1f)) { Text(stringResource(R.string.open)) }
                            OutlinedButton(onClick = { Share.send(context, s.file) }, Modifier.weight(1f)) { Text(stringResource(R.string.share)) }
                        }
                    }
                    ChoiceRow(stringResource(R.string.rec_quality), listOf(0, 1080, 720, 480), shortSide,
                        { if (it == 0) "Native" else "${it}p" }) { shortSide = it }
                    ChoiceRow(stringResource(R.string.rec_fps), listOf(24, 30, 60), fps, { "$it fps" }) { fps = it }
                    val modes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) AudioMode.entries else listOf(AudioMode.NONE, AudioMode.MIC)
                    ChoiceRow(stringResource(R.string.rec_audio), modes, audio, { m ->
                        stringResource(when (m) {
                            AudioMode.NONE -> R.string.audio_none
                            AudioMode.MIC -> R.string.audio_mic
                            AudioMode.INTERNAL -> R.string.audio_internal
                        })
                    }) { audio = it }
                    ChoiceRow(stringResource(R.string.rec_bitrate), listOf(0, 1, 2), bitrate, {
                        stringResource(when (it) { 0 -> R.string.quality_low; 2 -> R.string.quality_high; else -> R.string.quality_medium })
                    }) { bitrate = it }
                    SwitchRow(stringResource(R.string.rec_countdown_opt), countdown) { countdown = it }
                    SwitchRow(stringResource(R.string.rec_floating), floating) {
                        floating = it
                        if (it && !Settings.canDrawOverlays(context)) {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                            }
                        }
                    }
                    if (floating && !Settings.canDrawOverlays(context)) {
                        Text(stringResource(R.string.rec_floating_perm), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(R.string.rec_tile_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline)
                    if (audio == AudioMode.INTERNAL) {
                        Text(stringResource(R.string.rec_internal_note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                    Button(onClick = { start() }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(56.dp)) {
                        Icon(Icons.Default.FiberManualRecord, null, Modifier.size(20.dp))
                        Text(stringResource(R.string.rec_start), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(text: String) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Videocam, null, tint = MaterialTheme.colorScheme.error)
            Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}
