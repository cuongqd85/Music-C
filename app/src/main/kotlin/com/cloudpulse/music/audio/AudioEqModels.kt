package com.cloudpulse.music.audio

import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.domain.model.SyncState
import java.util.Locale
import kotlin.math.roundToInt

enum class AudioDeviceCategory(val label: String) {
  SPEAKER("Loa ngoài"),
  HDMI_OPTICAL("HDMI / Optical / Loa TV"),
  WIRED("Tai nghe dây"),
  BLUETOOTH("Bluetooth"),
  USB("USB Audio / DAC"),
  OTHER("Thiết bị âm thanh")
}

data class AudioOutputDevice(
  val key: String,
  val displayName: String,
  val category: AudioDeviceCategory,
  val routeType: AudioRouteType = AudioRouteType.OTHER,
  val scopedKey: String = key,
  val capabilities: AudioRouteCapabilities = AudioRouteCapabilities()
)

data class EqState(
  val enabled: Boolean = false,
  val activePresetId: String = AudioEqDefaults.PRESET_FLAT_ID,
  val activePresetName: String = "Phẳng (Flat)",
  val preampDb: Float = 0f,
  val bassBoostDb: Float = 0f,
  val trebleDb: Float = 0f,
  val limiterEnabled: Boolean = true,
  val bandsDb: List<Float> = AudioEqDefaults.FLAT_BANDS,
  /** Non-empty when a Parametric EQ / AutoEq preset is active (up to 10 custom PK/LS/HS bands). */
  val peqBands: List<PeqBand> = emptyList(),
  val autoEqEnabled: Boolean = true,
  val activeDevice: AudioOutputDevice = AudioEqDefaults.DEFAULT_SPEAKER_DEVICE,
  val outputMode: AudioOutputMode = AudioOutputMode.AUTO_ADAPTIVE,
  val decoderMode: AudioDecoderMode = AudioDecoderMode.FFMPEG_PREFER,
  val resolvedPipeline: ResolvedAudioPipeline = AdaptiveAudioProfileResolver.resolvePipeline(
    device = AudioEqDefaults.DEFAULT_SPEAKER_DEVICE,
    mode = AudioOutputMode.AUTO_ADAPTIVE,
    eqEnabled = false,
    limiterEnabled = true
  ),
  val signalPath: AudioSignalPathInfo = AudioSignalPathInfo(),
  val engineLabel: String = "Tự động tối ưu • 64-bit Software DSP",
  val isDspAttached: Boolean = false,
  /** ReplayGain / Balance / Crossfeed settings (global, not per-route). */
  val audiophile: AudiophileDspSettings = AudiophileDspSettings(),
  /** ReplayGain decision applied to the currently decoded track. */
  val replayGain: ReplayGainDecision = ReplayGainDecision.DISABLED,
  /** Structured Source → Decoder → DSP → Output chain for the player badge/dialog. */
  val audioSignalPath: AudioSignalPath = AudioSignalPath.IDLE
)

/**
 * Pure-Kotlin 10-band Equalizer math, Bass/Treble shelf shaping, JSON serialization,
 * and studio-tuned system presets (unit-testable on JVM).
 */
object AudioEqDefaults {
  const val BAND_COUNT = 10
  const val MIN_BAND_DB = -12f
  const val MAX_BAND_DB = 12f
  const val MIN_BASS_DB = 0f
  const val MAX_BASS_DB = 12f
  const val MIN_TREBLE_DB = -6f
  const val MAX_TREBLE_DB = 12f
  const val MIN_EFFECTIVE_DB = -15f
  const val MAX_EFFECTIVE_DB = 15f

  const val PRESET_FLAT_ID = "sys_eq_flat"
  const val PRESET_CUSTOM_ID = "custom_unsaved"

  val BAND_LABELS: List<String> = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
  val BAND_CENTER_HZ: List<Int> = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
  val BAND_CUTOFF_HZ: FloatArray = floatArrayOf(
    44f, 88f, 177f, 355f, 710f, 1420f, 2840f, 5680f, 11360f, 20000f
  )

  private val BASS_SHELF_WEIGHTS = floatArrayOf(1.0f, 0.85f, 0.55f, 0.20f, 0f, 0f, 0f, 0f, 0f, 0f)
  private val TREBLE_SHELF_WEIGHTS = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0.25f, 0.60f, 0.90f, 1.0f)

  val FLAT_BANDS: List<Float> = List(BAND_COUNT) { 0f }

  val DEFAULT_SPEAKER_DEVICE = AudioOutputDevice(
    key = "speaker",
    displayName = "Loa ngoài điện thoại",
    category = AudioDeviceCategory.SPEAKER,
    routeType = AudioRouteType.PHONE_SPEAKER,
    scopedKey = "phone:speaker"
  )

  fun snapGainDb(rawDb: Float, minDb: Float = MIN_BAND_DB, maxDb: Float = MAX_BAND_DB): Float {
    if (rawDb.isNaN() || rawDb.isInfinite()) return 0f
    val clamped = rawDb.coerceIn(minDb, maxDb)
    return (clamped * 2f).roundToInt() / 2f
  }

  /**
   * Computes final per-band dB gains by blending manual 10-band EQ sliders with
   * smooth Bass Boost and Treble shelf curves, clamped to safe DSP bounds `[-15, +15]` dB.
   */
  fun computeEffectiveBandGains(
    bandsDb: List<Float>,
    bassBoostDb: Float,
    trebleDb: Float
  ): List<Float> {
    val safeBass = snapGainDb(bassBoostDb, MIN_BASS_DB, MAX_BASS_DB)
    val safeTreble = snapGainDb(trebleDb, MIN_TREBLE_DB, MAX_TREBLE_DB)
    return List(BAND_COUNT) { index ->
      val base = bandsDb.getOrElse(index) { 0f }
      val total = base + (safeBass * BASS_SHELF_WEIGHTS[index]) + (safeTreble * TREBLE_SHELF_WEIGHTS[index])
      total.coerceIn(MIN_EFFECTIVE_DB, MAX_EFFECTIVE_DB)
    }
  }

  fun encodeBandsJson(bandsDb: List<Float>): String {
    val normalized = List(BAND_COUNT) { idx -> snapGainDb(bandsDb.getOrElse(idx) { 0f }) }
    return normalized.joinToString(prefix = "[", postfix = "]") {
      String.format(Locale.US, "%.1f", it)
    }
  }

  fun decodeBandsJson(rawJson: String?): List<Float> {
    if (rawJson.isNullOrBlank()) return FLAT_BANDS
    val cleaned = rawJson.trim().removePrefix("[").removeSuffix("]")
    if (cleaned.isBlank()) return FLAT_BANDS
    val parsed = cleaned.split(',').mapNotNull { it.trim().toFloatOrNull() }
    return List(BAND_COUNT) { idx -> snapGainDb(parsed.getOrElse(idx) { 0f }) }
  }

  fun formatDb(db: Float): String {
    val snapped = snapGainDb(db, MIN_EFFECTIVE_DB, MAX_EFFECTIVE_DB)
    val sign = if (snapped > 0f) "+" else ""
    return String.format(Locale.US, "%s%.1f dB", sign, snapped)
  }

  fun buildDeviceKey(category: AudioDeviceCategory, productName: String?): String {
    val sanitizedName = productName
      ?.trim()
      ?.lowercase(Locale.US)
      ?.replace(Regex("""[^a-z0-9]+"""), "_")
      ?.trim('_')
      .orEmpty()
    return when (category) {
      AudioDeviceCategory.SPEAKER -> "speaker"
      AudioDeviceCategory.HDMI_OPTICAL -> if (sanitizedName.isNotBlank()) "hdmi:$sanitizedName" else "hdmi:tv_audio"
      AudioDeviceCategory.WIRED -> "wired_headset"
      AudioDeviceCategory.BLUETOOTH -> if (sanitizedName.isNotBlank()) "bt:$sanitizedName" else "bt:generic"
      AudioDeviceCategory.USB -> if (sanitizedName.isNotBlank()) "usb:$sanitizedName" else "usb:generic"
      AudioDeviceCategory.OTHER -> if (sanitizedName.isNotBlank()) "audio:$sanitizedName" else "audio:other"
    }
  }

  fun createSystemPresets(): List<EqPresetEntity> = listOf(
    EqPresetEntity(
      id = PRESET_FLAT_ID,
      name = "Phẳng (Flat)",
      isSystem = true,
      preampDb = 0f,
      bassBoostDb = 0f,
      trebleDb = 0f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
      syncState = SyncState.SYNCED.name
    ),
    EqPresetEntity(
      id = "sys_eq_bass_boost",
      name = "Bass Boost",
      isSystem = true,
      preampDb = -1.5f,
      bassBoostDb = 4.0f,
      trebleDb = 0.5f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(5.0f, 4.5f, 3.0f, 1.5f, 0f, 0f, 0.5f, 1.0f, 1.5f, 1.0f)),
      syncState = SyncState.SYNCED.name
    ),
    EqPresetEntity(
      id = "sys_eq_vocal",
      name = "Vocal / Acoustic",
      isSystem = true,
      preampDb = -0.5f,
      bassBoostDb = 0f,
      trebleDb = 1.5f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(-1.5f, -1.0f, 0f, 1.5f, 3.0f, 3.5f, 3.0f, 2.0f, 1.0f, 0.5f)),
      syncState = SyncState.SYNCED.name
    ),
    EqPresetEntity(
      id = "sys_eq_pop",
      name = "Pop / Dance",
      isSystem = true,
      preampDb = -1.0f,
      bassBoostDb = 2.0f,
      trebleDb = 1.5f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(2.5f, 3.0f, 1.5f, 0f, -1.0f, 0.5f, 2.0f, 3.0f, 2.5f, 1.5f)),
      syncState = SyncState.SYNCED.name
    ),
    EqPresetEntity(
      id = "sys_eq_rock",
      name = "Rock / Live",
      isSystem = true,
      preampDb = -1.5f,
      bassBoostDb = 2.0f,
      trebleDb = 2.0f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(4.0f, 3.0f, 1.5f, -0.5f, -1.5f, 0.5f, 2.5f, 3.5f, 4.0f, 3.0f)),
      syncState = SyncState.SYNCED.name
    ),
    EqPresetEntity(
      id = "sys_eq_jazz",
      name = "Jazz / Chill",
      isSystem = true,
      preampDb = -0.5f,
      bassBoostDb = 1.5f,
      trebleDb = 1.0f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(2.5f, 2.0f, 1.0f, 1.5f, -0.5f, -0.5f, 0.5f, 1.5f, 2.5f, 2.0f)),
      syncState = SyncState.SYNCED.name
    ),
    EqPresetEntity(
      id = "sys_eq_classical",
      name = "Cổ điển (Classical)",
      isSystem = true,
      preampDb = -1.0f,
      bassBoostDb = 0f,
      trebleDb = 2.0f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(3.0f, 2.5f, 1.5f, 0.5f, -0.5f, -0.5f, 0.5f, 2.0f, 3.0f, 3.5f)),
      syncState = SyncState.SYNCED.name
    ),
    EqPresetEntity(
      id = "sys_eq_lofi_night",
      name = "Đêm khuya / Lo-Fi",
      isSystem = true,
      preampDb = -1.0f,
      bassBoostDb = 2.5f,
      trebleDb = -2.0f,
      limiterEnabled = true,
      bandsDbJson = encodeBandsJson(listOf(2.5f, 2.0f, 1.5f, 0.5f, 0f, -0.5f, -1.0f, -2.0f, -3.0f, -3.5f)),
      syncState = SyncState.SYNCED.name
    )
  )
}
