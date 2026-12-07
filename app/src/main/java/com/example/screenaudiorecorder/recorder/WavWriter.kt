package com.example.screenaudiorecorder.recorder

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** PCM 16bit WAV 파일 작성기 (LIST/INFO 청크로 제목·코멘트 기록) */
class WavWriter(file: File, private val sampleRate: Int, private val channels: Int) {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private var dataBytes = 0L
    private var bytes = ByteArray(0)

    init {
        raf.write(ByteArray(44)) // 헤더 자리
    }

    fun write(pcm: ShortArray, count: Int) {
        val n = count * 2
        if (bytes.size < n) bytes = ByteArray(n)
        ByteBuffer.wrap(bytes, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm, 0, count)
        raf.write(bytes, 0, n)
        dataBytes += n
    }

    fun close(title: String?, comment: String?) {
        if (dataBytes % 2 == 1L) raf.write(0)
        val info = buildInfoChunk(title, comment)
        if (info != null) raf.write(info)
        val total = raf.length()
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt((total - 8).toInt())
        h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16)
        h.putShort(1); h.putShort(channels.toShort())
        h.putInt(sampleRate); h.putInt(sampleRate * channels * 2)
        h.putShort((channels * 2).toShort()); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(dataBytes.toInt())
        raf.seek(0); raf.write(h.array())
        raf.close()
    }

    private fun buildInfoChunk(title: String?, comment: String?): ByteArray? {
        val items = listOfNotNull(
            title?.takeIf { it.isNotBlank() }?.let { "INAM" to it },
            comment?.takeIf { it.isNotBlank() }?.let { "ICMT" to it },
        )
        if (items.isEmpty()) return null
        val body = java.io.ByteArrayOutputStream()
        body.write("INFO".toByteArray())
        items.forEach { (id, text) ->
            val data = text.toByteArray(Charsets.UTF_8) + 0
            body.write(id.toByteArray())
            body.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).array())
            body.write(data)
            if (data.size % 2 == 1) body.write(0)
        }
        val b = body.toByteArray()
        return "LIST".toByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(b.size).array() + b
    }
}
