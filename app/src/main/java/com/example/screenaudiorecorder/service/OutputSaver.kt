package com.example.screenaudiorecorder.service

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecorderSettings
import java.io.File

/** 임시 녹화 파일을 설정된 저장 위치(MediaStore 기본 폴더 또는 사용자가 고른 폴더)로 복사 */
object OutputSaver {

    fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().take(120).ifEmpty { "recording" }

    fun folderUri(settings: RecorderSettings, mode: RecordMode): String? =
        if (mode == RecordMode.SCREEN) settings.videoFolderUri else settings.audioFolderUri

    fun defaultRelativePath(settings: RecorderSettings, mode: RecordMode): String {
        val root = if (mode == RecordMode.SCREEN) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        return withSubFolder(root, settings)
    }

    /** 하위 폴더 이름이 비어 있으면 root 에 바로 저장 */
    private fun withSubFolder(root: String, settings: RecorderSettings): String {
        val sub = settings.subFolderName.trim()
        return if (sub.isEmpty()) root else "$root/${sanitize(sub)}"
    }

    fun save(
        context: Context,
        src: File,
        displayName: String,
        mime: String,
        mode: RecordMode,
        settings: RecorderSettings,
        title: String,
    ): Uri {
        val tree = folderUri(settings, mode)
        return if (tree != null) {
            copyToTree(context, Uri.parse(tree), displayName, mime) { out -> src.inputStream().use { it.copyTo(out) } }
        } else {
            val collection = if (mode == RecordMode.SCREEN)
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            insertMediaStore(context, collection, displayName, mime, defaultRelativePath(settings, mode), title) { out ->
                src.inputStream().use { it.copyTo(out) }
            }
        }
    }

    /** 썸네일 이미지를 지정한 썸네일 폴더 → 녹화 파일과 같은 폴더 → Pictures/ 순으로 별도 저장 */
    fun saveSidecarImage(context: Context, jpeg: ByteArray, baseName: String, mode: RecordMode, settings: RecorderSettings): Uri {
        val name = "$baseName.jpg"
        val tree = settings.thumbnailFolderUri ?: folderUri(settings, mode)
        return if (tree != null) {
            copyToTree(context, Uri.parse(tree), name, "image/jpeg") { it.write(jpeg) }
        } else {
            insertMediaStore(
                context,
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                name, "image/jpeg",
                withSubFolder(Environment.DIRECTORY_PICTURES, settings),
                baseName,
            ) { it.write(jpeg) }
        }
    }

    private fun copyToTree(
        context: Context, tree: Uri, displayName: String, mime: String,
        writer: (java.io.OutputStream) -> Unit,
    ): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(context.contentResolver, parent, mime, displayName)
            ?: error("선택한 폴더에 파일을 만들 수 없습니다.")
        context.contentResolver.openOutputStream(doc)!!.use(writer)
        return doc
    }

    private fun insertMediaStore(
        context: Context, collection: Uri, displayName: String, mime: String, relativePath: String, title: String,
        writer: (java.io.OutputStream) -> Unit,
    ): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.TITLE, title)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("저장소에 파일을 만들 수 없습니다.")
        try {
            resolver.openOutputStream(uri)!!.use(writer)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /** 썸네일 별도 저장 위치 설명 */
    fun describeThumbnailFolder(settings: RecorderSettings): String =
        settings.thumbnailFolderUri?.let { describeTree(it) }
            ?: "녹화 파일과 같은 폴더 · 기본 위치면 ${withSubFolder(Environment.DIRECTORY_PICTURES, settings)}"

    /** 사람이 읽기 쉬운 저장 위치 설명 */
    fun describeFolder(settings: RecorderSettings, mode: RecordMode): String {
        val tree = folderUri(settings, mode) ?: return defaultRelativePath(settings, mode)
        return describeTree(tree)
    }

    private fun describeTree(tree: String): String {
        return runCatching {
            Uri.decode(DocumentsContract.getTreeDocumentId(Uri.parse(tree))).replace("primary:", "내장 저장소/")
        }.getOrDefault(tree)
    }
}
