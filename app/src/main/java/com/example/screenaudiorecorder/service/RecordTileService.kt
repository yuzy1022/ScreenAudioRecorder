package com.example.screenaudiorecorder.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.screenaudiorecorder.MainActivity
import com.example.screenaudiorecorder.data.RecStatus
import com.example.screenaudiorecorder.data.RecorderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 상단바(빠른 설정) 타일.
 * 대기 중: 누르면 화면 녹화 / 오디오 녹음 중 선택 후 시작 (화면 캡처 동의 창은 시스템이 띄우므로 앱을 거쳐 요청)
 * 녹화 중: 누르면 녹화 정지
 */
class RecordTileService : TileService() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private var job: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        job?.cancel()
        job = scope.launch {
            combine(RecorderState.status, RecorderState.elapsedMs) { s, e -> s to e }
                .collect { (s, e) -> render(s, e) }
        }
    }

    override fun onStopListening() {
        job?.cancel(); job = null
        super.onStopListening()
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        when (RecorderState.status.value) {
            is RecStatus.Recording, is RecStatus.Countdown -> RecordingService.send(this, RecordingService.ACTION_STOP)
            RecStatus.Saving -> Unit
            else -> {
                val intent = Intent(this, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_QUICK_RECORD)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (isLocked) unlockAndRun { openApp(intent) } else openApp(intent)
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp(intent: Intent) {
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun render(s: RecStatus, elapsed: Long) {
        val tile = qsTile ?: return
        when (s) {
            is RecStatus.Recording -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "녹화 정지"
                setSubtitle(tile, (if (s.paused) "일시정지 " else "") + RecordingService.formatElapsed(elapsed))
            }
            is RecStatus.Countdown -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "녹화 정지"
                setSubtitle(tile, "준비 중")
            }
            RecStatus.Saving -> {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.label = "녹화"
                setSubtitle(tile, "저장 중…")
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = "녹화"
                setSubtitle(tile, null)
            }
        }
        tile.updateTile()
    }

    private fun setSubtitle(tile: Tile, text: String?) {
        tile.subtitle = text
    }

    companion object {
        /** 타일이 보이지 않을 때도 다음에 열릴 때 상태가 맞도록 갱신 요청 */
        fun requestUpdate(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, RecordTileService::class.java)) }
        }
    }
}
