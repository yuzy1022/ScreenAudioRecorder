package com.example.screenaudiorecorder.service

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.screenaudiorecorder.App
import com.example.screenaudiorecorder.MainActivity
import com.example.screenaudiorecorder.R
import com.example.screenaudiorecorder.data.AudioFileFormat
import com.example.screenaudiorecorder.data.RecStatus
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecorderSettings
import com.example.screenaudiorecorder.data.RecorderState
import com.example.screenaudiorecorder.data.RecordingEntry
import com.example.screenaudiorecorder.data.RecordingLibrary
import com.example.screenaudiorecorder.data.ScreenOffAction
import com.example.screenaudiorecorder.data.SettingsRepository
import com.example.screenaudiorecorder.recorder.AudioRecorderEngine
import com.example.screenaudiorecorder.recorder.Mp4MetadataWriter
import com.example.screenaudiorecorder.recorder.RecorderEngine
import com.example.screenaudiorecorder.recorder.ScreenRecorderEngine
import com.example.screenaudiorecorder.data.RecordingInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class RecordingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private var projection: MediaProjection? = null
    private var engine: RecorderEngine? = null
    private var overlay: RecordingOverlay? = null
    private lateinit var settings: RecorderSettings

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlaySettingJob: Job? = null

    private var mode = RecordMode.SCREEN
    // 녹화 중에도 변경 가능 (저장 스레드에서 읽으므로 volatile)
    @Volatile private var fileName = ""
    @Volatile private var tags: List<String> = emptyList()
    @Volatile private var thumbPath: String? = null
    private var countdownRemaining = 0
    private var tmpFile: File? = null

    private var startNs = 0L
    private var pausedAccumNs = 0L
    private var pauseStartNs = 0L
    private var paused = false
    private var recording = false
    private var stopping = false
    private var lastNotifiedSec = -1L

    private var wakeLock: PowerManager.WakeLock? = null
    private var screenReceiver: BroadcastReceiver? = null
    /** 화면 꺼짐으로 자동 일시정지된 상태 (사용자가 직접 일시정지한 경우와 구분) */
    private var autoPaused = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_PAUSE -> pause()
            ACTION_RESUME -> resume()
            ACTION_STOP -> stopRecording()
            ACTION_SET_LIMIT -> setLimit(intent.getLongExtra(EXTRA_LIMIT_MS, 0))
            ACTION_EXTEND -> extendLimit(intent.getLongExtra(EXTRA_LIMIT_MS, 10 * 60_000L))
            ACTION_UPDATE_INFO -> updateInfo(intent)
        }
        return START_NOT_STICKY
    }

    // ---------------------------------------------------------------- start

    private fun handleStart(intent: Intent) {
        if (recording || stopping || projection != null) return
        settings = SettingsRepository.get(this)
        mode = RecordMode.valueOf(intent.getStringExtra(EXTRA_MODE) ?: RecordMode.SCREEN.name)
        fileName = OutputSaver.sanitize(intent.getStringExtra(EXTRA_NAME) ?: defaultName(mode))
        tags = intent.getStringArrayListExtra(EXTRA_TAGS) ?: arrayListOf()
        thumbPath = intent.getStringExtra(EXTRA_THUMB_PATH)
        publishInfo()
        RecorderState.limitMs.value = intent.getIntExtra(EXTRA_MAX_MIN, 0).coerceAtLeast(0) * 60_000L

        // Android 14+: getMediaProjection 전에 mediaProjection 타입 포그라운드 서비스여야 함
        var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        try {
            startForeground(NOTIF_ID, buildNotification("녹화 준비 중…"), fgsType)
        } catch (e: Exception) {
            fail("포그라운드 서비스를 시작할 수 없습니다: ${e.message}")
            return
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT_DATA)
        if (data == null) { fail("화면 캡처 권한 정보가 없습니다."); return }

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = try { mpm.getMediaProjection(resultCode, data) } catch (e: Exception) { null }
        if (mp == null) { fail("화면 캡처를 시작할 수 없습니다."); return }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                handler.post { if (recording) stopRecording() }
            }
        }, handler)

        // 설정의 '플로팅 컨트롤 표시'를 녹화 중에도 즉시 반영
        overlaySettingJob = scope.launch {
            SettingsRepository.state.map { it.showOverlay }.distinctUntilChanged().collect { setOverlayVisible(it) }
        }
        countdown(settings.countdownSec)
    }

    private fun setOverlayVisible(visible: Boolean) {
        if (stopping) return
        if (!visible || !Settings.canDrawOverlays(this)) {
            overlay?.remove(); overlay = null
            return
        }
        if (overlay != null) return
        val o = RecordingOverlay(
            this,
            onTogglePause = { if (paused) resume() else pause() },
            onStop = { stopRecording() },
            onTimer = { openAppDialog(MainActivity.EXTRA_OPEN_TIMER) },
            onEdit = { openAppDialog(MainActivity.EXTRA_OPEN_INFO) },
        )
        o.show()
        if (recording) {
            o.setRecording()
            o.setPaused(paused)
            val ms = elapsedMs()
            o.setTime(formatElapsed(ms))
            val limit = RecorderState.limitMs.value
            o.setRemaining(if (limit > 0) formatElapsed((limit - ms).coerceAtLeast(0)) else null)
        } else if (countdownRemaining > 0) {
            o.showCountdown(countdownRemaining)
        }
        overlay = o
    }

    /** 플로팅 컨트롤 버튼 → 앱의 설정 창(자동 종료 타이머 / 파일 정보 편집) 열기 */
    private fun openAppDialog(extra: String) {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(extra, true)
                    .putExtra(MainActivity.EXTRA_FROM_OVERLAY, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }

    // ---------------------------------------------------------------- info

    private fun publishInfo() {
        RecorderState.info.value = RecordingInfo(fileName, tags, thumbPath)
    }

    /** 녹화 중 파일명 / 태그 / 썸네일 변경 */
    private fun updateInfo(intent: Intent) {
        if (stopping || (!recording && RecorderState.status.value !is RecStatus.Countdown)) {
            // 이미 저장 단계: 새로 고른 썸네일 임시 파일만 정리
            intent.getStringExtra(EXTRA_THUMB_PATH)?.takeIf { it != thumbPath }?.let { File(it).delete() }
            return
        }
        intent.getStringExtra(EXTRA_NAME)?.let { n ->
            fileName = OutputSaver.sanitize(n.ifBlank { defaultName(mode) })
        }
        intent.getStringArrayListExtra(EXTRA_TAGS)?.let { tags = it.toList() }
        if (intent.getBooleanExtra(EXTRA_THUMB_SET, false)) {
            val newPath = intent.getStringExtra(EXTRA_THUMB_PATH)
            if (newPath != thumbPath) {
                thumbPath?.let { File(it).delete() }
                thumbPath = newPath
            }
        }
        publishInfo()
        lastNotifiedSec = -1
        notifyProgress()
    }

    private fun countdown(remaining: Int) {
        if (stopping) return
        if (remaining <= 0) {
            countdownRemaining = 0
            overlay?.setRecording()
            beginRecording()
            return
        }
        countdownRemaining = remaining
        RecorderState.status.value = RecStatus.Countdown(mode, remaining)
        overlay?.showCountdown(remaining)
        handler.postDelayed({ countdown(remaining - 1) }, 1000)
    }

    private fun beginRecording() {
        val mp = projection ?: return
        val dir = File(cacheDir, "rec").apply { mkdirs() }
        val ext = if (mode == RecordMode.SCREEN) "mp4" else settings.audioFormat.ext
        val out = File(dir, "rec_${System.currentTimeMillis()}.$ext")
        tmpFile = out
        worker.execute {
            try {
                val e: RecorderEngine = if (mode == RecordMode.SCREEN) {
                    ScreenRecorderEngine(this, mp, settings, out)
                } else {
                    AudioRecorderEngine(mp, settings, out, { fileName }, { tagComment() })
                }
                e.start()
                engine = e
                handler.post {
                    recording = true
                    startNs = System.nanoTime()
                    pausedAccumNs = 0
                    paused = false
                    RecorderState.status.value = RecStatus.Recording(mode, false)
                    startScreenOffHandling()
                    e.warning?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
                    tick()
                }
            } catch (ex: Exception) {
                Log.e(TAG, "start failed", ex)
                handler.post { fail("녹화를 시작할 수 없습니다: ${ex.message}") }
            }
        }
    }

    // ---------------------------------------------------------------- screen off

    private fun startScreenOffHandling() {
        val action = settings.screenOffAction
        if (action == ScreenOffAction.CONTINUE) {
            // 화면이 꺼져도 CPU 가 잠들지 않도록 유지 (녹화가 끝나면 해제)
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenAudioRecorder:recording")
                .apply { setReferenceCounted(false); acquire(12 * 60 * 60 * 1000L) }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!recording || stopping) return
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> when (action) {
                        ScreenOffAction.PAUSE -> if (!paused) { pause(); autoPaused = true }
                        ScreenOffAction.STOP -> stopRecording()
                        ScreenOffAction.CONTINUE -> Unit
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        // 잠금 화면이 없으면 바로 재개, 있으면 잠금 해제(USER_PRESENT) 때 재개
                        if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) autoResume()
                    }
                    Intent.ACTION_USER_PRESENT -> autoResume()
                }
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = receiver
    }

    private fun autoResume() {
        if (autoPaused) {
            autoPaused = false
            resume()
        }
    }

    private fun stopScreenOffHandling() {
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        autoPaused = false
    }

    // ---------------------------------------------------------------- controls

    private fun elapsedMs(): Long {
        if (!recording) return 0
        val now = System.nanoTime()
        val pausedNow = if (paused) now - pauseStartNs else 0
        return (now - startNs - pausedAccumNs - pausedNow) / 1_000_000
    }

    private val tickRunnable = Runnable { tick() }

    private fun tick() {
        if (!recording) return
        val ms = elapsedMs()
        RecorderState.elapsedMs.value = ms
        val limit = RecorderState.limitMs.value
        if (limit > 0 && ms >= limit) {
            Toast.makeText(this, "설정한 최대 녹화 시간에 도달해 녹화를 종료합니다.", Toast.LENGTH_SHORT).show()
            stopRecording()
            return
        }
        overlay?.setTime(formatElapsed(ms))
        overlay?.setRemaining(if (limit > 0) formatElapsed(limit - ms) else null)
        val sec = ms / 1000
        if (sec != lastNotifiedSec) {
            lastNotifiedSec = sec
            notifyProgress()
        }
        handler.postDelayed(tickRunnable, 250)
    }

    /** 자동 종료 시점 변경 (녹화 시간 기준 ms, 0 = 끄기) */
    private fun setLimit(limitMs: Long) {
        if (!recording && RecorderState.status.value !is RecStatus.Countdown) return
        RecorderState.limitMs.value = limitMs.coerceAtLeast(0)
        lastNotifiedSec = -1
        if (recording) tick() else notifyProgress()
    }

    private fun extendLimit(byMs: Long) {
        val cur = RecorderState.limitMs.value
        setLimit(if (cur > 0) cur + byMs else elapsedMs() + byMs)
    }

    private fun pause() {
        if (!recording || paused) return
        engine?.pause()
        pauseStartNs = System.nanoTime()
        paused = true
        overlay?.setPaused(true)
        RecorderState.status.value = RecStatus.Recording(mode, true)
        notifyProgress()
    }

    private fun resume() {
        if (!recording || !paused) return
        autoPaused = false
        pausedAccumNs += System.nanoTime() - pauseStartNs
        paused = false
        engine?.resume()
        overlay?.setPaused(false)
        RecorderState.status.value = RecStatus.Recording(mode, false)
        notifyProgress()
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        overlaySettingJob?.cancel(); overlaySettingJob = null
        handler.removeCallbacksAndMessages(null)
        stopScreenOffHandling()
        overlay?.remove(); overlay = null
        val wasRecording = recording
        val durationMs = elapsedMs()
        recording = false
        if (!wasRecording) {
            // 카운트다운 중 취소
            cleanup()
            RecorderState.status.value = RecStatus.Idle
            finishService()
            return
        }
        RecorderState.status.value = RecStatus.Saving
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification("저장 중…", ongoing = true))
        worker.execute {
            val ok = runCatching { engine?.stop() ?: false }.getOrDefault(false)
            runCatching { projection?.stop() }
            projection = null
            try {
                if (!ok) error("녹화된 데이터가 없습니다.")
                val entry = finalizeRecording(durationMs)
                handler.post {
                    RecorderState.status.value = RecStatus.Saved(entry.name)
                    notifyDone(entry)
                    finishService()
                }
            } catch (ex: Exception) {
                Log.e(TAG, "save failed", ex)
                handler.post { fail("저장 실패: ${ex.message}") }
            } finally {
                cleanup()
            }
        }
    }

    // ---------------------------------------------------------------- save

    private fun tagComment(): String = tags.joinToString(" ") { "#$it" }

    private fun finalizeRecording(elapsed: Long): RecordingEntry {
        val src = tmpFile ?: error("임시 파일 없음")
        val thumbJpeg = loadThumbnail(src)
        val isMp4Container = mode == RecordMode.SCREEN || settings.audioFormat == AudioFileFormat.M4A
        if (isMp4Container) Mp4MetadataWriter.write(src, fileName, tagComment().ifEmpty { null }, thumbJpeg)

        val duration = runCatching {
            MediaMetadataRetriever().run {
                setDataSource(src.absolutePath)
                val d = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
                release(); d
            }
        }.getOrNull() ?: elapsed

        val (ext, mime) = if (mode == RecordMode.SCREEN) "mp4" to "video/mp4"
        else settings.audioFormat.ext to settings.audioFormat.mime
        val uri = OutputSaver.save(this, src, "$fileName.$ext", mime, mode, settings, fileName)

        if (settings.saveThumbnailFile && thumbJpeg != null) {
            runCatching { OutputSaver.saveSidecarImage(this, thumbJpeg, fileName, mode, settings) }
        }

        val id = UUID.randomUUID().toString()
        val libThumb = thumbJpeg?.let { bytes ->
            File(RecordingLibrary.thumbDir(this), "$id.jpg").also { it.writeBytes(scaleJpeg(bytes, 512) ?: bytes) }
        }
        val entry = RecordingEntry(
            id = id, mode = mode, name = fileName, uri = uri.toString(), mime = mime, tags = tags,
            thumbPath = libThumb?.absolutePath, durationMs = duration, sizeBytes = src.length(),
            createdAt = System.currentTimeMillis(),
        )
        RecordingLibrary.add(this, entry)
        return entry
    }

    /** 사용자가 지정한 썸네일, 없으면 (화면 녹화의 경우) 영상 1초 지점 프레임 */
    private fun loadThumbnail(src: File): ByteArray? {
        thumbPath?.let { p ->
            val f = File(p)
            if (f.exists()) return scaleJpeg(f.readBytes(), 1024)
        }
        if (mode != RecordMode.SCREEN) return null
        return runCatching {
            val r = MediaMetadataRetriever()
            r.setDataSource(src.absolutePath)
            val bmp = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: r.getFrameAtTime(0)
            r.release()
            bmp?.let { toJpeg(scaleBitmap(it, 1024)) }
        }.getOrNull()
    }

    private fun scaleJpeg(bytes: ByteArray, maxSide: Int): ByteArray? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return toJpeg(scaleBitmap(bmp, maxSide))
    }

    private fun scaleBitmap(bmp: Bitmap, maxSide: Int): Bitmap {
        val s = maxOf(bmp.width, bmp.height)
        if (s <= maxSide) return bmp
        val k = maxSide.toFloat() / s
        return Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
    }

    private fun toJpeg(bmp: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()

    private fun cleanup() {
        tmpFile?.delete(); tmpFile = null
        thumbPath?.let { File(it).delete() }
        runCatching { projection?.stop() }
        projection = null
        engine = null
    }

    private fun fail(message: String) {
        overlaySettingJob?.cancel(); overlaySettingJob = null
        handler.removeCallbacksAndMessages(null)
        stopScreenOffHandling()
        overlay?.remove(); overlay = null
        recording = false
        runCatching { engine?.stop() }
        cleanup()
        RecorderState.status.value = RecStatus.Error(message)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finishService()
    }

    private fun finishService() {
        stopping = false
        RecorderState.limitMs.value = 0
        RecorderState.elapsedMs.value = 0
        RecorderState.info.value = RecordingInfo()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        stopScreenOffHandling()
        overlay?.remove()
        worker.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- notifications

    private fun actionIntent(action: String, req: Int): PendingIntent =
        PendingIntent.getService(
            this, req, Intent(this, RecordingService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun buildNotification(text: String, ongoing: Boolean = true): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val title = when {
            !recording -> if (mode == RecordMode.SCREEN) "화면 녹화" else "오디오 녹음"
            paused -> "일시정지됨"
            mode == RecordMode.SCREEN -> "화면 녹화 중"
            else -> "오디오 녹음 중"
        }
        val b = NotificationCompat.Builder(this, App.CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_notif_record)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (recording) {
            if (paused) b.addAction(R.drawable.ic_play, "재개", actionIntent(ACTION_RESUME, 2))
            else b.addAction(R.drawable.ic_pause, "일시정지", actionIntent(ACTION_PAUSE, 1))
            b.addAction(R.drawable.ic_stop, "정지", actionIntent(ACTION_STOP, 3))
            if (RecorderState.limitMs.value > 0) {
                b.addAction(R.drawable.ic_timer, "+10분", actionIntent(ACTION_EXTEND, 4))
            }
        } else if (!stopping) {
            b.addAction(R.drawable.ic_stop, "취소", actionIntent(ACTION_STOP, 3))
        }
        return b.build()
    }

    private fun notifyProgress() {
        if (!recording) return
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification("$fileName · ${formatElapsed(elapsedMs())}" + remainingText()))
    }

    private fun remainingText(): String {
        val limit = RecorderState.limitMs.value
        return if (limit > 0) " · ${formatElapsed((limit - elapsedMs()).coerceAtLeast(0))} 후 자동 종료" else ""
    }

    private fun notifyDone(entry: RecordingEntry) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(entry.uri), entry.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, 10, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, App.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notif_record)
            .setContentTitle("저장 완료")
            .setContentText("${entry.name} · ${formatElapsed(entry.durationMs)}")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(DONE_NOTIF_ID, n)
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val NOTIF_ID = 1001
        private const val DONE_NOTIF_ID = 1002

        const val ACTION_START = "rec.START"
        const val ACTION_PAUSE = "rec.PAUSE"
        const val ACTION_RESUME = "rec.RESUME"
        const val ACTION_STOP = "rec.STOP"
        const val ACTION_SET_LIMIT = "rec.SET_LIMIT"
        const val ACTION_EXTEND = "rec.EXTEND"
        const val ACTION_UPDATE_INFO = "rec.UPDATE_INFO"
        private const val EXTRA_LIMIT_MS = "limitMs"
        private const val EXTRA_MAX_MIN = "maxMin"

        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_RESULT_DATA = "resultData"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_TAGS = "tags"
        private const val EXTRA_THUMB_PATH = "thumbPath"
        private const val EXTRA_THUMB_SET = "thumbSet"

        fun start(
            context: Context, resultCode: Int, data: Intent,
            mode: RecordMode, name: String, tags: List<String>, thumbPath: String?, maxDurationMin: Int,
        ) {
            val i = Intent(context, RecordingService::class.java).setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
                .putExtra(EXTRA_MODE, mode.name)
                .putExtra(EXTRA_NAME, name)
                .putStringArrayListExtra(EXTRA_TAGS, ArrayList(tags))
                .putExtra(EXTRA_THUMB_PATH, thumbPath)
                .putExtra(EXTRA_MAX_MIN, maxDurationMin)
            RecorderState.status.value = RecStatus.Countdown(mode, 0)
            ContextCompat.startForegroundService(context, i)
        }

        /** 녹화 중 자동 종료 시점 변경 (녹화 시간 기준 ms, 0 = 끄기) */
        fun setLimit(context: Context, limitMs: Long) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_SET_LIMIT).putExtra(EXTRA_LIMIT_MS, limitMs))
        }

        fun extend(context: Context, byMs: Long) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_EXTEND).putExtra(EXTRA_LIMIT_MS, byMs))
        }

        /**
         * 녹화 중 저장 정보 변경. null 인 항목은 그대로 둔다.
         * thumbChanged=true 면 thumbPath(null = 썸네일 제거)로 교체하고 이전 임시 파일은 서비스가 삭제한다.
         */
        fun updateInfo(context: Context, name: String?, tags: List<String>?, thumbChanged: Boolean, thumbPath: String?) {
            val i = Intent(context, RecordingService::class.java).setAction(ACTION_UPDATE_INFO)
            name?.let { i.putExtra(EXTRA_NAME, it) }
            tags?.let { i.putStringArrayListExtra(EXTRA_TAGS, ArrayList(it)) }
            if (thumbChanged) i.putExtra(EXTRA_THUMB_SET, true).putExtra(EXTRA_THUMB_PATH, thumbPath)
            context.startService(i)
        }

        fun send(context: Context, action: String) {
            context.startService(Intent(context, RecordingService::class.java).setAction(action))
        }

        fun defaultName(mode: RecordMode): String {
            val ts = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
            return (if (mode == RecordMode.SCREEN) "Screen_" else "Audio_") + ts
        }

        fun formatElapsed(ms: Long): String {
            val s = ms / 1000
            val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
        }
    }
}
