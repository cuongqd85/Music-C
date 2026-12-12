package com.cloudpulse.music.audio

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.abs

/**
 * Filter topologies supported by the 64-bit Biquad Parametric EQ engine (`HiFiDspCore`).
 */
@Serializable
enum class PeqFilterType(val code: String, val label: String) {
  PEAK("PK", "Peak"),
  LOW_SHELF("LS", "Low-Shelf"),
  HIGH_SHELF("HS", "High-Shelf");

  companion object {
    fun fromToken(raw: String?): PeqFilterType? = when (raw?.trim()?.uppercase(Locale.US)) {
      "PK", "PEQ", "PEAK" -> PEAK
      "LS", "LSC", "LSQ", "LOW_SHELF", "LOWSHELF" -> LOW_SHELF
      "HS", "HSC", "HSQ", "HIGH_SHELF", "HIGHSHELF" -> HIGH_SHELF
      else -> null
    }
  }
}

/**
 * Single Parametric EQ biquad filter band `(freqHz, gainDb, q, filterType)`.
 */
@Serializable
data class PeqBand(
  val freqHz: Float,
  val gainDb: Float,
  val q: Float = DEFAULT_PEAK_Q,
  val filterType: PeqFilterType = PeqFilterType.PEAK,
  val enabled: Boolean = true
) {
  val isEffective: Boolean
    get() = enabled && abs(gainDb) >= 0.05f && freqHz in MIN_FREQ_HZ..MAX_FREQ_HZ

  fun sanitized(): PeqBand = copy(
    freqHz = if (freqHz.isFinite()) freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ) else 1_000f,
    gainDb = if (gainDb.isFinite()) gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB) else 0f,
    q = if (q.isFinite() && q > 0f) q.coerceIn(MIN_Q, MAX_Q) else defaultQFor(filterType)
  )

  fun formatSummary(): String {
    val freqStr = if (freqHz >= 1000f) {
      val khz = freqHz / 1000f
      if (abs(khz - khz.toInt()) < 0.05f) "${khz.toInt()} kHz"
      else String.format(Locale.US, "%.1f kHz", khz)
    } else if (abs(freqHz - freqHz.toInt()) < 0.05f) {
      "${freqHz.toInt()} Hz"
    } else {
      String.format(Locale.US, "%.1f Hz", freqHz)
    }
    val sign = if (gainDb > 0f) "+" else ""
    return String.format(Locale.US, "%s • %s • %s%.1f dB • Q %.2f", filterType.code, freqStr, sign, gainDb, q)
  }

  companion object {
    const val MAX_BANDS = 10
    const val MIN_FREQ_HZ = 20f
    const val MAX_FREQ_HZ = 20_000f
    const val MIN_GAIN_DB = -24f
    const val MAX_GAIN_DB = 24f
    const val MIN_PREAMP_DB = -24f
    const val MAX_PREAMP_DB = 12f
    const val MIN_Q = 0.1f
    const val MAX_Q = 20.0f
    const val DEFAULT_PEAK_Q = 1.41f
    const val DEFAULT_SHELF_Q = 0.7071f

    fun defaultQFor(type: PeqFilterType): Float = when (type) {
      PeqFilterType.PEAK -> DEFAULT_PEAK_Q
      PeqFilterType.LOW_SHELF, PeqFilterType.HIGH_SHELF -> DEFAULT_SHELF_Q
    }
  }
}

/**
 * Parsed result of an AutoEq / Equalizer APO parametric EQ `.txt` profile.
 */
data class AutoEqProfile(
  val suggestedName: String? = null,
  val preampDb: Float = 0f,
  val bands: List<PeqBand> = emptyList(),
  val disabledFilterCount: Int = 0,
  val truncatedFilterCount: Int = 0
) {
  val activeBandCount: Int
    get() = bands.count { it.enabled }
}

/**
 * JSON serializer for storing Parametric EQ band lists cleanly inside Room `eq_presets.peq_bands_json`.
 */
object PeqCodec {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  fun encode(bands: List<PeqBand>): String? {
    if (bands.isEmpty()) return null
    val normalized = bands.take(PeqBand.MAX_BANDS).map { it.sanitized() }
    return runCatching { json.encodeToString(normalized) }.getOrNull()
  }

  fun decode(rawJson: String?): List<PeqBand> {
    if (rawJson.isNullOrBlank()) return emptyList()
    return runCatching {
      json.decodeFromString<List<PeqBand>>(rawJson)
        .take(PeqBand.MAX_BANDS)
        .map { it.sanitized() }
    }.getOrDefault(emptyList())
  }
}

/**
 * Pure-Kotlin parser for **AutoEq / Equalizer APO** Parametric EQ `.txt` files (100% JVM unit-testable).
 *
 * Supported directives:
 * - `Preamp: -6.2 dB` (supports `+`/`-`, decimal `.` or `,`, optional `dB`)
 * - `Filter 1: ON PK Fc 105 Hz Gain 4.5 dB Q 0.70`
 * - `Filter 2: ON LSC Fc 105 Hz Gain 6.0 dB Q 0.71` (`LS`, `LSC`, `LSQ`)
 * - `Filter 3: ON HSC Fc 10000 Hz Gain -2.5 dB Q 0.70` (`HS`, `HSC`, `HSQ`)
 * - `Filter: ON PEQ Fc 1.5 kHz Gain -3.2 dB Q 2.1` (unnumbered filter, `kHz`, optional `Q` for shelves)
 * - `Filter 8: OFF PK ...` (skipped cleanly without consuming a band slot)
 */
object AutoEqParser {

  private val PREAMP_REGEX = Regex(
    """^Preamp\s*:\s*([+-]?\d+(?:[.,]\d+)?)\s*(?:dB)?\b""",
    RegexOption.IGNORE_CASE
  )

  private val FILTER_HEADER_REGEX = Regex(
    """^Filter(?:\s+\d+)?\s*:\s*(ON|OFF)\s+([A-Za-z_]+)\b(.*)$""",
    RegexOption.IGNORE_CASE
  )

  private val FC_REGEX = Regex(
    """\bFc\s+([+-]?\d+(?:[.,]\d+)?)\s*(kHz|Hz)?\b""",
    RegexOption.IGNORE_CASE
  )

  private val GAIN_REGEX = Regex(
    """\bGain\s+([+-]?\d+(?:[.,]\d+)?)\s*(?:dB)?\b""",
    RegexOption.IGNORE_CASE
  )

  private val Q_REGEX = Regex(
    """\bQ\s+([+-]?\d+(?:[.,]\d+)?)\b""",
    RegexOption.IGNORE_CASE
  )

  fun decodeTextBytes(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    // UTF-8 BOM
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
      return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    }
    // UTF-16 LE BOM
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
      return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    }
    // UTF-16 BE BOM
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
      return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    // Strict UTF-8, fallback to Windows-1252
    return runCatching {
      val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
      decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrElse {
      String(bytes, Charset.forName("windows-1252"))
    }
  }

  fun suggestPresetNameFromFileName(fileName: String?): String? {
    val clean = fileName?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val noExt = clean.substringBeforeLast('.').ifBlank { clean }
    return noExt
      .replace(Regex("""\s*ParametricEQ$""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""\s*GraphicEQ$""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""\s*AutoEq$""", RegexOption.IGNORE_CASE), "")
      .replace('_', ' ')
      .replace(Regex("""\s+"""), " ")
      .trim()
      .takeIf { it.isNotBlank() }
  }

  fun parse(bytes: ByteArray, fileNameHint: String? = null): Result<AutoEqProfile> =
    parse(decodeTextBytes(bytes), fileNameHint)

  fun parse(rawText: String, fileNameHint: String? = null): Result<AutoEqProfile> = runCatching {
    val cleaned = rawText.removePrefix("\uFEFF")
    require(cleaned.isNotBlank()) { "Nội dung AutoEq bị trống. Hãy chọn file .txt hoặc dán nội dung filter." }

    var preampDb = 0f
    var hasPreamp = false
    var commentName: String? = null
    val parsedBands = mutableListOf<PeqBand>()
    var disabledCount = 0

    for (rawLine in cleaned.lineSequence()) {
      val trimmed = rawLine.trim()
      if (trimmed.isEmpty()) continue
      if (trimmed.startsWith("#") || trimmed.startsWith("//") || trimmed.startsWith(";")) {
        if (commentName == null) {
          val candidate = trimmed.trimStart('#', '/', ';', ' ').trim()
          if (candidate.length in 2..64 && !candidate.startsWith("http", ignoreCase = true)) {
            commentName = candidate
          }
        }
        continue
      }

      // Strip trailing inline comment (`# ...` or `; ...`)
      val line = trimmed.substringBefore('#').substringBefore(';').trim()
      if (line.isEmpty()) continue

      PREAMP_REGEX.find(line)?.let { match ->
        val value = parseFloat(match.groupValues[1])
        if (value != null && value.isFinite()) {
          preampDb = value.coerceIn(PeqBand.MIN_PREAMP_DB, PeqBand.MAX_PREAMP_DB)
          hasPreamp = true
        }
        continue
      }

      FILTER_HEADER_REGEX.find(line)?.let { header ->
        val state = header.groupValues[1].uppercase(Locale.US)
        val typeToken = header.groupValues[2].uppercase(Locale.US)
        val remainder = header.groupValues[3]

        if (state != "ON" || typeToken == "NONE") {
          disabledCount++
          continue
        }

        val filterType = PeqFilterType.fromToken(typeToken) ?: continue
        val fcMatch = FC_REGEX.find(remainder) ?: continue
        val gainMatch = GAIN_REGEX.find(remainder) ?: continue

        val rawFc = parseFloat(fcMatch.groupValues[1]) ?: continue
        val fcUnit = fcMatch.groupValues[2].lowercase(Locale.US)
        val freqHz = if (fcUnit == "khz") rawFc * 1000f else rawFc
        val gainDb = parseFloat(gainMatch.groupValues[1]) ?: continue
        val qValue = Q_REGEX.find(remainder)?.groupValues?.getOrNull(1)?.let(::parseFloat)
          ?: PeqBand.defaultQFor(filterType)

        if (!freqHz.isFinite() || freqHz <= 0f || !gainDb.isFinite() || !qValue.isFinite() || qValue <= 0f) {
          continue
        }

        parsedBands += PeqBand(
          freqHz = freqHz,
          gainDb = gainDb,
          q = qValue,
          filterType = filterType,
          enabled = true
        ).sanitized()
      }
    }

    require(parsedBands.isNotEmpty() || hasPreamp) {
      "Không tìm thấy dòng Filter hoặc Preamp hợp lệ theo chuẩn AutoEq / Equalizer APO (VD: Filter 1: ON PK Fc 105 Hz Gain 4.5 dB Q 0.70)."
    }

    val truncated = (parsedBands.size - PeqBand.MAX_BANDS).coerceAtLeast(0)
    val acceptedBands = parsedBands.take(PeqBand.MAX_BANDS)

    AutoEqProfile(
      suggestedName = suggestPresetNameFromFileName(fileNameHint) ?: commentName,
      preampDb = preampDb,
      bands = acceptedBands,
      disabledFilterCount = disabledCount,
      truncatedFilterCount = truncated
    )
  }

  private fun parseFloat(token: String): Float? =
    token.trim().replace(',', '.').toFloatOrNull()
}
