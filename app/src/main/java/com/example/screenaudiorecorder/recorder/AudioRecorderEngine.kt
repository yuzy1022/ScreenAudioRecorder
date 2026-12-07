package com.example.screenaudiorecorder.recorder

import android.media.projection.MediaProjection
import com.example.screenaudiorecorder.data.AudioFileFormat
import com.example.screenaudiorecorder.data.AudioSource
import com.example.screenaudiorecorder.data.RecorderSettings
import java.io.File

/** 화면 없이 오디오만 녹음 → .m4a(AAC) 또는 .wav */
class AudioRecorderEngine(
    projection: MediaProjection?,
    private val settings: RecorderSettings,
    outFile: File,
    /** 저장 시점의 제목/태그 (녹화 중 변경될 수 있어 종료 시 읽음) */
    private val title: () -> String,
    private val comment: () -> String,
) : RecorderEngine {
    override val warning: String? = null

    private val channels = if (settings.stereo) 2 else 1
    private val source = settings.audioOnlySource.takeIf { it != AudioSource.NONE } ?: AudioSource.SYSTEM
    private val capture = AudioCapture(projection, source, settings.sampleRate, channels)
    private val muxer = if (settings.audioFormat == AudioFileFormat.M4A) SyncMuxer(outFile.absolutePath, 1) else null
    private val wav = if (settings.audioFormat == AudioFileFormat.WAV) WavWriter(outFile, settings.sampleRate, channels) else null
    private val pipeline = AudioPipeline(capture, settings.audioBitrateKbps, muxer, wav)

    override fun start() = pipeline.start()
    override fun pause() { pipeline.paused = true }
    override fun resume() { pipeline.paused = false }

    override fun stop(): Boolean {
        pipeline.stop()
        return if (muxer != null) muxer.stop() else {
            wav?.close(title(), comment())
            true
        }
    }
}
