package com.example.screenaudiorecorder.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.screenaudiorecorder.data.RecStatus
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecorderState
import com.example.screenaudiorecorder.data.SettingsRepository
import com.example.screenaudiorecorder.service.RecordingService
import java.io.File

/** 녹화 중 파일명 / 태그 / 썸네일 변경 */
@Composable
fun LiveInfoDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val status by RecorderState.status.collectAsState()
    val settings by SettingsRepository.state.collectAsState()
    val initial = remember { RecorderState.info.value }
    var name by remember { mutableStateOf(initial.name) }
    val tagState = remember { TagEditorState(initial.tags) }
    var thumbPath by remember { mutableStateOf(initial.thumbPath) }
    var thumbChanged by remember { mutableStateOf(false) }
    /** 이 창에서 새로 고른(아직 서비스에 넘기지 않은) 임시 이미지 */
    var tempThumb by remember { mutableStateOf<String?>(null) }

    val mode = when (val s = status) {
        is RecStatus.Recording -> s.mode
        is RecStatus.Countdown -> s.mode
        else -> null
    }

    fun discardTemp() { tempThumb?.let { File(it).delete() }; tempThumb = null }
    fun cancel() { discardTemp(); onDismiss() }

    AlertDialog(
        onDismissRequest = ::cancel,
        title = { Text("저장 정보 변경") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (mode == null) {
                    Text("진행 중인 녹화가 없습니다.")
                    return@Column
                }
                Text("녹화를 멈추지 않고 저장될 파일명·태그·썸네일을 바꿉니다. 녹화 종료 시점의 값으로 저장됩니다.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("파일명") },
                    suffix = { Text(if (mode == RecordMode.SCREEN) ".mp4" else ".${settings.audioFormat.ext}") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                TagEditor(tagState)
                ThumbnailPicker(
                    thumbPath = thumbPath,
                    emptyHint = if (mode == RecordMode.SCREEN) "선택하지 않으면 영상의 첫 장면을 사용합니다."
                    else "선택하지 않으면 썸네일 없이 저장합니다.",
                    onPicked = { path -> discardTemp(); tempThumb = path; thumbPath = path; thumbChanged = true },
                    onRemove = { discardTemp(); thumbPath = null; thumbChanged = true },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = mode != null,
                onClick = {
                    tagState.commit()
                    RecordingService.updateInfo(
                        ctx,
                        name = name.ifBlank { RecordingService.defaultName(mode ?: RecordMode.SCREEN) },
                        tags = tagState.tags.toList(),
                        thumbChanged = thumbChanged,
                        thumbPath = thumbPath,
                    )
                    tempThumb = null // 서비스가 소유
                    onDismiss()
                },
            ) { Text("적용") }
        },
        dismissButton = { TextButton(onClick = ::cancel) { Text("취소") } },
    )
}
