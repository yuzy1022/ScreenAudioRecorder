package com.example.screenaudiorecorder.recorder

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import com.example.screenaudiorecorder.data.AudioSource

/**
 * PCM 16bit 오디오 입력.
 * - SYSTEM: MediaProjection 기반 AudioPlaybackCapture (다른 앱에서 재생되는 소리)
 * - MIC: 마이크
 * - SYSTEM_AND_MIC: 두 입력을 섞음
 */
@SuppressLint("MissingPermission")
class AudioCapture(
    projection: MediaProjection?,
    val source: AudioSource,
    val sampleRate: Int,
    val channels: Int,
) {
    private val channelMask = if (channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
    private val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        .coerceAtLeast(4096)
    private val format = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(sampleRate)
        .setChannelMask(channelMask)
        .build()

    private val systemRec: AudioRecord? = if (source.usesSystem) {
        requireNotNull(projection) { "시스템 오디오 녹음에는 MediaProjection이 필요합니다." }
        val cfg = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuf * 4)
            .setAudioPlaybackCaptureConfig(cfg)
            .build()
    } else null

    private val micRec: AudioRecord? = if (source.usesMic) {
        AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuf * 4)
            .build()
    } else null

    private var mixBuf = ShortArray(0)

    /** 한 번에 읽을 short 개수 (약 20ms) */
    val chunkShorts: Int = (sampleRate / 50) * channels

    init {
        listOfNotNull(systemRec, micRec).forEach {
            check(it.state == AudioRecord.STATE_INITIALIZED) { "오디오 입력을 초기화할 수 없습니다." }
        }
    }

    fun start() {
        systemRec?.startRecording()
        micRec?.startRecording()
    }

    /** buf 를 채우고 읽은 short 개수를 반환. */
    fun read(buf: ShortArray): Int {
        val sys = systemRec
        val mic = micRec
        return when {
            sys != null && mic != null -> {
                if (mixBuf.size < buf.size) mixBuf = ShortArray(buf.size)
                val n1 = sys.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                if (n1 <= 0) return n1
                val n2 = mic.read(mixBuf, 0, n1, AudioRecord.READ_BLOCKING)
                for (i in 0 until minOf(n1, n2.coerceAtLeast(0))) {
                    val v = buf[i] + mixBuf[i]
                    buf[i] = v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                n1
            }
            sys != null -> sys.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
            mic != null -> mic.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
            else -> 0
        }
    }

    fun release() {
        listOfNotNull(systemRec, micRec).forEach {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
    }
}
