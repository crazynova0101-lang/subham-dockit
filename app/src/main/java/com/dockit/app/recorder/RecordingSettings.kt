package com.dockit.app.recorder

import java.io.File

enum class AudioMode { NONE, MIC, INTERNAL }

/** [shortSide] 0 = native resolution (capped at 1440). */
data class RecordingSettings(val shortSide: Int = 1080, val fps: Int = 30, val audio: AudioMode = AudioMode.MIC)

sealed interface RecState {
    data object Idle : RecState
    data class Countdown(val seconds: Int) : RecState
    data class Recording(val startedAt: Long, val paused: Boolean, val canPause: Boolean) : RecState
    data class Saved(val file: File) : RecState
    data class Failed(val message: String) : RecState
}
