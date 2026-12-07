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
    val defaultFolderName: String = "ScreenAudioRecorder",
    val showOverlay: Boolean = true,
    val countdownSec: Int = 3,
    val saveThumbnailFile: Boolean = false,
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
            defaultFolderName = p.getString("defaultFolderName", d.defaultFolderName) ?: d.defaultFolderName,
            showOverlay = p.getBoolean("showOverlay", d.showOverlay),
            countdownSec = p.getInt("countdownSec", d.countdownSec),
            saveThumbnailFile = p.getBoolean("saveThumbnailFile", d.saveThumbnailFile),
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
            .putString("defaultFolderName", s.defaultFolderName)
            .putBoolean("showOverlay", s.showOverlay)
            .putInt("countdownSec", s.countdownSec)
            .putBoolean("saveThumbnailFile", s.saveThumbnailFile)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default
}
