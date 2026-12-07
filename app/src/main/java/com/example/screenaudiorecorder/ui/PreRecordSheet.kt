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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(RecordingService.defaultName(mode)) }
    val tagState = remember { TagEditorState() }
    var thumbPath by remember { mutableStateOf<String?>(null) }
    var maxMin by remember { mutableStateOf(SettingsRepository.get(ctx).maxDurationMin) }
    var showMaxDialog by remember { mutableStateOf(false) }
    val settings by SettingsRepository.state.collectAsState()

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

            TagEditor(tagState)

            ThumbnailPicker(
                thumbPath = thumbPath,
                emptyHint = if (mode == RecordMode.SCREEN) "선택하지 않으면 영상의 첫 장면을 사용합니다."
                else "선택하지 않으면 썸네일 없이 저장합니다.",
                onPicked = { path -> thumbPath?.let { File(it).delete() }; thumbPath = path },
                onRemove = { thumbPath?.let { File(it).delete() }; thumbPath = null },
            )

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
                    tagState.commit()
                    onStart(
                        RecordingRequest(
                            mode = mode,
                            fileName = name.ifBlank { RecordingService.defaultName(mode) },
                            tags = tagState.tags.toList(),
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
