package com.example.screenaudiorecorder.data

import kotlinx.coroutines.flow.MutableStateFlow

sealed interface RecStatus {
    data object Idle : RecStatus
    data class Countdown(val mode: RecordMode, val remaining: Int) : RecStatus
    data class Recording(val mode: RecordMode, val paused: Boolean) : RecStatus
    data object Saving : RecStatus
    data class Saved(val name: String) : RecStatus
    data class Error(val message: String) : RecStatus
}

/** 진행 중인 녹화의 저장 정보 (녹화 중에도 변경 가능) */
data class RecordingInfo(
    val name: String = "",
    val tags: List<String> = emptyList(),
    val thumbPath: String? = null,
)

/** 서비스 ↔ UI 간 공유 상태 */
object RecorderState {
    val info = MutableStateFlow(RecordingInfo())
    val status = MutableStateFlow<RecStatus>(RecStatus.Idle)
    val elapsedMs = MutableStateFlow(0L)
    /** 자동 종료 시점(녹화 시간 기준, ms). 0 = 제한 없음. 녹화 중에도 변경 가능 */
    val limitMs = MutableStateFlow(0L)
    val isActive: Boolean
        get() = when (status.value) {
            is RecStatus.Countdown, is RecStatus.Recording, RecStatus.Saving -> true
            else -> false
        }
}
