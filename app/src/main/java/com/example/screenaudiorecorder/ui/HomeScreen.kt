package com.example.screenaudiorecorder.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.screenaudiorecorder.data.RecStatus
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecorderState
import com.example.screenaudiorecorder.data.SettingsRepository
import com.example.screenaudiorecorder.service.OutputSaver
import com.example.screenaudiorecorder.service.RecordingService

@Composable
fun HomeScreen(modifier: Modifier, onSelectMode: (RecordMode) -> Unit, onOpenSettings: () -> Unit, onOpenTimer: () -> Unit, onOpenInfo: () -> Unit) {
    val status by RecorderState.status.collectAsState()
    val elapsed by RecorderState.elapsedMs.collectAsState()
    val settings by SettingsRepository.state.collectAsState()
    val active = status is RecStatus.Recording || status is RecStatus.Countdown || status == RecStatus.Saving

    Column(
        modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("화면·오디오 녹화", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        if (active) StatusCard(status, elapsed, onOpenTimer, onOpenInfo)
        (status as? RecStatus.Saved)?.let {
            Text("✓ '${it.name}' 저장 완료", color = MaterialTheme.colorScheme.primary)
        }
        (status as? RecStatus.Error)?.let {
            Text(it.message, color = MaterialTheme.colorScheme.error)
        }

        ModeCard(
            icon = Icons.Default.ScreenshotMonitor,
            title = "화면 녹화",
            desc = "화면 + ${settings.screenAudioSource.label}\n" +
                "${if (settings.resolution == 0) "원본" else "${settings.resolution}p"} · ${settings.fps}fps · ${settings.videoBitrateKbps / 1000.0}Mbps",
            enabled = !active,
            onClick = { onSelectMode(RecordMode.SCREEN) },
        )
        ModeCard(
            icon = Icons.Default.GraphicEq,
            title = "오디오 녹음",
            desc = "화면 없이 ${settings.audioOnlySource.label}만 녹음\n" +
                "${settings.audioFormat.label} · ${settings.sampleRate / 1000.0}kHz" +
                if (settings.audioFormat.ext == "m4a") " · ${settings.audioBitrateKbps}kbps" else "",
            enabled = !active,
            onClick = { onSelectMode(RecordMode.AUDIO) },
        )
        if (settings.maxDurationMin > 0) {
            Text("⏱ 최대 녹화 시간 ${durationLabel(settings.maxDurationMin)} (녹화 시작 전·녹화 중 변경 가능)",
                style = MaterialTheme.typography.bodySmall)
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("저장 위치", style = MaterialTheme.typography.titleSmall)
                Text("영상: ${OutputSaver.describeFolder(settings, RecordMode.SCREEN)}", style = MaterialTheme.typography.bodySmall)
                Text("오디오: ${OutputSaver.describeFolder(settings, RecordMode.AUDIO)}", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.End)) { Text("설정 변경") }
            }
        }
        Text(
            "· 시스템 오디오 녹음은 Android 10 이상에서 지원되며, 일부 앱(통화, DRM 콘텐츠 등)은 캡처를 허용하지 않습니다.\n" +
                "· 오디오만 녹음할 때도 Android 정책상 '화면 공유' 동의 창이 표시됩니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusCard(status: RecStatus, elapsed: Long, onOpenTimer: () -> Unit, onOpenInfo: () -> Unit) {
    val ctx = LocalContext.current
    val limit by RecorderState.limitMs.collectAsState()
    val info by RecorderState.info.collectAsState()
    val settings by SettingsRepository.state.collectAsState()
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val label = when (status) {
                    is RecStatus.Countdown -> "곧 시작합니다…"
                    is RecStatus.Recording -> when {
                        status.paused -> "일시정지됨"
                        status.mode == RecordMode.SCREEN -> "화면 녹화 중"
                        else -> "오디오 녹음 중"
                    }
                    else -> "저장 중…"
                }
                Text(label, style = MaterialTheme.typography.titleMedium)
                if (info.name.isNotEmpty()) {
                    Text(
                        info.name + if (info.tags.isNotEmpty()) "  " + info.tags.joinToString(" ") { "#$it" } else "",
                        style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    )
                }
                Text(
                    RecordingService.formatElapsed(elapsed),
                    fontFamily = FontFamily.Monospace, fontSize = 32.sp, fontWeight = FontWeight.Bold,
                )
                if (status is RecStatus.Recording || status is RecStatus.Countdown) {
                    TextButton(onClick = onOpenTimer, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Default.Timer, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (limit > 0) "${RecordingService.formatElapsed((limit - elapsed).coerceAtLeast(0))} 후 자동 종료 · 변경"
                            else "자동 종료 타이머 설정"
                        )
                    }
                    TextButton(onClick = onOpenInfo, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Default.Edit, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("파일명·태그·썸네일 변경")
                    }
                    TextButton(
                        onClick = { SettingsRepository.update(ctx) { it.copy(showOverlay = !it.showOverlay) } },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Icon(if (settings.showOverlay) Icons.Default.VisibilityOff else Icons.Default.Visibility, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (settings.showOverlay) "플로팅 컨트롤 숨기기" else "플로팅 컨트롤 보이기")
                    }
                }
            }
            when (status) {
                is RecStatus.Recording -> {
                    FilledIconButton(onClick = {
                        RecordingService.send(ctx, if (status.paused) RecordingService.ACTION_RESUME else RecordingService.ACTION_PAUSE)
                    }) { Icon(if (status.paused) Icons.Default.PlayArrow else Icons.Default.Pause, "일시정지/재개") }
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = { RecordingService.send(ctx, RecordingService.ACTION_STOP) },
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Icon(Icons.Default.Stop, "정지") }
                }
                is RecStatus.Countdown -> TextButton(onClick = { RecordingService.send(ctx, RecordingService.ACTION_STOP) }) { Text("취소") }
                else -> CircularProgressIndicator(Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun ModeCard(icon: ImageVector, title: String, desc: String, enabled: Boolean, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(desc, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
