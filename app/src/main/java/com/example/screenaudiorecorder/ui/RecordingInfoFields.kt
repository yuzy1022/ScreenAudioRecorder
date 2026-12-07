package com.example.screenaudiorecorder.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.screenaudiorecorder.data.RecordingLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 태그 입력 상태 (입력 중인 텍스트 + 확정된 태그) */
class TagEditorState(initial: List<String> = emptyList()) {
    var input by mutableStateOf("")
    val tags = mutableStateListOf<String>().apply { addAll(initial) }

    /** 입력 중인 텍스트를 태그로 확정 */
    fun commit() {
        parseTags(input).forEach { if (it !in tags) tags.add(it) }
        input = ""
    }
}

/** 태그 입력 + 칩 + 최근 사용한 태그 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditor(state: TagEditorState) {
    val library by RecordingLibrary.items.collectAsState()
    val knownTags = remember(library) {
        library.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.input,
            onValueChange = { v -> state.input = v; if (v.endsWith(",") || v.endsWith(" ")) state.commit() },
            label = { Text("태그 (쉼표 또는 엔터로 추가)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { state.commit() }),
        )
        if (state.tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.tags.toList().forEach { t ->
                    InputChip(
                        selected = true, onClick = { state.tags.remove(t) }, label = { Text("#$t") },
                        trailingIcon = { Icon(Icons.Default.Close, "삭제", Modifier.size(16.dp)) },
                    )
                }
            }
        }
        val suggestions = knownTags.filter { it !in state.tags }.take(10)
        if (suggestions.isNotEmpty()) {
            Text("최근 사용한 태그", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestions.forEach { t -> AssistChip(onClick = { state.tags.add(t) }, label = { Text("#$t") }) }
            }
        }
    }
}

/** 선택한 이미지를 서비스에서도 읽을 수 있도록 앱 캐시로 복사 */
suspend fun copyThumbToCache(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        val f = File(ctx.cacheDir, "thumb_${System.currentTimeMillis()}.img")
        ctx.contentResolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        f.absolutePath
    }.getOrNull()
}

/**
 * 썸네일 선택 영역.
 * @param onPicked 새로 고른 이미지의 캐시 경로
 */
@Composable
fun ThumbnailPicker(thumbPath: String?, emptyHint: String, onPicked: (String) -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val thumb by rememberBitmap(thumbPath)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { copyThumbToCache(ctx, uri)?.let(onPicked) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("썸네일", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = 128.dp, height = 96.dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                } else {
                    Icon(Icons.Default.AddPhotoAlternate, "이미지 선택", Modifier.size(36.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (thumbPath != null) "선택한 이미지를 썸네일(커버 이미지)로 저장합니다." else emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (thumbPath != null) {
                    TextButton(onClick = onRemove) { Text("썸네일 제거") }
                }
            }
        }
    }
}
