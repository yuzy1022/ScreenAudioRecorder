package com.example.screenaudiorecorder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import com.example.screenaudiorecorder.data.AudioSource
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecorderState
import com.example.screenaudiorecorder.data.RecordingLibrary
import com.example.screenaudiorecorder.data.SettingsRepository
import com.example.screenaudiorecorder.service.RecordingService
import com.example.screenaudiorecorder.ui.AppTheme
import com.example.screenaudiorecorder.ui.QuickModeDialog
import com.example.screenaudiorecorder.ui.LiveInfoDialog
import com.example.screenaudiorecorder.ui.LiveTimerDialog
import com.example.screenaudiorecorder.ui.MainScreen

/** 녹화 시작 전에 사용자가 지정한 정보 */
data class RecordingRequest(
    val mode: RecordMode,
    val fileName: String,
    val tags: List<String>,
    val thumbPath: String?,
    val maxDurationMin: Int,
)

class MainActivity : ComponentActivity() {

    private var pending: RecordingRequest? = null
    private var showOverlayDialog by mutableStateOf(false)
    /** 빠른 설정 타일에서 열렸을 때 화면/오디오 선택 창 */
    private var showQuickModeDialog by mutableStateOf(false)
    private var showTimerDialog by mutableStateOf(false)
    private var showInfoDialog by mutableStateOf(false)
    /** 플로팅 컨트롤에서 연 창이면 닫을 때 녹화 중이던 화면으로 돌아감 */
    private var openedFromOverlay = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ -> afterPermissions() }

    private val overlayLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { requestProjection() }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val req = pending
            pending = null
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null && req != null) {
                RecordingService.start(this, result.resultCode, data, req.mode, req.fileName, req.tags, req.thumbPath, req.maxDurationMin)
                if (SettingsRepository.get(this).showOverlay && Settings.canDrawOverlays(this)) {
                    moveTaskToBack(true) // 녹화할 화면으로 돌아가기
                }
            } else {
                Toast.makeText(this, "화면 캡처 권한이 거부되었습니다.", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SettingsRepository.load(this)
        RecordingLibrary.load(this)
        handleIntent(intent)
        setContent {
            AppTheme {
                MainScreen(
                    onStartRecording = ::startFlow,
                    onOpenTimer = { openedFromOverlay = false; showTimerDialog = true },
                    onOpenInfo = { openedFromOverlay = false; showInfoDialog = true },
                )
                if (showTimerDialog) LiveTimerDialog(onDismiss = { showTimerDialog = false; returnToRecordingIfNeeded() })
                if (showInfoDialog) LiveInfoDialog(onDismiss = { showInfoDialog = false; returnToRecordingIfNeeded() })
                if (showQuickModeDialog) {
                    QuickModeDialog(
                        onSelect = { mode ->
                            showQuickModeDialog = false
                            startQuickRecording(mode)
                        },
                        onDismiss = {
                            showQuickModeDialog = false
                            moveTaskToBack(true) // 타일로 열었으니 취소하면 원래 화면으로
                        },
                    )
                }
                if (showOverlayDialog) {
                    AlertDialog(
                        onDismissRequest = { showOverlayDialog = false; requestProjection() },
                        title = { Text("다른 앱 위에 표시 권한") },
                        text = { Text("녹화 중 화면 위에 녹화 시간과 일시정지/정지 버튼을 띄우려면 권한이 필요합니다.\n권한 없이도 알림창에서 제어할 수 있습니다.") },
                        confirmButton = {
                            TextButton(onClick = {
                                showOverlayDialog = false
                                overlayLauncher.launch(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                                )
                            }) { Text("권한 설정") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showOverlayDialog = false; requestProjection() }) { Text("건너뛰기") }
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.action == ACTION_QUICK_RECORD) {
            intent.action = null
            // 상단바 타일: 화면 녹화 / 오디오 녹음 중 선택 후 기본 파일명으로 바로 시작
            if (!RecorderState.isActive) showQuickModeDialog = true
        }
        val fromOverlay = intent.getBooleanExtra(EXTRA_FROM_OVERLAY, false)
        intent.removeExtra(EXTRA_FROM_OVERLAY)
        if (intent.getBooleanExtra(EXTRA_OPEN_TIMER, false)) {
            intent.removeExtra(EXTRA_OPEN_TIMER)
            openedFromOverlay = fromOverlay
            showTimerDialog = true
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_INFO, false)) {
            intent.removeExtra(EXTRA_OPEN_INFO)
            openedFromOverlay = fromOverlay
            showInfoDialog = true
        }
    }

    private fun returnToRecordingIfNeeded() {
        if (openedFromOverlay && !showTimerDialog && !showInfoDialog) {
            openedFromOverlay = false
            moveTaskToBack(true)
        }
    }

    companion object {
        const val ACTION_QUICK_RECORD = "com.example.screenaudiorecorder.QUICK_RECORD"
        const val EXTRA_OPEN_TIMER = "openTimer"
        const val EXTRA_OPEN_INFO = "openInfo"
        const val EXTRA_FROM_OVERLAY = "fromOverlay"
    }

    private fun startQuickRecording(mode: RecordMode) {
        if (RecorderState.isActive) return
        startFlow(
            RecordingRequest(
                mode = mode,
                fileName = RecordingService.defaultName(mode),
                tags = emptyList(),
                thumbPath = null,
                maxDurationMin = SettingsRepository.get(this).maxDurationMin,
            )
        )
    }

    /** 1) 권한 → 2) 오버레이 → 3) 화면 캡처 동의 → 4) 서비스 시작 */
    private fun startFlow(req: RecordingRequest) {
        pending = req
        val settings = SettingsRepository.get(this)
        val source = if (req.mode == RecordMode.SCREEN) settings.screenAudioSource else settings.audioOnlySource
        val perms = buildList {
            if (source != AudioSource.NONE) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (perms.isEmpty()) afterPermissions() else permissionLauncher.launch(perms.toTypedArray())
    }

    private fun afterPermissions() {
        val req = pending ?: return
        val settings = SettingsRepository.get(this)
        val audioGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (req.mode == RecordMode.AUDIO && !audioGranted) {
            Toast.makeText(this, "오디오 녹음에는 마이크(오디오 녹음) 권한이 필요합니다.", Toast.LENGTH_LONG).show()
            pending = null
            return
        }
        if (settings.showOverlay && !Settings.canDrawOverlays(this)) {
            showOverlayDialog = true
        } else {
            requestProjection()
        }
    }

    private fun requestProjection() {
        if (pending == null) return
        val mpm = getSystemService(MediaProjectionManager::class.java)
        // Android 14+: 기본 디스플레이(전체 화면) 공유로 요청 → '앱 하나 공유' 대신 전체 화면이 선택됨
        val intent = if (Build.VERSION.SDK_INT >= 34)
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else mpm.createScreenCaptureIntent()
        projectionLauncher.launch(intent)
    }
}
