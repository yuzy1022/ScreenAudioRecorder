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
import android.media.projection.MediaProjectionManager
import com.example.screenaudiorecorder.data.AudioSource
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecordingLibrary
import com.example.screenaudiorecorder.data.SettingsRepository
import com.example.screenaudiorecorder.service.RecordingService
import com.example.screenaudiorecorder.ui.AppTheme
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
    private var showTimerDialog by mutableStateOf(false)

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
                MainScreen(onStartRecording = ::startFlow, onOpenTimer = { showTimerDialog = true })
                if (showTimerDialog) LiveTimerDialog(onDismiss = { showTimerDialog = false })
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
        if (intent?.getBooleanExtra(EXTRA_OPEN_TIMER, false) == true) {
            intent.removeExtra(EXTRA_OPEN_TIMER)
            showTimerDialog = true
        }
    }

    companion object {
        const val EXTRA_OPEN_TIMER = "openTimer"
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
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }
}
