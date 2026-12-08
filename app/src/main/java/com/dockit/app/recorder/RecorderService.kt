package com.dockit.app.recorder

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.dockit.app.DocKitApp
import com.dockit.app.MainActivity
import com.dockit.app.R
import com.dockit.app.core.OutputStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/** Foreground service that owns the MediaProjection and the encoder for the whole recording. */
class RecorderService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var mediaRecorder: MediaRecorder? = null
    private var internalRecorder: InternalAudioRecorder? = null
    private var outFile: File? = null
    private var stopping = false
    private var floating: FloatingControls? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_STOP -> stopRecording()
            ACTION_PAUSE -> pause(true)
            ACTION_RESUME -> pause(false)
        }
        return START_NOT_STICKY
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun handleStart(intent: Intent) {
        if (projection != null) return
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java)
        var settings = RecordingSettings(
            shortSide = intent.getIntExtra(EXTRA_SHORT_SIDE, 1080),
            fps = intent.getIntExtra(EXTRA_FPS, 30),
            audio = AudioMode.entries[intent.getIntExtra(EXTRA_AUDIO, AudioMode.NONE.ordinal)],
            bitrateLevel = intent.getIntExtra(EXTRA_BITRATE, 1),
            countdown = intent.getBooleanExtra(EXTRA_COUNTDOWN, true),
            floating = intent.getBooleanExtra(EXTRA_FLOATING, false),
        )
        if (settings.audio != AudioMode.NONE && !hasMic()) settings = settings.copy(audio = AudioMode.NONE)
        if (settings.audio == AudioMode.INTERNAL && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) settings = settings.copy(audio = AudioMode.MIC)

        // startForeground must happen before getMediaProjection() on Android 10+.
        var type = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (settings.audio != AudioMode.NONE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notification(getString(R.string.rec_countdown, 3), false, false), type)

        if (data == null || resultCode != Activity.RESULT_OK) { fail("Screen capture permission not granted"); return }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = try { mpm.getMediaProjection(resultCode, data) } catch (e: Exception) { null }
        if (mp == null) { fail("Could not start screen capture"); return }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopRecording() } // user revoked from the system UI
        }, Handler(Looper.getMainLooper()))

        scope.launch {
            if (settings.countdown) for (s in 3 downTo 1) {
                _state.value = RecState.Countdown(s)
                updateNotification(getString(R.string.rec_countdown, s), false, false)
                delay(1000)
            }
            try {
                begin(mp, settings)
            } catch (e: Exception) {
                Log.e(TAG, "start failed", e)
                fail(e.message ?: "Recording failed")
            }
        }
    }

    private fun begin(mp: MediaProjection, settings: RecordingSettings) {
        val (w, h, dpi) = captureSize(settings.shortSide)
        val factor = when (settings.bitrateLevel) { 0 -> 0.08; 2 -> 0.25; else -> 0.14 }
        val bitrate = (w.toLong() * h * settings.fps * factor).toLong().coerceIn(1_000_000, 24_000_000).toInt()
        val file = OutputStore.newFile(this, OutputStore.Kind.VIDEO, "Screen_${OutputStore.timestamp()}")
        outFile = file

        val surface = if (settings.audio == AudioMode.INTERNAL && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val r = InternalAudioRecorder(mp, w, h, settings.fps, bitrate, file)
            r.prepare()
            internalRecorder = r
            r.inputSurface
        } else {
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            if (settings.audio == AudioMode.MIC) r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setOutputFile(file.absolutePath)
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (settings.audio == AudioMode.MIC) {
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioEncodingBitRate(128_000)
                r.setAudioSamplingRate(44_100)
            }
            r.setVideoSize(w, h)
            r.setVideoFrameRate(settings.fps)
            r.setVideoEncodingBitRate(bitrate)
            r.prepare()
            mediaRecorder = r
            r.surface
        }
        virtualDisplay = mp.createVirtualDisplay("DocKit", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)
        mediaRecorder?.start()
        internalRecorder?.start()
        val canPause = mediaRecorder != null
        _state.value = RecState.Recording(System.currentTimeMillis(), paused = false, canPause = canPause)
        updateNotification(getString(R.string.rec_recording), true, canPause)
        if (settings.floating && android.provider.Settings.canDrawOverlays(this)) {
            floating = runCatching {
                FloatingControls(this, canPause,
                    onPause = { pause(true) }, onResume = { pause(false) }, onStop = { stopRecording() }).also { it.show() }
            }.getOrNull()
        }
    }

    /** Screen size scaled so the short side is [shortSide] px; both sides rounded to multiples of 16. */
    private fun captureSize(shortSide: Int): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val width: Int
        val height: Int
        val dpi: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            width = b.width(); height = b.height()
            dpi = resources.configuration.densityDpi
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            width = m.widthPixels; height = m.heightPixels; dpi = m.densityDpi
        }
        val target = if (shortSide <= 0) min(min(width, height), 1440) else min(shortSide, min(width, height))
        val scale = target.toFloat() / min(width, height)
        fun r16(v: Float) = ((v / 16f).roundToInt() * 16).coerceAtLeast(16)
        return Triple(r16(width * scale), r16(height * scale), dpi)
    }

    private fun pause(paused: Boolean) {
        val r = mediaRecorder ?: return
        val st = _state.value as? RecState.Recording ?: return
        runCatching { if (paused) r.pause() else r.resume() }
        _state.value = st.copy(paused = paused)
        floating?.setPaused(paused)
        updateNotification(getString(if (paused) R.string.rec_paused else R.string.rec_recording), true, true, paused)
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        floating?.remove()
        floating = null
        scope.launch(Dispatchers.Default) {
            var ok = true
            mediaRecorder?.let { r ->
                try { r.stop() } catch (e: RuntimeException) { ok = false } // no frames were recorded
                r.release()
            }
            internalRecorder?.let { r -> try { r.stop() } catch (e: Exception) { ok = false; Log.w(TAG, "stop", e) } }
            virtualDisplay?.release()
            runCatching { projection?.stop() }
            mediaRecorder = null; internalRecorder = null; virtualDisplay = null; projection = null
            val file = outFile
            if (file != null && ok && file.length() > 0) {
                OutputStore.publish(this@RecorderService, file, OutputStore.Kind.VIDEO)
                _state.value = RecState.Saved(file)
            } else {
                file?.delete()
                _state.value = if (file == null) RecState.Idle else RecState.Failed("Recording was empty")
            }
            launch(Dispatchers.Main) {
                ServiceCompat.stopForeground(this@RecorderService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun fail(message: String) {
        _state.value = RecState.Failed(message)
        runCatching { projection?.stop() }
        projection = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        floating?.remove()
        if (projection != null) stopRecording()
        scope.cancel()
        super.onDestroy()
    }

    private fun servicePending(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, RecorderService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notification(text: String, recording: Boolean, canPause: Boolean, paused: Boolean = false): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, DocKitApp.REC_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rec)
            .setContentTitle(getString(R.string.home_rec_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (recording) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !paused) {
                b.setUsesChronometer(true).setWhen(System.currentTimeMillis())
            }
            if (canPause) {
                if (paused) b.addAction(0, getString(R.string.rec_resume), servicePending(ACTION_RESUME, 2))
                else b.addAction(0, getString(R.string.rec_pause), servicePending(ACTION_PAUSE, 3))
            }
            b.addAction(0, getString(R.string.rec_stop), servicePending(ACTION_STOP, 1))
        }
        return b.build()
    }

    private fun updateNotification(text: String, recording: Boolean, canPause: Boolean, paused: Boolean = false) {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        runCatching { nm.notify(NOTIF_ID, notification(text, recording, canPause, paused)) }
    }

    companion object {
        private const val TAG = "RecorderService"
        private const val NOTIF_ID = 42
        const val ACTION_START = "com.dockit.app.rec.START"
        const val ACTION_STOP = "com.dockit.app.rec.STOP"
        const val ACTION_PAUSE = "com.dockit.app.rec.PAUSE"
        const val ACTION_RESUME = "com.dockit.app.rec.RESUME"
        private const val EXTRA_RESULT_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_SHORT_SIDE = "short"
        private const val EXTRA_FPS = "fps"
        private const val EXTRA_AUDIO = "audio"
        private const val EXTRA_BITRATE = "bitrate"
        private const val EXTRA_COUNTDOWN = "countdown"
        private const val EXTRA_FLOATING = "floating"

        private val _state = MutableStateFlow<RecState>(RecState.Idle)
        val state: StateFlow<RecState> = _state

        fun start(context: Context, resultCode: Int, data: Intent, settings: RecordingSettings) {
            _state.value = RecState.Countdown(3)
            val i = Intent(context, RecorderService::class.java).setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
                .putExtra(EXTRA_SHORT_SIDE, settings.shortSide)
                .putExtra(EXTRA_FPS, settings.fps)
                .putExtra(EXTRA_AUDIO, settings.audio.ordinal)
                .putExtra(EXTRA_BITRATE, settings.bitrateLevel)
                .putExtra(EXTRA_COUNTDOWN, settings.countdown)
                .putExtra(EXTRA_FLOATING, settings.floating)
            ContextCompat.startForegroundService(context, i)
        }

        fun send(context: Context, action: String) {
            context.startService(Intent(context, RecorderService::class.java).setAction(action))
        }

        fun clearResult() {
            if (_state.value is RecState.Saved || _state.value is RecState.Failed) _state.value = RecState.Idle
        }
    }
}
