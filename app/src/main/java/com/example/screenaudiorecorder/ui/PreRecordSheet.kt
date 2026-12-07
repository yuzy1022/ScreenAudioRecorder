package com.example.screenaudiorecorder.ui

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.screenaudiorecorder.RecordingRequest
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecordingLibrary
import com.example.screenaudiorecorder.data.SettingsRepository
import com.example.screenaudiorecorder.service.RecordingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PreRecordSheet(mode: RecordMode, onDismiss: () -> Unit, onStart: (RecordingRequest) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(RecordingService.defaultName(mode)) }
    var tagInput by remember { mutableStateOf("") }
    val tags = remember { mutableStateListOf<String>() }
    var thumbPath by remember { mutableStateOf<String?>(null) }
    var maxMin by remember { mutableStateOf(SettingsRepository.get(ctx).maxDurationMin) }
    var showMaxDialog by remember { mutableStateOf(false) }
    val thumb by rememberBitmap(thumbPath)
    val library by RecordingLibrary.items.collectAsState()
    val settings by SettingsRepository.state.collectAsState()
    val knownTags = remember(library) { library.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            // 서비스에서도 읽을 수 있도록 앱 캐시로 복사
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(ctx.cacheDir, "thumb_${System.currentTimeMillis()}.img")
                    ctx.contentResolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
                    f.absolutePath
                }.getOrNull()
            }
            thumbPath?.let { File(it).delete() }
            thumbPath = path
        }
    }

    fun commitTags() {
        parseTags(tagInput).forEach { if (it !in tags) tags.add(it) }
        tagInput = ""
    }

    ModalBottomSheet(onDismissRequest = { thumbPath?.let { File(it).delete() }; onDismiss() }, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                if (mode == RecordMode.SCREEN) "화면 녹화 준비" else "오디오 녹음 준비",
                style = MaterialTheme.typography.titleLarge,
            )

            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("파일명") },
                suffix = { Text(if (mode == RecordMode.SCREEN) ".mp4" else ".${settings.audioFormat.ext}") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = tagInput,
                onValueChange = { v -> if (v.endsWith(",") || v.endsWith(" ")) { tagInput = v; commitTags() } else tagInput = v },
                label = { Text("태그 (쉼표 또는 엔터로 추가)") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commitTags() }),
            )
            if (tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { t ->
                        InputChip(
                            selected = true, onClick = { tags.remove(t) }, label = { Text("#$t") },
                            trailingIcon = { Icon(Icons.Default.Close, "삭제", Modifier.size(16.dp)) },
                        )
                    }
                }
            }
            val suggestions = knownTags.filter { it !in tags }.take(10)
            if (suggestions.isNotEmpty()) {
                Text("최근 사용한 태그", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    suggestions.forEach { t -> AssistChip(onClick = { tags.add(t) }, label = { Text("#$t") }) }
                }
            }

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
                        if (thumbPath != null) "선택한 이미지를 썸네일(커버 이미지)로 저장합니다."
                        else if (mode == RecordMode.SCREEN) "선택하지 않으면 영상의 첫 장면을 사용합니다."
                        else "선택하지 않으면 썸네일 없이 저장합니다.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (thumbPath != null) {
                        TextButton(onClick = { thumbPath?.let { File(it).delete() }; thumbPath = null }) { Text("썸네일 제거") }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { showMaxDialog = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Timer, null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("자동 종료 (최대 녹화 시간)", style = MaterialTheme.typography.labelLarge)
                    Text(
                        if (maxMin > 0) "녹화 ${durationLabel(maxMin)} 후 자동 종료 · 녹화 중에도 변경 가능" else "제한 없음",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("변경", color = MaterialTheme.colorScheme.primary)
            }
            if (showMaxDialog) {
                MaxDurationDialog("자동 종료", maxMin, onConfirm = { maxMin = it }, onDismiss = { showMaxDialog = false })
            }

            Button(
                onClick = {
                    commitTags()
                    onStart(
                        RecordingRequest(
                            mode = mode,
                            fileName = name.ifBlank { RecordingService.defaultName(mode) },
                            tags = tags.toList(),
                            thumbPath = thumbPath,
                            maxDurationMin = maxMin,
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            ) {
                Icon(Icons.Default.FiberManualRecord, null)
                Spacer(Modifier.width(8.dp))
                Text(if (mode == RecordMode.SCREEN) "녹화 시작" else "녹음 시작")
            }
        }
    }
}
