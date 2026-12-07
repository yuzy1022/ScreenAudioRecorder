package com.example.screenaudiorecorder.recorder

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * MP4/M4A 파일에 iTunes 스타일 메타데이터(제목, 코멘트=태그, 커버 이미지)를 기록한다.
 * moov/udta/meta/ilst 를 새로 만들어 파일 끝에 moov 를 다시 쓰고,
 * 기존 moov 가 중간에 있으면 'free' 박스로 바꿔 mdat 오프셋이 바뀌지 않게 한다.
 */
object Mp4MetadataWriter {
    private const val TAG = "Mp4Metadata"

    fun write(file: File, title: String, comment: String?, coverJpeg: ByteArray?) {
        try {
            RandomAccessFile(file, "rw").use { raf ->
                val len = raf.length()
                var pos = 0L
                var moovPos = -1L
                var moovSize = 0L
                while (pos + 8 <= len) {
                    raf.seek(pos)
                    var size = raf.readInt().toLong() and 0xFFFFFFFFL
                    val type = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.ISO_8859_1)
                    var header = 8
                    if (size == 1L) { size = raf.readLong(); header = 16 } else if (size == 0L) size = len - pos
                    if (size < header) return
                    if (type == "moov") {
                        if (header != 8) return
                        moovPos = pos; moovSize = size
                    }
                    pos += size
                }
                if (moovPos < 0 || moovSize > 64L * 1024 * 1024) return

                val moov = ByteArray(moovSize.toInt())
                raf.seek(moovPos); raf.readFully(moov)
                val newMoov = rebuildMoov(moov, buildMeta(title, comment, coverJpeg))

                if (moovPos + moovSize == len) {
                    raf.setLength(moovPos)
                    raf.seek(moovPos)
                } else {
                    raf.seek(moovPos + 4)
                    raf.write("free".toByteArray(Charsets.ISO_8859_1))
                    raf.seek(len)
                }
                raf.write(newMoov)
            }
        } catch (e: Exception) {
            Log.w(TAG, "metadata write failed", e)
        }
    }

    private fun rebuildMoov(moov: ByteArray, meta: ByteArray): ByteArray {
        val children = ByteArrayOutputStream()
        val udtaChildren = ByteArrayOutputStream()
        var p = 8
        while (p + 8 <= moov.size) {
            val size = ByteBuffer.wrap(moov, p, 4).int
            if (size < 8 || p + size > moov.size) break
            val type = String(moov, p + 4, 4, Charsets.ISO_8859_1)
            if (type == "udta") {
                // 기존 udta 자식 중 meta 를 제외하고 보존
                var q = p + 8
                while (q + 8 <= p + size) {
                    val cs = ByteBuffer.wrap(moov, q, 4).int
                    if (cs < 8 || q + cs > p + size) break
                    if (String(moov, q + 4, 4, Charsets.ISO_8859_1) != "meta") udtaChildren.write(moov, q, cs)
                    q += cs
                }
            } else {
                children.write(moov, p, size)
            }
            p += size
        }
        udtaChildren.write(meta)
        children.write(box("udta", udtaChildren.toByteArray()))
        return box("moov", children.toByteArray())
    }

    private fun buildMeta(title: String, comment: String?, cover: ByteArray?): ByteArray {
        val ilst = ByteArrayOutputStream()
        ilst.write(textItem(byteArrayOf(0xA9.toByte(), 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte()), title))
        if (!comment.isNullOrBlank()) {
            ilst.write(textItem(byteArrayOf(0xA9.toByte(), 'c'.code.toByte(), 'm'.code.toByte(), 't'.code.toByte()), comment))
        }
        ilst.write(textItem(byteArrayOf(0xA9.toByte(), 't'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte()), "ScreenAudioRecorder"))
        if (cover != null) {
            val isPng = cover.size > 4 && cover[0] == 0x89.toByte() && cover[1] == 'P'.code.toByte()
            ilst.write(box("covr".toByteArray(Charsets.ISO_8859_1), dataBox(if (isPng) 14 else 13, cover)))
        }
        val hdlr = box(
            "hdlr",
            ByteArray(8) + "mdir".toByteArray(Charsets.ISO_8859_1) + "appl".toByteArray(Charsets.ISO_8859_1) + ByteArray(9)
        )
        val metaPayload = ByteArray(4) /* version+flags */ + hdlr + box("ilst", ilst.toByteArray())
        return box("meta", metaPayload)
    }

    private fun textItem(type: ByteArray, text: String) = box(type, dataBox(1, text.toByteArray(Charsets.UTF_8)))

    private fun dataBox(dataType: Int, payload: ByteArray): ByteArray =
        box("data", ByteBuffer.allocate(8).putInt(dataType).putInt(0).array() + payload)

    private fun box(type: String, payload: ByteArray) = box(type.toByteArray(Charsets.ISO_8859_1), payload)

    private fun box(type: ByteArray, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + payload.size).putInt(8 + payload.size).put(type).put(payload).array()
}
