package com.example.screenaudiorecorder.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class RecordMode { SCREEN, AUDIO }

enum class AudioSource(val label: String) {
    NONE("소리 없음"),
    SYSTEM("시스템 오디오"),
    MIC("마이크"),
    SYSTEM_AND_MIC("시스템 오디오 + 마이크");

    val usesSystem get() = this == SYSTEM || this == SYSTEM_AND_MIC
    val usesMic get() = this == MIC || this == SYSTEM_AND_MIC
}

enum class AudioFileFormat(val label: String, val ext: String, val mime: String) {
    M4A("AAC (.m4a)", "m4a", "audio/mp4"),
    WAV("WAV 무손실 (.wav)", "wav", "audio/x-wav"),
}

enum class ScreenOffAction(val label: String) {
    CONTINUE("계속 녹화"),
    PAUSE("일시정지 (화면 잠금 해제 시 재개)"),
    STOP("녹화 정지 후 저장"),
}

data class RecorderSettings(
    /** 짧은 변 기준 해상도(px). 0 = 기기 원본 해상도 */
    val resolution: Int = 1080,
    val fps: Int = 30,
    val videoBitrateKbps: Int = 8000,
    val screenAudioSource: AudioSource = AudioSource.SYSTEM,
    val audioOnlySource: AudioSource = AudioSource.SYSTEM,
    val audioBitrateKbps: Int = 192,
    val sampleRate: Int = 48000,
    val stereo: Boolean = true,
    val audioFormat: AudioFileFormat = AudioFileFormat.M4A,
    /** null 이면 기본 위치(Movies/<폴더명>) */
    val videoFolderUri: String? = null,
    /** null 이면 기본 위치(Music/<폴더명>) */
    val audioFolderUri: String? = null,
    /** 기본 위치(Movies/, Music/) 아래 하위 폴더 이름. 빈 값이면 하위 폴더 없이 바로 저장 */
    val subFolderName: String = "",
    val showOverlay: Boolean = true,
    val countdownSec: Int = 3,
    val saveThumbnailFile: Boolean = false,
    /** 썸네일 별도 저장 폴더. null 이면 녹화 파일과 같은 폴더(기본 위치일 때는 Pictures/) */
    val thumbnailFolderUri: String? = null,
    /** 녹화 중 화면이 꺼졌을 때 동작 */
    val screenOffAction: ScreenOffAction = ScreenOffAction.CONTINUE,
    /** 기본 최대 녹화 시간(분). 0 = 제한 없음. 녹화 시간이 이 값에 도달하면 자동 종료 */
    val maxDurationMin: Int = 0,
)

/** SharedPreferences 기반 설정 저장소 */
object SettingsRepository {
    private const val PREFS = "settings"
    private val _state = MutableStateFlow(RecorderSettings())
    val state: StateFlow<RecorderSettings> get() = _state
    private var loaded = false

    fun get(context: Context): RecorderSettings {
        if (!loaded) load(context)
        return _state.value
    }

    fun load(context: Context) {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = RecorderSettings()
        _state.value = RecorderSettings(
            resolution = p.getInt("resolution", d.resolution),
            fps = p.getInt("fps", d.fps),
            videoBitrateKbps = p.getInt("videoBitrateKbps", d.videoBitrateKbps),
            screenAudioSource = enumOr(p.getString("screenAudioSource", null), d.screenAudioSource),
            audioOnlySource = enumOr(p.getString("audioOnlySource", null), d.audioOnlySource),
            audioBitrateKbps = p.getInt("audioBitrateKbps", d.audioBitrateKbps),
            sampleRate = p.getInt("sampleRate", d.sampleRate),
            stereo = p.getBoolean("stereo", d.stereo),
            audioFormat = enumOr(p.getString("audioFormat", null), d.audioFormat),
            videoFolderUri = p.getString("videoFolderUri", null),
            audioFolderUri = p.getString("audioFolderUri", null),
            subFolderName = p.getString("subFolderName", d.subFolderName) ?: d.subFolderName,
            showOverlay = p.getBoolean("showOverlay", d.showOverlay),
            countdownSec = p.getInt("countdownSec", d.countdownSec),
            saveThumbnailFile = p.getBoolean("saveThumbnailFile", d.saveThumbnailFile),
            thumbnailFolderUri = p.getString("thumbnailFolderUri", null),
            screenOffAction = enumOr(p.getString("screenOffAction", null), d.screenOffAction),
            maxDurationMin = p.getInt("maxDurationMin", d.maxDurationMin),
        )
        loaded = true
    }

    fun update(context: Context, transform: (RecorderSettings) -> RecorderSettings) {
        val s = transform(get(context))
        _state.value = s
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("resolution", s.resolution)
            .putInt("fps", s.fps)
            .putInt("videoBitrateKbps", s.videoBitrateKbps)
            .putString("screenAudioSource", s.screenAudioSource.name)
            .putString("audioOnlySource", s.audioOnlySource.name)
            .putInt("audioBitrateKbps", s.audioBitrateKbps)
            .putInt("sampleRate", s.sampleRate)
            .putBoolean("stereo", s.stereo)
            .putString("audioFormat", s.audioFormat.name)
            .putString("videoFolderUri", s.videoFolderUri)
            .putString("audioFolderUri", s.audioFolderUri)
            .putString("subFolderName", s.subFolderName)
            .remove("defaultFolderName")
            .putBoolean("showOverlay", s.showOverlay)
            .putInt("countdownSec", s.countdownSec)
            .putBoolean("saveThumbnailFile", s.saveThumbnailFile)
            .putString("thumbnailFolderUri", s.thumbnailFolderUri)
            .putString("screenOffAction", s.screenOffAction.name)
            .putInt("maxDurationMin", s.maxDurationMin)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default
}
