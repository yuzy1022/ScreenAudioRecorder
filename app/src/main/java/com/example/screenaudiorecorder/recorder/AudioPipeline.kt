package com.example.screenaudiorecorder.recorder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * AudioCapture 에서 PCM 을 읽어 AAC 로 인코딩해 SyncMuxer 에 쓰거나, WAV 로 저장한다.
 * 일시정지 중에는 입력을 버리고 타임스탬프를 진행시키지 않는다.
 */
class AudioPipeline(
    private val capture: AudioCapture,
    bitrateKbps: Int,
    private val muxer: SyncMuxer?,
    private val wav: WavWriter?,
    /** 영상과 동기화할 기준 시계(µs, 일시정지 시간 제외). 오디오 입력이 끊기면 이 시계에 맞춰 타임스탬프를 건너뛴다. */
    private val clockUs: (() -> Long)? = null,
) {
    @Volatile var paused = false
    @Volatile private var running = false
    private var thread: Thread? = null
    private val sampleRate = capture.sampleRate
    private val channels = capture.channels

    private val encoder: MediaCodec? = if (muxer != null) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
    } else null

    private var trackIndex = -1
    private var framesFed = 0L // 채널당 샘플 수
    private val info = MediaCodec.BufferInfo()

    fun start() {
        encoder?.start()
        capture.start()
        running = true
        thread = Thread({ loop() }, "AudioPipeline").apply { start() }
    }

    private fun loop() {
        val buf = ShortArray(capture.chunkShorts)
        try {
            while (running) {
                val n = capture.read(buf)
                if (n <= 0) continue
                if (paused) {
                    drain(false)
                    continue
                }
                clockUs?.let { clock ->
                    val target = clock() - (n / channels) * 1_000_000L / sampleRate
                    if (target - ptsUs() > 200_000) framesFed = target * sampleRate / 1_000_000L
                }
                if (wav != null) {
                    wav.write(buf, n)
                } else {
                    feed(buf, n)
                    drain(false)
                }
            }
            encoder?.let { enc ->
                var idx: Int
                var tries = 0
                do {
                    idx = enc.dequeueInputBuffer(10_000)
                    if (idx < 0) drain(false)
                } while (idx < 0 && ++tries < 100)
                if (idx >= 0) enc.queueInputBuffer(idx, 0, 0, ptsUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drain(true)
            }
        } catch (e: Exception) {
            Log.e("AudioPipeline", "audio loop error", e)
        }
    }

    private fun ptsUs(): Long = framesFed * 1_000_000L / sampleRate

    private fun feed(pcm: ShortArray, count: Int) {
        val enc = encoder ?: return
        var offset = 0
        while (offset < count) {
            val idx = enc.dequeueInputBuffer(10_000)
            if (idx < 0) { drain(false); continue }
            val inBuf: ByteBuffer = enc.getInputBuffer(idx) ?: continue
            inBuf.clear()
            val shorts = minOf(count - offset, inBuf.remaining() / 2 / channels * channels)
            inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm, offset, shorts)
            enc.queueInputBuffer(idx, 0, shorts * 2, ptsUs(), 0)
            framesFed += shorts / channels
            offset += shorts
        }
    }

    private fun drain(untilEos: Boolean) {
        val enc = encoder ?: return
        val mux = muxer ?: return
        var idleLoops = 0
        while (true) {
            val idx = enc.dequeueOutputBuffer(info, if (untilEos) 10_000 else 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!untilEos || ++idleLoops > 200) return
                }
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> trackIndex = mux.addTrack(enc.outputFormat)
                idx >= 0 -> {
                    val out = enc.getOutputBuffer(idx)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (out != null && info.size > 0 && trackIndex >= 0) mux.write(trackIndex, out, info)
                    enc.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    /** 스레드를 종료하고 인코더를 정리한다 (blocking) */
    fun stop() {
        running = false
        thread?.join(5000)
        capture.release()
        encoder?.let { runCatching { it.stop() }; runCatching { it.release() } }
    }
}
