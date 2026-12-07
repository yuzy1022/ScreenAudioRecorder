package com.example.screenaudiorecorder.recorder

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer

/**
 * 여러 인코더 스레드가 공유하는 MediaMuxer.
 * 모든 트랙이 추가되기 전에 들어온 샘플은 메모리에 보관했다가 start 후 기록한다.
 */
class SyncMuxer(path: String, private val expectedTracks: Int) {
    private val muxer = MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var added = 0
    private var started = false
    private var released = false
    private val pending = ArrayList<Triple<Int, ByteBuffer, MediaCodec.BufferInfo>>()
    private val lastPts = HashMap<Int, Long>()
    var samplesWritten = 0L
        private set

    @Synchronized
    fun addTrack(format: MediaFormat): Int {
        val idx = muxer.addTrack(format)
        added++
        if (added == expectedTracks) startNow()
        return idx
    }

    private fun startNow() {
        if (started) return
        muxer.start()
        started = true
        pending.forEach { (t, b, i) -> writeInternal(t, b, i) }
        pending.clear()
    }

    @Synchronized
    fun write(track: Int, buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (released || info.size <= 0) return
        if (!started) {
            val copy = ByteBuffer.allocateDirect(info.size)
            buf.position(info.offset); buf.limit(info.offset + info.size)
            copy.put(buf); copy.flip()
            val ci = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
            pending.add(Triple(track, copy, ci))
            return
        }
        writeInternal(track, buf, info)
    }

    private fun writeInternal(track: Int, buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        val last = lastPts[track] ?: -1L
        if (info.presentationTimeUs <= last) info.presentationTimeUs = last + 1
        lastPts[track] = info.presentationTimeUs
        muxer.writeSampleData(track, buf, info)
        samplesWritten++
    }

    /** @return 정상적으로 파일이 만들어졌으면 true */
    @Synchronized
    fun stop(): Boolean {
        if (released) return false
        released = true
        var ok = false
        try {
            if (!started && added > 0) startNow()
            if (started && samplesWritten > 0) {
                muxer.stop()
                ok = true
            }
        } catch (e: Exception) {
            ok = false
        } finally {
            runCatching { muxer.release() }
        }
        return ok
    }
}
