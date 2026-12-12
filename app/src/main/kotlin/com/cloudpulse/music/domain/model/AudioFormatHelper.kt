package com.cloudpulse.music.domain.model

import java.util.Locale

data class AudioFormatBadge(
  val codecLabel: String,
  val isLossless: Boolean
)

/**
 * Pure-Kotlin utilities for formatting track file size, codec/type badge, bitrate, and sample rate.
 */
object AudioFormatHelper {
  private val LOSSLESS_CODECS = setOf("FLAC", "WAV", "ALAC", "AIFF", "APE", "PCM", "DSD")

  fun detectBadge(mimeType: String?, fileHint: String? = null): AudioFormatBadge? {
    val mime = mimeType?.trim()?.lowercase().orEmpty()
    val ext = fileHint
      ?.substringBefore('?')
      ?.substringAfterLast('/')
      ?.substringAfterLast('.', "")
      ?.trim()
      ?.lowercase()
      .orEmpty()

    val codec = when {
      mime.contains("flac") || ext == "flac" -> "FLAC"
      mime.contains("ape") || mime.contains("monkeys") || ext == "ape" -> "APE"
      mime.contains("alac") || ext == "alac" -> "ALAC"
      mime.contains("wav") || mime.contains("pcm") || mime == "audio/raw" || ext == "wav" -> "WAV"
      mime.contains("aiff") || ext == "aiff" || ext == "aif" -> "AIFF"
      mime.contains("opus") || ext == "opus" -> "OPUS"
      mime.contains("vorbis") || mime.contains("ogg") || ext == "ogg" || ext == "oga" -> "OGG"
      mime.contains("mpeg") || mime.contains("mp3") || ext == "mp3" -> "MP3"
      mime.contains("mp4a") || mime.contains("aac") || ext == "aac" -> "AAC"
      mime.contains("mp4") || mime.contains("m4a") || ext == "m4a" -> "M4A"
      mime.contains("matroska") || mime.contains("webm") || ext == "mka" || ext == "weba" -> "MKA"
      mime.contains("amr") || ext == "amr" -> "AMR"
      mime.contains("x-ms-wma") || mime.contains("wma") || ext == "wma" -> "WMA"
      mime.startsWith("audio/") -> mime.removePrefix("audio/").removePrefix("x-").uppercase(Locale.US).take(6)
      else -> return null
    }

    return AudioFormatBadge(
      codecLabel = codec,
      isLossless = codec in LOSSLESS_CODECS
    )
  }

  fun formatFileSize(bytes: Long): String? {
    if (bytes <= 0L) return null
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
      bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
      bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
      bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
      else -> "$bytes B"
    }
  }

  fun formatSampleRate(sampleRateHz: Int?): String? {
    val hz = sampleRateHz ?: return null
    if (hz <= 0) return null
    val khz = hz / 1000.0
    return if (hz % 1000 == 0) {
      String.format(Locale.US, "%.0f kHz", khz)
    } else {
      String.format(Locale.US, "%.1f kHz", khz)
    }
  }

  fun formatBitrate(bitrateKbps: Int?): String? {
    val kbps = bitrateKbps ?: return null
    if (kbps <= 0) return null
    return "$kbps kbps"
  }

  /**
   * Builds a compact technical line such as `FLAC • 32.4 MB • 96 kHz • 1411 kbps`
   * or `MP3 • 8.2 MB • 320 kbps`.
   */
  fun formatSpecLine(
    mimeType: String?,
    fileSizeBytes: Long,
    bitrateKbps: Int? = null,
    sampleRateHz: Int? = null,
    fileHint: String? = null,
    includeLosslessTag: Boolean = false
  ): String? {
    val parts = buildList {
      detectBadge(mimeType, fileHint)?.let { badge ->
        add(if (includeLosslessTag && badge.isLossless) "${badge.codecLabel} Lossless" else badge.codecLabel)
      }
      formatFileSize(fileSizeBytes)?.let(::add)
      formatSampleRate(sampleRateHz)?.let(::add)
      formatBitrate(bitrateKbps)?.let(::add)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
  }
}
