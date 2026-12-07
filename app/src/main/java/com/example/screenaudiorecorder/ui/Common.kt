package com.example.screenaudiorecorder.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecordingEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun rememberBitmap(path: String?, maxSide: Int = 512): State<Bitmap?> =
    produceState<Bitmap?>(initialValue = null, path) {
        value = if (path == null) null else withContext(Dispatchers.IO) { decodeSampled(path, maxSide) }
    }

fun decodeSampled(path: String, maxSide: Int): Bitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

/** 목록 썸네일 메모리 캐시 (디스크에는 저장하지 않음) */
private val thumbCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** 녹화 목록 썸네일: 따로 저장한 .jpg → 파일에 내장된 커버 이미지 → (영상) 1초 지점 프레임 순으로 저장된 파일에서 직접 읽는다 */
@Composable
fun rememberEntryThumbnail(e: RecordingEntry, maxSide: Int): State<Bitmap?> {
    val ctx = LocalContext.current.applicationContext
    val key = "${e.id}@$maxSide"
    return produceState(initialValue = thumbCache.get(key), key) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) { loadEntryThumbnail(ctx, e, maxSide) }?.also { thumbCache.put(key, it) }
    }
}

private fun loadEntryThumbnail(ctx: Context, e: RecordingEntry, maxSide: Int): Bitmap? {
    e.thumbUri?.let { u ->
        runCatching { ctx.contentResolver.openInputStream(Uri.parse(u))?.use { it.readBytes() } }.getOrNull()
            ?.let { decodeSampled(it, maxSide) }?.let { return it }
    }
    return runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, Uri.parse(e.uri))
            r.embeddedPicture?.let { decodeSampled(it, maxSide) }
                ?: if (e.mode == RecordMode.SCREEN) {
                    (r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(0))
                        ?.let { scaleDown(it, maxSide) }
                } else null
        } finally {
            r.release()
        }
    }.getOrNull()
}

private fun decodeSampled(bytes: ByteArray, maxSide: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun scaleDown(bmp: Bitmap, maxSide: Int): Bitmap {
    val s = maxOf(bmp.width, bmp.height)
    if (s <= maxSide) return bmp
    val k = maxSide.toFloat() / s
    return Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%d KB".format(bytes / 1024)
}

/** "a, b #c" → [a, b, c] */
fun parseTags(text: String): List<String> =
    text.split(',', ' ', '#', '\n').map { it.trim() }.filter { it.isNotEmpty() }
