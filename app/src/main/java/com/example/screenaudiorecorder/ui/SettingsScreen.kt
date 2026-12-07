package com.example.screenaudiorecorder.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.screenaudiorecorder.data.AudioFileFormat
import com.example.screenaudiorecorder.data.AudioSource
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecorderSettings
import com.example.screenaudiorecorder.data.ScreenOffAction
import com.example.screenaudiorecorder.data.SettingsRepository
import com.example.screenaudiorecorder.service.OutputSaver

@Composable
fun SettingsScreen(modifier: Modifier) {
    val ctx = LocalContext.current
    val s by SettingsRepository.state.collectAsState()
    fun set(t: (RecorderSettings) -> RecorderSettings) = SettingsRepository.update(ctx, t)

    // 폴더 선택 대상: "video" / "audio" / "thumb"
    var pickFor by remember { mutableStateOf<String?>(null) }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val mode = pickFor
        if (uri != null && mode != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            set {
                when (mode) {
                    "video" -> it.copy(videoFolderUri = uri.toString())
                    "audio" -> it.copy(audioFolderUri = uri.toString())
                    else -> it.copy(thumbnailFolderUri = uri.toString())
                }
            }
        }
    }

    Column(modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        Text("설정", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(20.dp, 16.dp))

        Section("화면 녹화 품질")
        ChoiceRow("해상도", s.resolution,
            listOf(0 to "기기 원본", 1440 to "1440p (QHD)", 1080 to "1080p (FHD)", 720 to "720p (HD)", 480 to "480p")) { v -> set { it.copy(resolution = v) } }
        ChoiceRow("프레임 레이트", s.fps, listOf(24 to "24 fps", 30 to "30 fps", 60 to "60 fps")) { v -> set { it.copy(fps = v) } }
        ChoiceRow("비디오 비트레이트", s.videoBitrateKbps,
            listOf(2000 to "2 Mbps (저용량)", 4000 to "4 Mbps", 8000 to "8 Mbps (권장)", 12000 to "12 Mbps", 16000 to "16 Mbps", 24000 to "24 Mbps (고화질)")) { v -> set { it.copy(videoBitrateKbps = v) } }
        ChoiceRow("화면 녹화 소리", s.screenAudioSource, AudioSource.entries.map { it to it.label }) { v -> set { it.copy(screenAudioSource = v) } }

        Section("오디오")
        ChoiceRow("오디오 녹음 입력", s.audioOnlySource,
            AudioSource.entries.filter { it != AudioSource.NONE }.map { it to it.label }) { v -> set { it.copy(audioOnlySource = v) } }
        ChoiceRow("오디오 파일 형식", s.audioFormat, AudioFileFormat.entries.map { it to it.label }) { v -> set { it.copy(audioFormat = v) } }
        ChoiceRow("오디오 비트레이트 (AAC)", s.audioBitrateKbps,
            listOf(96 to "96 kbps", 128 to "128 kbps", 192 to "192 kbps", 256 to "256 kbps", 320 to "320 kbps")) { v -> set { it.copy(audioBitrateKbps = v) } }
        ChoiceRow("샘플레이트", s.sampleRate, listOf(44100 to "44.1 kHz", 48000 to "48 kHz")) { v -> set { it.copy(sampleRate = v) } }
        SwitchRow("스테레오", "끄면 모노로 녹음합니다.", s.stereo) { v -> set { it.copy(stereo = v) } }

        Section("저장 위치")
        FolderRow("영상 저장 폴더", OutputSaver.describeFolder(s, RecordMode.SCREEN), s.videoFolderUri != null,
            onPick = { pickFor = "video"; treePicker.launch(null) },
            onReset = { set { it.copy(videoFolderUri = null) } })
        FolderRow("오디오 저장 폴더", OutputSaver.describeFolder(s, RecordMode.AUDIO), s.audioFolderUri != null,
            onPick = { pickFor = "audio"; treePicker.launch(null) },
            onReset = { set { it.copy(audioFolderUri = null) } })
        TextRow(
            "기본 위치 하위 폴더",
            "비워 두면 Movies/·Music/ 에 바로 저장 (직접 고른 폴더에는 항상 바로 저장)",
            s.subFolderName,
            placeholder = "없음",
        ) { v -> set { it.copy(subFolderName = if (v.isBlank()) "" else OutputSaver.sanitize(v)) } }
        SwitchRow("썸네일 이미지 따로 저장", "녹화 파일과 같은 이름의 .jpg 를 함께 저장", s.saveThumbnailFile) { v -> set { it.copy(saveThumbnailFile = v) } }
        if (s.saveThumbnailFile) {
            FolderRow("썸네일 저장 폴더", OutputSaver.describeThumbnailFolder(s), s.thumbnailFolderUri != null,
                onPick = { pickFor = "thumb"; treePicker.launch(null) },
                onReset = { set { it.copy(thumbnailFolderUri = null) } })
        }

        Section("녹화 중")
        SwitchRow("플로팅 컨트롤 표시", "화면 위에 녹화 시간과 일시정지/정지/편집 버튼 표시. 녹화 중에도 바로 적용되며, 가장자리로 접어둘 수 있습니다. (Android 정책상 전체 화면 녹화 영상에는 함께 찍힙니다)", s.showOverlay) { v -> set { it.copy(showOverlay = v) } }
        ChoiceRow("화면이 꺼지면", s.screenOffAction, ScreenOffAction.entries.map { it to it.label }) { v -> set { it.copy(screenOffAction = v) } }
        Text(
            "‘계속 녹화’는 화면이 꺼져도 CPU를 깨워 두고 소리를 계속 녹음합니다. 화면 녹화는 꺼져 있는 동안 마지막 화면이 멈춘 채로 기록됩니다. " +
                "일부 기기/Android 버전은 보안 정책상 화면이 잠기면 시스템이 화면 캡처를 종료할 수 있으며, 이때는 그 시점까지 자동 저장됩니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        var showMax by remember { mutableStateOf(false) }
        RowBase("최대 녹화 시간 (자동 종료)", durationLabel(s.maxDurationMin) + " — 녹화 준비 화면과 녹화 중에도 변경 가능", { showMax = true })
        if (showMax) {
            MaxDurationDialog("최대 녹화 시간", s.maxDurationMin, onConfirm = { v -> set { it.copy(maxDurationMin = v) } }, onDismiss = { showMax = false })
        }
        ChoiceRow("시작 카운트다운", s.countdownSec, listOf(0 to "없음", 3 to "3초", 5 to "5초", 10 to "10초")) { v -> set { it.copy(countdownSec = v) } }
        Text("", Modifier.padding(16.dp))
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider()
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun RowBase(title: String, subtitle: String?, onClick: (() -> Unit)?, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
private fun <T> ChoiceRow(title: String, value: T, options: List<Pair<T, String>>, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    RowBase(title, options.firstOrNull { it.first == value }?.second ?: value.toString(), { open = true })
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { (v, label) ->
                        Row(
                            Modifier.fillMaxWidth().selectable(v == value) { onSelect(v); open = false }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = v == value, onClick = null)
                            Text(label, Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("닫기") } },
        )
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    RowBase(title, subtitle, { onChange(!checked) }) { Switch(checked, onChange) }
}

@Composable
private fun FolderRow(title: String, path: String, custom: Boolean, onPick: () -> Unit, onReset: () -> Unit) {
    RowBase(title, path + if (custom) "" else " (기본)", onPick) {
        if (custom) TextButton(onClick = onReset) { Text("기본값") }
    }
}

@Composable
private fun TextRow(title: String, subtitle: String, value: String, placeholder: String = "", onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var text by remember(value) { mutableStateOf(value) }
    RowBase(title, "${value.ifEmpty { placeholder }} — $subtitle", { open = true })
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text(placeholder) }) },
            confirmButton = { TextButton(onClick = { onChange(text.trim()); open = false }) { Text("저장") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("취소") } },
        )
    }
}
