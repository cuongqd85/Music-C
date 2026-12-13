package com.cloudpulse.music.audio

import com.cloudpulse.music.domain.model.AudioFormatHelper
import java.util.Locale

enum class SignalPathStageKind(val title: String) {
  SOURCE("Nguồn"),
  DECODER("Giải mã"),
  DSP("DSP"),
  OUTPUT("Ngõ ra")
}

data class SignalPathStage(
  val kind: SignalPathStageKind,
  val summary: String,
  val details: List<String> = emptyList()
)

/** Immutable, UI-ready description of the live audio chain: Source → Decoder → DSP → Output. */
data class AudioSignalPath(
  val stages: List<SignalPathStage>,
  /** `true` when no sample-altering DSP stage is active (Bypass nguyên bản). */
  val isBitTransparent: Boolean,
  val badgeLabel: String,
  val isPlaying: Boolean
) {
  fun stage(kind: SignalPathStageKind): SignalPathStage? = stages.firstOrNull { it.kind == kind }

  fun compactLine(): String = stages.joinToString(" → ") { it.summary }

  companion object {
    val IDLE = AudioSignalPathFormatter.build(SignalPathSnapshot())
  }
}

/** Raw inputs gathered from ExoPlayer telemetry + DSP config + active route. */
data class SignalPathSnapshot(
  val mimeType: String? = null,
  val sampleRateHz: Int? = null,
  val bitrateKbps: Int? = null,
  val channelCount: Int? = null,
  val decoderName: String? = null,
  val preferredDecoder: AudioDecoderMode = AudioDecoderMode.FFMPEG_PREFER,
  val dspConfig: SoftwareDspConfig = SoftwareDspConfig(),
  val presetName: String = "",
  val replayGain: ReplayGainDecision = ReplayGainDecision.DISABLED,
  val routeType: AudioRouteType = AudioRouteType.OTHER,
  val routeCategory: AudioDeviceCategory? = null,
  val routeDisplayName: String = "",
  val outputPcmLabel: String? = null
)

/**
 * Pure-Kotlin Audio Signal Path formatter (100% JVM unit-testable).
 */
object AudioSignalPathFormatter {

  const val BYPASS_LABEL = "Bypass nguyên bản"
  const val IDLE_SOURCE_LABEL = "Chưa phát"

  fun formatSource(mimeType: String?, sampleRateHz: Int?, bitrateKbps: Int?): String {
    val parts = buildList {
      AudioFormatHelper.detectBadge(mimeType)?.let { add(it.codecLabel) }
      AudioFormatHelper.formatSampleRate(sampleRateHz)?.let(::add)
      AudioFormatHelper.formatBitrate(bitrateKbps)?.let(::add)
    }
    return if (parts.isEmpty()) IDLE_SOURCE_LABEL else parts.joinToString(" · ")
  }

  fun formatChannels(channelCount: Int?): String? = when (channelCount) {
    null, 0 -> null
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$channelCount kênh"
  }

  fun formatDecoder(decoderName: String?, preferred: AudioDecoderMode): String {
    val raw = decoderName?.trim().orEmpty()
    val lower = raw.lowercase(Locale.US)
    return when {
      raw.isEmpty() -> when (preferred) {
        AudioDecoderMode.FFMPEG_PREFER -> "FFmpeg (ưu tiên)"
        AudioDecoderMode.SYSTEM_DEFAULT -> "ExoPlayer (MediaCodec)"
      }
      lower.contains("ffmpeg") -> "FFmpeg"
      lower.startsWith("c2.") || lower.startsWith("omx.") || lower.contains("mediacodec") -> "ExoPlayer (MediaCodec)"
      lower.contains("flac") || lower.contains("opus") || lower.contains("libvorbis") -> "ExoPlayer (Extension)"
      else -> "ExoPlayer ($raw)"
    }
  }

  /** Lists active sample-altering DSP stages for a stream with [channelCount] channels. */
  fun dspComponents(
    config: SoftwareDspConfig,
    channelCount: Int?,
    presetName: String,
    replayGain: ReplayGainDecision
  ): List<String> {
    val ch = channelCount?.takeIf { it > 0 } ?: 2
    return buildList {
      if (config.hasReplayGain) {
        add(replayGain.takeIf { it.isActive }?.formatLabel() ?: formatSignedDb("ReplayGain", config.replayGainDb))
      }
      if (config.hasActiveEqOrPreamp) {
        val eqTag = if (config.isParametricEqMode) "64-bit PEQ" else "64-bit EQ"
        add(if (presetName.isNotBlank()) "$eqTag ($presetName)" else eqTag)
      }
      if (ch >= 2 && config.monoDownmix) add("Mono")
      if (ch == 2 && !config.monoDownmix && config.crossfeedEnabled) {
        add("Crossfeed ${config.crossfeedLevel.label} (BS2B ${config.crossfeedLevel.cutoffHz.toInt()} Hz)")
      }
      if (ch == 2 && config.hasBalance) add("Balance ${BalanceMath.formatLabel(config.balance)}")
    }
  }

  fun formatDsp(
    config: SoftwareDspConfig,
    channelCount: Int?,
    presetName: String,
    replayGain: ReplayGainDecision
  ): String {
    val components = dspComponents(config, channelCount, presetName, replayGain)
    return when {
      components.isNotEmpty() -> components.joinToString(" + ")
      config.limiterEnabled || config.enableTpdfDither -> "$BYPASS_LABEL (Limiter chờ)"
      else -> BYPASS_LABEL
    }
  }

  fun formatOutput(routeType: AudioRouteType, category: AudioDeviceCategory? = null): String = when (routeType) {
    AudioRouteType.PHONE_SPEAKER, AudioRouteType.TV_SPEAKER -> "Loa máy"
    AudioRouteType.BLUETOOTH -> "Bluetooth"
    AudioRouteType.USB_DAC -> "USB DAC"
    AudioRouteType.WIRED_ANALOG -> "Tai nghe dây"
    AudioRouteType.HDMI_ARC_EARC -> "HDMI ARC / eARC"
    AudioRouteType.OPTICAL_SPDIF -> "Optical / SPDIF"
    AudioRouteType.OTHER -> when (category) {
      AudioDeviceCategory.SPEAKER -> "Loa máy"
      AudioDeviceCategory.BLUETOOTH -> "Bluetooth"
      AudioDeviceCategory.USB -> "USB DAC"
      AudioDeviceCategory.WIRED -> "Tai nghe dây"
      AudioDeviceCategory.HDMI_OPTICAL -> "HDMI / Optical"
      AudioDeviceCategory.OTHER, null -> "Thiết bị âm thanh"
    }
  }

  fun build(snapshot: SignalPathSnapshot): AudioSignalPath {
    val sourceSummary = formatSource(snapshot.mimeType, snapshot.sampleRateHz, snapshot.bitrateKbps)
    val isPlaying = sourceSummary != IDLE_SOURCE_LABEL
    val codec = AudioFormatHelper.detectBadge(snapshot.mimeType)

    val sourceDetails = buildList {
      codec?.let { add(if (it.isLossless) "${it.codecLabel} • Lossless" else "${it.codecLabel} • Lossy") }
      formatChannels(snapshot.channelCount)?.let(::add)
    }

    val decoderSummary = formatDecoder(snapshot.decoderName, snapshot.preferredDecoder)
    val decoderDetails = buildList {
      snapshot.decoderName?.takeIf { it.isNotBlank() }?.let { add("Decoder: $it") }
    }

    val components = dspComponents(snapshot.dspConfig, snapshot.channelCount, snapshot.presetName, snapshot.replayGain)
    val dspSummary = formatDsp(snapshot.dspConfig, snapshot.channelCount, snapshot.presetName, snapshot.replayGain)
    val dspDetails = buildList {
      if (components.isNotEmpty()) add("Xử lý 64-bit Double Precision")
      if (snapshot.dspConfig.limiterEnabled) {
        add(String.format(Locale.US, "True-Peak Limiter %.1f dBTP", snapshot.dspConfig.limiterCeilingDb))
      }
      if (snapshot.dspConfig.enableTpdfDither) add("TPDF Dither 16-bit")
      if (snapshot.replayGain.peakLimited) add("ReplayGain đã hạ theo peak để chống clipping")
      if (snapshot.dspConfig.crossfeedEnabled && snapshot.channelCount != null && snapshot.channelCount != 2) {
        add("Crossfeed/Balance chỉ áp dụng cho tín hiệu Stereo")
      }
    }

    val outputSummary = formatOutput(snapshot.routeType, snapshot.routeCategory)
    val outputDetails = buildList {
      snapshot.routeDisplayName.takeIf { it.isNotBlank() && it != outputSummary }?.let(::add)
      snapshot.outputPcmLabel?.takeIf { it.isNotBlank() }?.let(::add)
    }

    val bitTransparent = components.isEmpty()
    val badge = buildString {
      if (!isPlaying) {
        append("Signal Path")
      } else {
        append(codec?.codecLabel ?: sourceSummary.substringBefore(" · "))
        AudioFormatHelper.formatSampleRate(snapshot.sampleRateHz)?.let { append(" ").append(it) }
      }
      append(" · ")
      append(if (bitTransparent) "Bypass" else "DSP 64-bit")
      append(" → ")
      append(outputSummary)
    }

    return AudioSignalPath(
      stages = listOf(
        SignalPathStage(SignalPathStageKind.SOURCE, sourceSummary, sourceDetails),
        SignalPathStage(SignalPathStageKind.DECODER, decoderSummary, decoderDetails),
        SignalPathStage(SignalPathStageKind.DSP, dspSummary, dspDetails),
        SignalPathStage(SignalPathStageKind.OUTPUT, outputSummary, outputDetails)
      ),
      isBitTransparent = bitTransparent,
      badgeLabel = badge,
      isPlaying = isPlaying
    )
  }

  private fun formatSignedDb(prefix: String, db: Float): String {
    val sign = if (db > 0f) "+" else ""
    return String.format(Locale.US, "%s %s%.1f dB", prefix, sign, db)
  }
}
