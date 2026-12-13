package com.cloudpulse.music.audio

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

enum class ReplayGainMode(val dbValue: String, val label: String) {
  OFF("off", "Tắt"),
  TRACK("track", "Theo bài"),
  ALBUM("album", "Theo album");

  companion object {
    fun fromDb(raw: String?): ReplayGainMode =
      entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: OFF
  }
}

/**
 * Bauer Stereophonic-to-Binaural (BS2B) headphone crossfeed profiles.
 *
 * Each preset defines the official BS2B cutoff frequency (`cutoffHz`) and low-frequency
 * cross-channel attenuation (`feedDb`). Lower `feedDb` produces stronger crossfeed bleed:
 * - [LIGHT]: Jan Meier (650 Hz · 9.5 dB — subtle, natural stereo width)
 * - [MEDIUM]: CMoy (700 Hz · 6.0 dB — balanced classic headphone crossfeed)
 * - [STRONG]: BS2B Default (700 Hz · 4.5 dB — strongest speaker-like center cohesion)
 */
enum class CrossfeedLevel(
  val dbValue: String,
  val label: String,
  val bs2bName: String,
  val cutoffHz: Double,
  val feedDb: Double
) {
  LIGHT("light", "Nhẹ", "Jan Meier (650 Hz · 9.5 dB)", 650.0, 9.5),
  MEDIUM("medium", "Vừa", "CMoy (700 Hz · 6.0 dB)", 700.0, 6.0),
  STRONG("strong", "Mạnh", "BS2B Default (700 Hz · 4.5 dB)", 700.0, 4.5);

  /**
   * Exact difference-signal crossfeed gain `k = g / (1 + g)` where `g = 10^(-feedDb / 20)`.
   * Guarantees:
   * - Hard-left low-frequency bleed ratio `R' / L' = g = 10^(-feedDb / 20)` (exact BS2B feed dB).
   * - Center-panned / mono (`L == R`) content is 100% untouched (zero bass build-up).
   */
  val mixAmount: Double
    get() {
      val g = 10.0.pow(-feedDb / 20.0)
      return g / (1.0 + g)
    }

  companion object {
    fun fromDb(raw: String?): CrossfeedLevel = when (raw?.trim()?.lowercase(Locale.US)) {
      "light", "jan_meier", "meier" -> LIGHT
      "medium", "cmoy" -> MEDIUM
      "strong", "default", "bs2b_default" -> STRONG
      else -> MEDIUM
    }
  }
}

/**
 * User-facing Audiophile DSP settings (ReplayGain, Balance, Mono downmix, BS2B Crossfeed),
 * persisted in DataStore and synced via `user_settings.eq_settings`.
 */
data class AudiophileDspSettings(
  val replayGainMode: ReplayGainMode = ReplayGainMode.OFF,
  /** Gain applied to files lacking ReplayGain tags while ReplayGain is enabled. */
  val preampWithoutRgDb: Float = 0f,
  /** Lowers gain using the stored peak and engages the true-peak limiter on positive gain. */
  val preventClipping: Boolean = true,
  /** `-1f` = full left, `0f` = centre, `+1f` = full right. */
  val balance: Float = 0f,
  /** Downmixes stereo/multi-channel audio to mono (`0.5 * (L + R)`) before L/R balance. */
  val monoDownmix: Boolean = false,
  val crossfeedEnabled: Boolean = false,
  val crossfeedLevel: CrossfeedLevel = CrossfeedLevel.MEDIUM
) {
  fun sanitized(): AudiophileDspSettings = copy(
    preampWithoutRgDb = ReplayGainResolver.snapPreampDb(preampWithoutRgDb),
    balance = BalanceMath.snapBalance(balance)
  )
}

/** ReplayGain values read from a file's tags (VorbisComment / ID3 TXXX / iTunes freeform / R128). */
data class ReplayGainTags(
  val trackGainDb: Float? = null,
  val albumGainDb: Float? = null,
  val trackPeak: Float? = null,
  val albumPeak: Float? = null
) {
  val isEmpty: Boolean
    get() = trackGainDb == null && albumGainDb == null

  companion object {
    val NONE = ReplayGainTags()
  }
}

enum class ReplayGainSource(val label: String) {
  DISABLED("Tắt"),
  TRACK("Track gain"),
  ALBUM("Album gain"),
  PREAMP_NO_TAG("Preamp (không có tag)")
}

/** Final gain decision applied to the DSP for the current track. */
data class ReplayGainDecision(
  val gainDb: Float = 0f,
  val source: ReplayGainSource = ReplayGainSource.DISABLED,
  /** `true` when the gain was lowered by the stored peak to avoid clipping. */
  val peakLimited: Boolean = false,
  /** `true` when the true-peak limiter must stay engaged for this gain. */
  val requiresLimiter: Boolean = false
) {
  val isActive: Boolean
    get() = source != ReplayGainSource.DISABLED && abs(gainDb) >= 0.05f

  fun formatLabel(): String {
    if (source == ReplayGainSource.DISABLED) return "ReplayGain tắt"
    val sign = if (gainDb > 0f) "+" else ""
    val base = String.format(Locale.US, "RG %s · %s%.1f dB", source.label, sign, gainDb)
    return if (peakLimited) "$base (giới hạn peak)" else base
  }

  companion object {
    val DISABLED = ReplayGainDecision()
  }
}

/**
 * Pure-Kotlin ReplayGain tag parser + gain resolver (100% JVM unit-testable).
 */
object ReplayGainResolver {
  const val MIN_GAIN_DB = -15f
  const val MAX_GAIN_DB = 12f
  const val MIN_PREAMP_DB = -12f
  const val MAX_PREAMP_DB = 12f

  /** R128 (Opus) gains reference -23 LUFS, ReplayGain 2.0 references -18 LUFS. */
  private const val R128_TO_RG_OFFSET_DB = 5f

  private val NUMBER_REGEX = Regex("""[-+]?\d+(?:[.,]\d+)?""")

  const val KEY_TRACK_GAIN = "REPLAYGAIN_TRACK_GAIN"
  const val KEY_ALBUM_GAIN = "REPLAYGAIN_ALBUM_GAIN"
  const val KEY_TRACK_PEAK = "REPLAYGAIN_TRACK_PEAK"
  const val KEY_ALBUM_PEAK = "REPLAYGAIN_ALBUM_PEAK"
  const val KEY_R128_TRACK = "R128_TRACK_GAIN"
  const val KEY_R128_ALBUM = "R128_ALBUM_GAIN"

  fun snapPreampDb(raw: Float): Float {
    if (raw.isNaN() || raw.isInfinite()) return 0f
    return (raw.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB) * 2f).let { kotlin.math.round(it) } / 2f
  }

  /** Parses values like `-6.54 dB`, `+1.20 dB`, `−3,1 dB` (unicode minus / comma decimal). */
  fun parseGainDb(raw: String?): Float? {
    val normalized = raw?.trim()?.replace('\u2212', '-')?.takeIf { it.isNotEmpty() } ?: return null
    val match = NUMBER_REGEX.find(normalized) ?: return null
    val value = match.value.replace(',', '.').toFloatOrNull() ?: return null
    if (value.isNaN() || value.isInfinite() || abs(value) > 64f) return null
    return value
  }

  /** Parses linear peak values like `0.988525` (must be within `(0, 10]`). */
  fun parsePeak(raw: String?): Float? {
    val normalized = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val match = NUMBER_REGEX.find(normalized) ?: return null
    val value = match.value.replace(',', '.').toFloatOrNull() ?: return null
    if (value.isNaN() || value <= 0f || value > 10f) return null
    return value
  }

  /** Parses R128 Q7.8 fixed-point integers and converts them to the ReplayGain reference. */
  fun parseR128GainDb(raw: String?): Float? {
    val q78 = raw?.trim()?.toIntOrNull() ?: return null
    return q78 / 256f + R128_TO_RG_OFFSET_DB
  }

  /**
   * Builds [ReplayGainTags] from raw `key -> value` tag pairs. Keys are matched case-insensitively
   * and tolerate ID3 TXXX / iTunes freeform naming (`replaygain_track_gain`, `REPLAYGAIN TRACK GAIN`).
   */
  fun parseTags(entries: Map<String, String>): ReplayGainTags {
    if (entries.isEmpty()) return ReplayGainTags.NONE
    val normalized = HashMap<String, String>(entries.size)
    entries.forEach { (k, v) ->
      val key = normalizeKey(k)
      if (key.isNotEmpty() && !normalized.containsKey(key)) normalized[key] = v
    }
    val trackGain = parseGainDb(normalized[KEY_TRACK_GAIN]) ?: parseR128GainDb(normalized[KEY_R128_TRACK])
    val albumGain = parseGainDb(normalized[KEY_ALBUM_GAIN]) ?: parseR128GainDb(normalized[KEY_R128_ALBUM])
    return ReplayGainTags(
      trackGainDb = trackGain,
      albumGainDb = albumGain,
      trackPeak = parsePeak(normalized[KEY_TRACK_PEAK]),
      albumPeak = parsePeak(normalized[KEY_ALBUM_PEAK])
    )
  }

  fun normalizeKey(raw: String): String =
    raw.trim().uppercase(Locale.US).replace(' ', '_').replace('-', '_')

  fun isReplayGainKey(raw: String): Boolean {
    val key = normalizeKey(raw)
    return key.startsWith("REPLAYGAIN_") || key.startsWith("R128_")
  }

  /**
   * Resolves the gain for [tags] under [settings]:
   * - mode OFF → 0 dB, DSP untouched (zero-copy bypass preserved).
   * - TRACK prefers track gain (falls back to album), ALBUM prefers album gain (falls back to track).
   * - No tag → `preampWithoutRgDb`.
   * - Result clamped to `[-15, +12]` dB; with `preventClipping`, gain is lowered so that
   *   `peak × gain ≤ 1.0` and the true-peak limiter is requested for any positive gain.
   */
  fun resolve(settings: AudiophileDspSettings, tags: ReplayGainTags?): ReplayGainDecision {
    if (settings.replayGainMode == ReplayGainMode.OFF) return ReplayGainDecision.DISABLED
    val safeTags = tags ?: ReplayGainTags.NONE

    val (rawGain, source, peak) = when (settings.replayGainMode) {
      ReplayGainMode.ALBUM -> when {
        safeTags.albumGainDb != null -> Triple(safeTags.albumGainDb, ReplayGainSource.ALBUM, safeTags.albumPeak ?: safeTags.trackPeak)
        safeTags.trackGainDb != null -> Triple(safeTags.trackGainDb, ReplayGainSource.TRACK, safeTags.trackPeak ?: safeTags.albumPeak)
        else -> Triple(settings.preampWithoutRgDb, ReplayGainSource.PREAMP_NO_TAG, null)
      }
      else -> when {
        safeTags.trackGainDb != null -> Triple(safeTags.trackGainDb, ReplayGainSource.TRACK, safeTags.trackPeak ?: safeTags.albumPeak)
        safeTags.albumGainDb != null -> Triple(safeTags.albumGainDb, ReplayGainSource.ALBUM, safeTags.albumPeak ?: safeTags.trackPeak)
        else -> Triple(settings.preampWithoutRgDb, ReplayGainSource.PREAMP_NO_TAG, null)
      }
    }

    var gain = clampGainDb(rawGain)
    var peakLimited = false
    if (settings.preventClipping && peak != null && peak > 0f) {
      val maxGainForPeak = (-20.0 * log10(peak.toDouble())).toFloat()
      if (gain > maxGainForPeak) {
        gain = clampGainDb(maxGainForPeak)
        peakLimited = true
      }
    }
    return ReplayGainDecision(
      gainDb = gain,
      source = source,
      peakLimited = peakLimited,
      requiresLimiter = settings.preventClipping && gain > 0f
    )
  }

  fun clampGainDb(db: Float): Float {
    if (db.isNaN() || db.isInfinite()) return 0f
    return db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
  }

  fun dbToLinear(db: Double): Double = 10.0.pow(db / 20.0)
}

/** Pure-Kotlin L/R balance math (linear attenuation of the opposite channel). */
object BalanceMath {
  fun snapBalance(raw: Float): Float {
    if (raw.isNaN() || raw.isInfinite()) return 0f
    val clamped = raw.coerceIn(-1f, 1f)
    val snapped = kotlin.math.round(clamped * 100f) / 100f
    return if (abs(snapped) < 0.01f) 0f else snapped
  }

  /** Returns `(leftGain, rightGain)` for [balance] in `[-1, +1]`. */
  fun channelGains(balance: Float): Pair<Double, Double> {
    val b = snapBalance(balance).toDouble()
    val left = if (b > 0.0) 1.0 - b else 1.0
    val right = if (b < 0.0) 1.0 + b else 1.0
    return left to right
  }

  fun formatLabel(balance: Float): String {
    val b = snapBalance(balance)
    val pct = kotlin.math.round(abs(b) * 100f).toInt()
    return when {
      b == 0f -> "Cân giữa"
      b < 0f -> "Trái $pct%"
      else -> "Phải $pct%"
    }
  }
}
