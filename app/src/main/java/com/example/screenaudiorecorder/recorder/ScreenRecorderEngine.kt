package com.example.screenaudiorecorder.recorder

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import com.example.screenaudiorecorder.data.AudioSource
import com.example.screenaudiorecorder.data.RecorderSettings
import java.io.File
import kotlin.math.roundToInt

/**
 * 화면(H.264) + 오디오(AAC) → MP4.
 * VirtualDisplay 를 인코더 입력 Surface 에 연결하고, 오디오는 AudioPipeline 이 같은 Muxer 에 기록한다.
 */
class ScreenRecorderEngine(
    private val context: Context,
    private val projection: MediaProjection,
    private val settings: RecorderSettings,
    private val outFile: File,
) : RecorderEngine {

    override var warning: String? = null
        private set

    private lateinit var codec: MediaCodec
    private lateinit var inputSurface: Surface
    private lateinit var muxer: SyncMuxer
    private var virtualDisplay: VirtualDisplay? = null
    private var audio: AudioPipeline? = null
    private var videoThread: Thread? = null
    private var videoTrack = -1

    private var baseNs = 0L
    @Volatile private var paused = false
    @Volatile private var totalPausedNs = 0L
    @Volatile private var resumeAtNs = 0L
    private var pauseStartNs = 0L

    override fun start() {
        val (screenW, screenH, dpi) = screenSize()
        val (w, h, format) = createVideoFormat(screenW, screenH)

        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()

        // 오디오 입력 준비 (실패하면 소리 없이 녹화)
        var capture: AudioCapture? = null
        if (settings.screenAudioSource != AudioSource.NONE) {
            capture = try {
                AudioCapture(projection, settings.screenAudioSource, settings.sampleRate, if (settings.stereo) 2 else 1)
            } catch (e: Exception) {
                Log.w(TAG, "audio capture unavailable", e)
                warning = "오디오 입력을 열 수 없어 소리 없이 녹화합니다. (마이크 권한을 확인하세요)"
                null
            }
        }

        muxer = SyncMuxer(outFile.absolutePath, if (capture != null) 2 else 1)
        audio = capture?.let { AudioPipeline(it, settings.audioBitrateKbps, muxer, null) {
            (System.nanoTime() - baseNs - totalPausedNs) / 1000
        } }

        baseNs = System.nanoTime()
        codec.start()
        videoThread = Thread({ drainVideo() }, "VideoDrain").apply { start() }
        audio?.start()

        virtualDisplay = projection.createVirtualDisplay(
            "ScreenRecorder", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            inputSurface, null, null
        )
    }

    private fun screenSize(): Triple<Int, Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        val dpi = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            Triple(b.width(), b.height(), dpi)
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            Triple(m.widthPixels, m.heightPixels, dpi)
        }
    }

    private fun createVideoFormat(screenW: Int, screenH: Int): Triple<Int, Int, MediaFormat> {
        val shortSide = minOf(screenW, screenH)
        var scale = if (settings.resolution in 1 until shortSide) settings.resolution.toDouble() / shortSide else 1.0

        val caps = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } }
            ?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)?.videoCapabilities

        var w: Int
        var h: Int
        var tries = 0
        while (true) {
            w = align16(screenW * scale)
            h = align16(screenH * scale)
            if (caps == null || caps.isSizeSupported(w, h) || tries++ > 30) break
            scale *= 0.92
        }
        var fps = settings.fps
        var bitrate = settings.videoBitrateKbps * 1000
        if (caps != null) {
            bitrate = bitrate.coerceIn(caps.bitrateRange.lower, caps.bitrateRange.upper)
            runCatching {
                val maxFps = caps.getSupportedFrameRatesFor(w, h).upper.toInt()
                if (fps > maxFps) fps = maxFps
            }
        }
        Log.i(TAG, "video ${w}x$h @${fps}fps ${bitrate / 1000}kbps (screen ${screenW}x$screenH)")
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // 화면 변화가 없어도 일정 간격으로 프레임 생성
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / fps)
        }
        return Triple(w, h, format)
    }

    private fun align16(v: Double): Int = maxOf(16, (v / 16.0).roundToInt() * 16)

    private fun drainVideo() {
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val idx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> videoTrack = muxer.addTrack(codec.outputFormat)
                    idx >= 0 -> {
                        val buf = codec.getOutputBuffer(idx)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (buf != null && info.size > 0 && videoTrack >= 0) {
                            val rawNs = info.presentationTimeUs * 1000
                            if (!paused && rawNs >= resumeAtNs) {
                                val pts = (rawNs - baseNs - totalPausedNs) / 1000
                                if (pts >= 0) {
                                    info.presentationTimeUs = pts
                                    muxer.write(videoTrack, buf, info)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "video drain error", e)
        }
    }

    override fun pause() {
        if (paused) return
        pauseStartNs = System.nanoTime()
        paused = true
        audio?.paused = true
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 1) }) }
    }

    override fun resume() {
        if (!paused) return
        val now = System.nanoTime()
        totalPausedNs += now - pauseStartNs
        resumeAtNs = now
        runCatching {
            codec.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 0)
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            })
        }
        audio?.paused = false
        paused = false
    }

    override fun stop(): Boolean {
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 0) }) }
        runCatching { codec.signalEndOfInputStream() }
        videoThread?.join(5000)
        audio?.stop()
        runCatching { virtualDisplay?.release() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { inputSurface.release() }
        return muxer.stop()
    }

    companion object { private const val TAG = "ScreenRecorder" }
}
