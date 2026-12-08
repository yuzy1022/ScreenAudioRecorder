package com.example.screenaudiorecorder.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.SettingsRepository

/** 빠른 설정 타일로 시작할 때 화면 녹화 / 오디오 녹음 선택 */
@Composable
fun QuickModeDialog(onSelect: (RecordMode) -> Unit, onDismiss: () -> Unit) {
    val s by SettingsRepository.state.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("무엇을 녹화할까요?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ModeOption(
                    Icons.Default.ScreenshotMonitor, "화면 녹화",
                    "화면 + ${s.screenAudioSource.label}",
                ) { onSelect(RecordMode.SCREEN) }
                ModeOption(
                    Icons.Default.GraphicEq, "오디오 녹음",
                    "화면 없이 ${s.audioOnlySource.label}만 · ${s.audioFormat.label}",
                ) { onSelect(RecordMode.AUDIO) }
                Text(
                    "기본 파일명으로 바로 시작합니다. 파일명·태그는 녹화 중 플로팅 컨트롤의 연필 버튼으로 바꿀 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
private fun ModeOption(icon: ImageVector, title: String, desc: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(desc, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
