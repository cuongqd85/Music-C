package com.cloudpulse.music.audio

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

enum class AudioOutputMode(
  val dbValue: String,
  val label: String,
  val shortLabel: String,
  val description: String
) {
  AUTO_ADAPTIVE(
    dbValue = "auto",
    label = "Tự động tối ưu theo ngõ ra",
    shortLabel = "Tự động (Khuyên dùng)",
    description = "Tự đọc năng lực HAL cổng phát để chọn PCM 16-bit+TPDF hoặc Float32 và ngưỡng Limiter tối ưu."
  ),
  PURE_DIRECT_INT16(
    dbValue = "pure_int16",
    label = "Pure Direct PCM 16-bit (+TPDF)",
    shortLabel = "Pure Direct 16-bit",
    description = "Xuất PCM 16-bit sạch kèm TPDF Dither, bỏ qua toàn bộ hiệu ứng hệ thống (chuẩn HDMI ARC / Optical)."
  ),
  HIRES_FLOAT32(
    dbValue = "hires_float32",
    label = "Hi-Res 32-bit Float PCM",
    shortLabel = "Hi-Res Float 32-bit",
    description = "Giữ nguyên độ phân giải 32-bit Float (tối ưu cho USB DAC rời và HAL 24/32-bit)."
  ),
  SOFTWARE_DSP_64(
    dbValue = "software_dsp64",
    label = "Hi-Fi 64-bit Software DSP",
    shortLabel = "64-bit DSP",
    description = "Luôn kích hoạt bộ lọc 64-bit Biquad EQ + Preamp + True-Peak Limiter trong Media3 trên mọi cổng."
  );

  companion object {
    fun fromDb(raw: String?): AudioOutputMode =
      entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: AUTO_ADAPTIVE
  }
}

enum class AudioDecoderMode(
  val dbValue: String,
  val label: String
) {
  FFMPEG_PREFER("ffmpeg_prefer", "Ưu tiên FFmpeg Hi-Res (Khuyên dùng)"),
  SYSTEM_DEFAULT("system_default", "MediaCodec hệ thống");

  companion object {
    fun fromDb(raw: String?): AudioDecoderMode =
      entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: FFMPEG_PREFER
  }
}

enum class AudioRouteType(
  val dbValue: String,
  val label: String,
  val isPortableAcrossDevices: Boolean
) {
  HDMI_ARC_EARC("hdmi_arc", "HDMI ARC / eARC", isPortableAcrossDevices = false),
  OPTICAL_SPDIF("optical", "Optical / SPDIF", isPortableAcrossDevices = false),
  USB_DAC("usb_dac", "USB DAC / Audio", isPortableAcrossDevices = true),
  BLUETOOTH("bluetooth", "Bluetooth Audio", isPortableAcrossDevices = true),
  WIRED_ANALOG("wired_analog", "3.5mm / AUX Analog", isPortableAcrossDevices = false),
  TV_SPEAKER("tv_speaker", "Loa tích hợp TV", isPortableAcrossDevices = false),
  PHONE_SPEAKER("phone_speaker", "Loa ngoài điện thoại", isPortableAcrossDevices = false),
  OTHER("other", "Thiết bị âm thanh", isPortableAcrossDevices = false);

  companion object {
    fun fromDb(raw: String?): AudioRouteType =
      entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: OTHER
  }
}

data class AudioRouteCapabilities(
  val supportsPcmFloat: Boolean = false,
  val supportsPcm24Or32Bit: Boolean = false,
  val supportedSampleRates: List<Int> = emptyList(),
  val maxChannelCount: Int = 2,
  val isFromActualRouting: Boolean = false
) {
  val supportsHighBitDepth: Boolean
    get() = supportsPcmFloat || supportsPcm24Or32Bit

  fun formatSummary(): String {
    val depth = when {
      supportsPcmFloat -> "32-bit Float"
      supportsPcm24Or32Bit -> "24/32-bit PCM"
      else -> "16-bit PCM"
    }
    val maxRate = supportedSampleRates.maxOrNull()
    val ratePart = if (maxRate != null && maxRate > 0) {
      if (maxRate % 1000 == 0) "${maxRate / 1000} kHz"
      else String.format(Locale.US, "%.1f kHz", maxRate / 1000.0)
    } else {
      "48 kHz"
    }
    return "$depth • tối đa $ratePart"
  }
}

@Serializable
data class AudioRouteProfile(
  val routeKey: String,
  val outputModeDb: String = AudioOutputMode.AUTO_ADAPTIVE.dbValue,
  val eqEnabled: Boolean = false,
  val activePresetId: String = AudioEqDefaults.PRESET_FLAT_ID,
  val activePresetName: String = "Phẳng (Flat)",
  val preampDb: Float = 0f,
  val bassBoostDb: Float = 0f,
  val trebleDb: Float = 0f,
  val limiterEnabled: Boolean = true,
  val bandsDb: List<Float> = AudioEqDefaults.FLAT_BANDS,
  val peqBands: List<PeqBand> = emptyList(),
  val updatedAtEpochMs: Long = 0L
) {
  val outputMode: AudioOutputMode
    get() = AudioOutputMode.fromDb(outputModeDb)
}

data class ResolvedAudioPipeline(
  val effectiveFloatOutput: Boolean,
  val enableTpdfDither: Boolean,
  val enableSoftwareDsp: Boolean,
  val limiterCeilingDb: Float,
  val strategySummary: String,
  val outputFormatLabel: String,
  val advisoryNote: String? = null
)

data class AudioSignalPathInfo(
  val sourceSpec: String = "Chưa phát",
  val decoderLabel: String = "FFmpeg Hi-Res",
  val dspStageLabel: String = "Bypass thuần (0 CPU)",
  val outputPcmLabel: String = "PCM 16-bit",
  val routeLabel: String = "Tự động",
  val halCapabilityLabel: String = "",
  val advisoryNote: String? = null
) {
  fun compactLine(): String = "$sourceSpec → $decoderLabel → $dspStageLabel → $outputPcmLabel ($routeLabel)"
}

/**
 * Pure-Kotlin adaptive route optimizer & profile serializer (100% JVM unit-testable).
 */
object AdaptiveAudioProfileResolver {

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  /**
   * Builds a device-scoped route key so fixed outputs (`tv:hdmi_arc`, `tv:speaker`, `phone:speaker`)
   * never collide across devices during Cloud Sync, while portable gear (`bt:*`, `usb:*`) travels
   * seamlessly between Phone and TV.
   */
  fun buildScopedRouteKey(
    routeType: AudioRouteType,
    productName: String?,
    isTvDevice: Boolean
  ): String {
    val sanitized = productName
      ?.trim()
      ?.lowercase(Locale.US)
      ?.replace(Regex("""[^a-z0-9]+"""), "_")
      ?.trim('_')
      .orEmpty()
    val hostPrefix = if (isTvDevice) "tv" else "phone"
    return when (routeType) {
      AudioRouteType.BLUETOOTH -> if (sanitized.isNotBlank()) "bt:$sanitized" else "bt:generic"
      AudioRouteType.USB_DAC -> if (sanitized.isNotBlank()) "usb:$sanitized" else "usb:generic"
      AudioRouteType.HDMI_ARC_EARC -> "$hostPrefix:hdmi_arc"
      AudioRouteType.OPTICAL_SPDIF -> "$hostPrefix:optical"
      AudioRouteType.WIRED_ANALOG -> "$hostPrefix:wired_analog"
      AudioRouteType.TV_SPEAKER -> "tv:speaker"
      AudioRouteType.PHONE_SPEAKER -> "phone:speaker"
      AudioRouteType.OTHER -> if (sanitized.isNotBlank()) "$hostPrefix:other_$sanitized" else "$hostPrefix:other"
    }
  }

  /**
   * Determines whether a synced remote route key should be accepted on the current host.
   * - Portable gear (`bt:*`, `usb:*`) syncs everywhere.
   * - Fixed TV outputs (`tv:*`) only apply on TV; fixed Phone outputs (`phone:*`) only apply on Phone.
   */
  fun isKeyApplicableToHost(routeKey: String, isTvDevice: Boolean): Boolean {
    if (routeKey.startsWith("bt:") || routeKey.startsWith("usb:")) return true
    if (routeKey.startsWith("tv:")) return isTvDevice
    if (routeKey.startsWith("phone:")) return !isTvDevice
    return false
  }

  fun recommendedLimiterCeilingDb(routeType: AudioRouteType): Float = when (routeType) {
    AudioRouteType.BLUETOOTH -> -1.0f // Prevent inter-sample clipping in SBC/AAC/LDAC encoders
    AudioRouteType.USB_DAC -> -0.3f // Maximum dynamic headroom for external DAC
    AudioRouteType.HDMI_ARC_EARC,
    AudioRouteType.OPTICAL_SPDIF,
    AudioRouteType.WIRED_ANALOG -> -0.5f
    AudioRouteType.TV_SPEAKER,
    AudioRouteType.PHONE_SPEAKER,
    AudioRouteType.OTHER -> -0.8f
  }

  /**
   * Resolves the exact optimal audio pipeline for the active output route, hardware HAL capability,
   * and user-selected mode.
   */
  fun resolvePipeline(
    device: AudioOutputDevice,
    mode: AudioOutputMode,
    eqEnabled: Boolean,
    limiterEnabled: Boolean
  ): ResolvedAudioPipeline {
    val routeType = device.routeType
    val caps = device.capabilities
    val ceilingDb = recommendedLimiterCeilingDb(routeType)

    val useFloat = when (mode) {
      AudioOutputMode.PURE_DIRECT_INT16 -> false
      AudioOutputMode.HIRES_FLOAT32 -> true
      AudioOutputMode.SOFTWARE_DSP_64 -> when (routeType) {
        AudioRouteType.HDMI_ARC_EARC,
        AudioRouteType.OPTICAL_SPDIF,
        AudioRouteType.TV_SPEAKER -> caps.supportsHighBitDepth
        AudioRouteType.USB_DAC,
        AudioRouteType.BLUETOOTH,
        AudioRouteType.WIRED_ANALOG,
        AudioRouteType.PHONE_SPEAKER,
        AudioRouteType.OTHER -> true
      }
      AudioOutputMode.AUTO_ADAPTIVE -> when (routeType) {
        AudioRouteType.HDMI_ARC_EARC,
        AudioRouteType.OPTICAL_SPDIF -> caps.supportsHighBitDepth
        AudioRouteType.TV_SPEAKER -> false
        AudioRouteType.USB_DAC -> true
        AudioRouteType.BLUETOOTH -> true
        AudioRouteType.WIRED_ANALOG -> caps.supportsHighBitDepth || device.scopedKey.startsWith("phone:")
        AudioRouteType.PHONE_SPEAKER,
        AudioRouteType.OTHER -> true
      }
    }

    val isPureBypassMode = mode == AudioOutputMode.PURE_DIRECT_INT16 || mode == AudioOutputMode.HIRES_FLOAT32
    val effectiveEqOrDsp = when (mode) {
      AudioOutputMode.SOFTWARE_DSP_64 -> true
      AudioOutputMode.PURE_DIRECT_INT16,
      AudioOutputMode.HIRES_FLOAT32 -> eqEnabled
      AudioOutputMode.AUTO_ADAPTIVE -> eqEnabled || (limiterEnabled && (routeType == AudioRouteType.BLUETOOTH || routeType == AudioRouteType.TV_SPEAKER || routeType == AudioRouteType.PHONE_SPEAKER))
    }
    val enableTpdf = !useFloat && (effectiveEqOrDsp || mode == AudioOutputMode.PURE_DIRECT_INT16 || mode == AudioOutputMode.AUTO_ADAPTIVE)

    val outputFormatLabel = if (useFloat) {
      "PCM 32-bit Float"
    } else if (enableTpdf) {
      "PCM 16-bit (+TPDF Dither)"
    } else {
      "PCM 16-bit"
    }

    val strategySummary = when (routeType) {
      AudioRouteType.HDMI_ARC_EARC -> if (useFloat) {
        "HDMI eARC/ARC Hi-Res • ${if (eqEnabled) "64-bit DSP" else "Pure Direct"}"
      } else {
        "Khớp chuẩn HDMI ARC 16-bit (+TPDF) • ${if (eqEnabled) "64-bit DSP" else "Pure Direct"}"
      }
      AudioRouteType.OPTICAL_SPDIF -> "Khớp chuẩn Optical/SPDIF • ${if (eqEnabled) "64-bit DSP" else "Pure Direct"}"
      AudioRouteType.USB_DAC -> "USB DAC Hi-Res 32-bit Float • ${if (eqEnabled) "64-bit DSP" else "Bit-Transparent"}"
      AudioRouteType.BLUETOOTH -> "Bluetooth chống vỡ codec (Limiter ${String.format(Locale.US, "%.1f", ceilingDb)} dBTP)"
      AudioRouteType.WIRED_ANALOG -> "Cổng Analog/3.5mm sạch nền • ${if (eqEnabled) "64-bit DSP" else "Pure Direct"}"
      AudioRouteType.TV_SPEAKER -> "Tối ưu loa tích hợp TV (Limiter ${String.format(Locale.US, "%.1f", ceilingDb)} dBTP)"
      AudioRouteType.PHONE_SPEAKER -> "Tối ưu loa ngoài ĐT (Limiter ${String.format(Locale.US, "%.1f", ceilingDb)} dBTP)"
      AudioRouteType.OTHER -> "Tối ưu tự động • $outputFormatLabel"
    }

    val advisory = when {
      routeType == AudioRouteType.HDMI_ARC_EARC && !caps.supportsHighBitDepth ->
        "Mẹo TV: đặt Digital Audio Out = Pass Through/PCM & tắt Dolby/Virtual:X trên TV để âm thanh sạch nhất."
      routeType == AudioRouteType.OPTICAL_SPDIF ->
        "Cổng Optical dùng 64-bit Software DSP trực tiếp — EQ luôn có tác dụng, không bị ROM TV bỏ qua."
      routeType == AudioRouteType.BLUETOOTH ->
        "Đã tự bật giới hạn True-Peak -1.0 dBTP giúp chống méo tiếng khi truyền nén Bluetooth."
      isPureBypassMode && !eqEnabled ->
        "Đang chạy chế độ thuần không hiệu ứng (Zero-DSP Bypass)."
      else -> null
    }

    return ResolvedAudioPipeline(
      effectiveFloatOutput = useFloat,
      enableTpdfDither = enableTpdf,
      enableSoftwareDsp = effectiveEqOrDsp,
      limiterCeilingDb = ceilingDb,
      strategySummary = strategySummary,
      outputFormatLabel = outputFormatLabel,
      advisoryNote = advisory
    )
  }

  fun defaultProfileForRoute(device: AudioOutputDevice): AudioRouteProfile {
    return AudioRouteProfile(
      routeKey = device.scopedKey,
      outputModeDb = AudioOutputMode.AUTO_ADAPTIVE.dbValue,
      eqEnabled = false,
      activePresetId = AudioEqDefaults.PRESET_FLAT_ID,
      activePresetName = "Phẳng (Flat)",
      preampDb = 0f,
      bassBoostDb = 0f,
      trebleDb = 0f,
      limiterEnabled = true,
      bandsDb = AudioEqDefaults.FLAT_BANDS,
      updatedAtEpochMs = 0L
    )
  }

  fun encodeRouteProfilesJson(profiles: Map<String, AudioRouteProfile>): String {
    if (profiles.isEmpty()) return "{}"
    return runCatching { json.encodeToString(profiles) }.getOrDefault("{}")
  }

  fun decodeRouteProfilesJson(raw: String?): Map<String, AudioRouteProfile> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
      json.decodeFromString<Map<String, AudioRouteProfile>>(raw)
    }.getOrDefault(emptyMap())
  }

  /**
   * Merges local and remote route profiles respecting host scope (`tv:*` vs `phone:*`) and
   * timestamp recency, while always syncing portable gear (`bt:*`, `usb:*`).
   */
  fun mergeRouteProfiles(
    local: Map<String, AudioRouteProfile>,
    remote: Map<String, AudioRouteProfile>,
    isTvDevice: Boolean
  ): Map<String, AudioRouteProfile> {
    val merged = local.toMutableMap()
    for ((key, remoteProfile) in remote) {
      val localProfile = merged[key]
      if (localProfile == null) {
        // Keep remote profiles stored even for the other host so we don't drop them on next push!
        merged[key] = remoteProfile
      } else if (remoteProfile.updatedAtEpochMs > localProfile.updatedAtEpochMs) {
        merged[key] = remoteProfile
      }
    }
    // Ensure portable keys always carry canonical routeKey matching map key
    return merged.mapValues { (k, v) -> if (v.routeKey == k) v else v.copy(routeKey = k) }
  }
}
