package com.dockit.app.recorder

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.os.Build
import android.util.Log
import android.view.Surface
import androidx.annotation.RequiresApi
import java.io.File
import java.nio.ByteBuffer

/**
 * Records the screen (via a VirtualDisplay rendering into an H.264 encoder's input surface)
 * together with internal/playback audio (AudioPlaybackCapture, Android 10+) into one MP4.
 * MediaRecorder cannot capture playback audio, so this uses MediaCodec + MediaMuxer directly.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class InternalAudioRecorder(
    private val projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrate: Int,
    output: File,
) {
    private val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val muxLock = Object()
    private var videoTrack = -1
    private var audioTrack = -1
    private var muxerStarted = false
    private val pending = ArrayList<Triple<Int, ByteBuffer, MediaCodec.BufferInfo>>() // (0=video/1=audio)

    private lateinit var videoCodec: MediaCodec
    private lateinit var audioCodec: MediaCodec
    private lateinit var audioRecord: AudioRecord
    lateinit var inputSurface: Surface
        private set

    @Volatile private var running = false
    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun prepare() {
        val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / fps)
        }
        videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        videoCodec.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = videoCodec.createInputSurface()

        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        audioRecord = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuf * 2, 8192))
            .setAudioPlaybackCaptureConfig(config)
            .build()

        val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        audioCodec.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }

    fun start() {
        running = true
        videoCodec.start()
        audioCodec.start()
        audioRecord.startRecording()
        videoThread = Thread({ drainLoop(videoCodec, 0) }, "rec-video").apply { start() }
        audioThread = Thread({ audioLoop() }, "rec-audio").apply { start() }
    }

    fun stop() {
        running = false
        runCatching { videoCodec.signalEndOfInputStream() }
        audioThread?.join(3000)
        videoThread?.join(3000)
        runCatching { audioRecord.stop() }
        audioRecord.release()
        runCatching { videoCodec.stop() }
        videoCodec.release()
        runCatching { audioCodec.stop() }
        audioCodec.release()
        inputSurface.release()
        synchronized(muxLock) {
            if (muxerStarted) runCatching { muxer.stop() }.onFailure { Log.w(TAG, "muxer stop", it) }
            muxer.release()
        }
    }

    private fun audioLoop() {
        val pcm = ByteArray(4096)
        val startNs = System.nanoTime()
        var totalFrames = 0L
        var eosSent = false
        while (!eosSent) {
            val inIdx = audioCodec.dequeueInputBuffer(10_000)
            if (inIdx >= 0) {
                val buf = audioCodec.getInputBuffer(inIdx)!!
                buf.clear()
                if (!running) {
                    audioCodec.queueInputBuffer(inIdx, 0, 0, ptsUs(startNs, totalFrames), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosSent = true
                } else {
                    val n = audioRecord.read(pcm, 0, minOf(pcm.size, buf.remaining()))
                    if (n > 0) {
                        buf.put(pcm, 0, n)
                        audioCodec.queueInputBuffer(inIdx, 0, n, ptsUs(startNs, totalFrames), 0)
                        totalFrames += n / 4 // 16-bit stereo
                    } else {
                        audioCodec.queueInputBuffer(inIdx, 0, 0, ptsUs(startNs, totalFrames), 0)
                    }
                }
            }
            drain(audioCodec, 1, untilEos = false)
        }
        drain(audioCodec, 1, untilEos = true)
    }

    /** Audio timestamps derived from sample count, anchored to the same clock the video uses. */
    private fun ptsUs(startNs: Long, frames: Long) = startNs / 1000 + frames * 1_000_000L / SAMPLE_RATE

    private fun drainLoop(codec: MediaCodec, kind: Int) = drain(codec, kind, untilEos = true)

    private fun drain(codec: MediaCodec, kind: Int, untilEos: Boolean) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, 10_000)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!untilEos) return
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(muxLock) {
                    if (kind == 0) videoTrack = muxer.addTrack(codec.outputFormat)
                    else audioTrack = muxer.addTrack(codec.outputFormat)
                    if (videoTrack >= 0 && audioTrack >= 0 && !muxerStarted) {
                        muxer.start()
                        muxerStarted = true
                        for ((k, b, i) in pending) muxer.writeSampleData(if (k == 0) videoTrack else audioTrack, b, i)
                        pending.clear()
                    }
                }
                idx >= 0 -> {
                    val out = codec.getOutputBuffer(idx)!!
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        synchronized(muxLock) {
                            if (muxerStarted) {
                                muxer.writeSampleData(if (kind == 0) videoTrack else audioTrack, out, info)
                            } else if (pending.size < 600) {
                                val copy = ByteBuffer.allocate(info.size).put(out).apply { flip() }
                                val ci = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                                pending.add(Triple(kind, copy, ci))
                            }
                        }
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (eos) return
                }
            }
        }
    }

    companion object {
        private const val TAG = "InternalAudioRecorder"
        private const val SAMPLE_RATE = 44_100
    }
}
