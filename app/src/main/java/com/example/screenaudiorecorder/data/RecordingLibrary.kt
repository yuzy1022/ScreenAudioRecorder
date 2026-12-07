package com.example.screenaudiorecorder.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RecordingEntry(
    val id: String,
    val mode: RecordMode,
    val name: String,
    val uri: String,
    val mime: String,
    val tags: List<String>,
    /** 따로 저장한 썸네일 이미지 파일의 URI (없으면 녹화 파일 자체에서 읽음). 앱 내부에 복사본을 두지 않는다 */
    val thumbUri: String?,
    val durationMs: Long,
    val sizeBytes: Long,
    val createdAt: Long,
)

/** 앱 내부 녹화 목록 - 저장된 파일의 URI 와 파일명/태그 등 메타데이터만 JSON 으로 보관 (파일 복사본 없음) */
object RecordingLibrary {
    private val _items = MutableStateFlow<List<RecordingEntry>>(emptyList())
    val items: StateFlow<List<RecordingEntry>> get() = _items
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "library.json")
    /** 이전 버전이 목록용으로 복사해 두던 썸네일 폴더 (마이그레이션 시 삭제) */
    private fun legacyThumbDir(context: Context) = File(context.filesDir, "thumbs")

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val legacy = legacyThumbDir(context)
        val hadLegacy = legacy.exists()
        if (hadLegacy) legacy.deleteRecursively()
        val f = file(context)
        if (!f.exists()) return
        val list = runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val tagsArr = o.optJSONArray("tags") ?: JSONArray()
                RecordingEntry(
                    id = o.getString("id"),
                    mode = runCatching { RecordMode.valueOf(o.getString("mode")) }.getOrDefault(RecordMode.SCREEN),
                    name = o.getString("name"),
                    uri = o.getString("uri"),
                    mime = o.optString("mime"),
                    tags = (0 until tagsArr.length()).map { tagsArr.getString(it) },
                    thumbUri = o.optString("thumbUri").ifEmpty { null },
                    durationMs = o.optLong("durationMs"),
                    sizeBytes = o.optLong("sizeBytes"),
                    createdAt = o.optLong("createdAt"),
                )
            }
        }.getOrDefault(emptyList())
        _items.value = list.sortedByDescending { it.createdAt }
        if (hadLegacy) persist(context) // 예전 thumbPath 항목 정리
    }

    @Synchronized
    fun add(context: Context, entry: RecordingEntry) {
        load(context)
        _items.value = (listOf(entry) + _items.value)
        persist(context)
    }

    @Synchronized
    fun update(context: Context, entry: RecordingEntry) {
        load(context)
        _items.value = _items.value.map { if (it.id == entry.id) entry else it }
        persist(context)
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        load(context)
        _items.value = _items.value.filterNot { it.id == id }
        persist(context)
    }

    private fun persist(context: Context) {
        val arr = JSONArray()
        _items.value.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("mode", e.mode.name)
                put("name", e.name)
                put("uri", e.uri)
                put("mime", e.mime)
                put("tags", JSONArray(e.tags))
                put("thumbUri", e.thumbUri ?: "")
                put("durationMs", e.durationMs)
                put("sizeBytes", e.sizeBytes)
                put("createdAt", e.createdAt)
            })
        }
        val f = file(context)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(f)
    }
}
