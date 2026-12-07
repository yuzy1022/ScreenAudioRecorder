package com.example.screenaudiorecorder.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.screenaudiorecorder.data.RecStatus
import com.example.screenaudiorecorder.data.RecorderState
import com.example.screenaudiorecorder.service.RecordingService

private val PRESETS = listOf(5, 10, 15, 30, 60, 90, 120, 180)

fun durationLabel(min: Int): String = when {
    min <= 0 -> "제한 없음"
    min < 60 -> "${min}분"
    min % 60 == 0 -> "${min / 60}시간"
    else -> "${min / 60}시간 ${min % 60}분"
}

/** 최대 녹화 시간 선택 (설정 / 녹화 준비 화면) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaxDurationDialog(title: String, initialMin: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var selected by remember { mutableStateOf(initialMin) }
    var custom by remember { mutableStateOf(if (initialMin > 0 && initialMin !in PRESETS) initialMin.toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("녹화 시간이 이 값에 도달하면 자동으로 녹화를 종료하고 저장합니다. (일시정지 시간은 제외)",
                    style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected == 0, { selected = 0; custom = "" }, { Text("제한 없음") })
                    PRESETS.forEach { m -> FilterChip(selected == m && custom.isEmpty(), { selected = m; custom = "" }, { Text(durationLabel(m)) }) }
                }
                OutlinedTextField(
                    value = custom,
                    onValueChange = { v -> custom = v.filter(Char::isDigit).take(4); custom.toIntOrNull()?.let { selected = it } },
                    label = { Text("직접 입력 (분)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selected.coerceAtLeast(0)); onDismiss() }) { Text("확인") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

/** 녹화 중 자동 종료 시점 변경 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveTimerDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val status by RecorderState.status.collectAsState()
    val elapsed by RecorderState.elapsedMs.collectAsState()
    val limit by RecorderState.limitMs.collectAsState()
    var custom by remember { mutableStateOf("") }
    val active = status is RecStatus.Recording || status is RecStatus.Countdown

    fun setAfter(min: Int) = RecordingService.setLimit(ctx, elapsed + min * 60_000L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("자동 종료 타이머") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!active) {
                    Text("진행 중인 녹화가 없습니다.")
                    return@Column
                }
                Text(
                    if (limit > 0) "${RecordingService.formatElapsed((limit - elapsed).coerceAtLeast(0))} 후 자동 종료\n(녹화 시간 ${RecordingService.formatElapsed(limit)}에 종료)"
                    else "자동 종료 꺼짐",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text("지금부터", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PRESETS.forEach { m -> AssistChip(onClick = { setAfter(m) }, label = { Text("${durationLabel(m)} 후") }) }
                }
                if (limit > 0) {
                    Text("연장", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5, 10, 30, 60).forEach { m ->
                            AssistChip(onClick = { RecordingService.extend(ctx, m * 60_000L) }, label = { Text("+${durationLabel(m)}") })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = custom, onValueChange = { custom = it.filter(Char::isDigit).take(4) },
                        label = { Text("N분 후 종료") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { custom.toIntOrNull()?.takeIf { it > 0 }?.let { setAfter(it); custom = "" } }),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { custom.toIntOrNull()?.takeIf { it > 0 }?.let { setAfter(it); custom = "" } }) { Text("적용") }
                }
                if (limit > 0) {
                    TextButton(onClick = { RecordingService.setLimit(ctx, 0) }) { Text("자동 종료 끄기") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
    )
}
