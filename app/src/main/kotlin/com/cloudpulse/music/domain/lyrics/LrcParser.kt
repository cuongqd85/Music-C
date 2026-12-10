package com.cloudpulse.music.domain.lyrics

/**
 * A single timestamped lyric line from an `.lrc` document.
 */
data class LrcLine(
  val timeMs: Long,
  val text: String
)

/**
 * Structured result returned by [LrcParser.parse].
 */
data class ParsedLyrics(
  val lines: List<LrcLine>,
  val plainText: String,
  val isSynced: Boolean,
  val offsetMs: Long = 0L
) {
  val isEmpty: Boolean
    get() = lines.isEmpty() && plainText.isBlank()
}

/**
 * Pure-Kotlin LRC & Plain Lyrics parser.
 *
 * Supported LRC features:
 * - Single timestamps `[mm:ss.xx]`, `[mm:ss.xxx]`, `[mm:ss:xx]`, `[mm:ss]`
 * - Multiple timestamps on a single line `[00:12.00][01:05.50]Chorus`
 * - Global `[offset:+/-ms]` metadata tag (per LRC spec: positive offset shifts lyrics earlier,
 *   negative offset delays lyrics: `effectiveTimeMs = (rawTimeMs - offsetMs).coerceAtLeast(0L)`)
 * - Automatic plain-text detection when no timestamps exist
 * - O(log n) binary search [findActiveLineIndex] for real-time playback highlighting
 */
object LrcParser {
  const val MAX_OFFSET_MS: Long = 60_000L

  private val OFFSET_TAG_REGEX = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
  private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

  fun parse(rawContent: String?): ParsedLyrics {
    if (rawContent.isNullOrBlank()) {
      return ParsedLyrics(lines = emptyList(), plainText = "", isSynced = false, offsetMs = 0L)
    }

    val normalized = rawContent.replace("\r\n", "\n").replace('\r', '\n')
    val rawLines = normalized.split('\n')

    // Pass 1: extract optional [offset:+/-ms] metadata tag
    var offsetMs = 0L
    for (rawLine in rawLines) {
      val trimmed = rawLine.trim()
      val offsetMatch = OFFSET_TAG_REGEX.matchEntire(trimmed)
      if (offsetMatch != null) {
        offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
        break
      }
    }

    // Pass 2: parse all timestamped lines
    val parsedLines = mutableListOf<LrcLine>()
    var foundAnyTimestamp = false

    for (rawLine in rawLines) {
      val trimmed = rawLine.trim()
      if (trimmed.isEmpty()) continue

      val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
      if (matches.isEmpty()) continue

      foundAnyTimestamp = true
      val lyricText = TIMESTAMP_REGEX.replace(trimmed, "").trim()
      if (lyricText.isEmpty()) continue

      for (match in matches) {
        val rawTimeMs = matchToMillis(match) ?: continue
        val effectiveTimeMs = (rawTimeMs - offsetMs).coerceAtLeast(0L)
        parsedLines += LrcLine(timeMs = effectiveTimeMs, text = lyricText)
      }
    }

    if (foundAnyTimestamp && parsedLines.isNotEmpty()) {
      val sorted = parsedLines.sortedBy { it.timeMs }
      val plain = sorted.joinToString("\n") { it.text }
      return ParsedLyrics(
        lines = sorted,
        plainText = plain,
        isSynced = true,
        offsetMs = offsetMs
      )
    }

    // Fallback: Plain lyrics (no usable synced lines)
    val cleanedPlain = normalized.trim()
    return ParsedLyrics(
      lines = emptyList(),
      plainText = cleanedPlain,
      isSynced = false,
      offsetMs = 0L
    )
  }

  /**
   * Finds the index of the active lyric line for [positionMs] using O(log n) binary search.
   *
   * Returns `-1` when [lines] is empty or playback hasn't reached the first timestamp yet.
   */
  fun findActiveLineIndex(lines: List<LrcLine>, positionMs: Long): Int {
    if (lines.isEmpty() || positionMs < lines.first().timeMs) return -1

    var low = 0
    var high = lines.lastIndex
    var active = 0

    while (low <= high) {
      val mid = (low + high) ushr 1
      if (lines[mid].timeMs <= positionMs) {
        active = mid
        low = mid + 1
      } else {
        high = mid - 1
      }
    }
    return active
  }

  /**
   * Returns a copy of [rawLrc] with its global `[offset:+/-ms]` tag updated to [offsetMs]
   * (clamped to ±[MAX_OFFSET_MS]). When [offsetMs] is `0L`, any existing `[offset:...]` tag is removed.
   *
   * Per the LRC specification:
   * - Positive offset (`+ms`) shifts lyrics **earlier** (use when lyrics lag behind vocals).
   * - Negative offset (`-ms`) shifts lyrics **later** (use when lyrics appear ahead of vocals).
   */
  fun withOffset(rawLrc: String, offsetMs: Long): String {
    val clamped = offsetMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
    val normalized = rawLrc.replace("\r\n", "\n").replace('\r', '\n')
    val bodyLines = normalized
      .split('\n')
      .filterNot { OFFSET_TAG_REGEX.matches(it.trim()) }
    val body = bodyLines.joinToString("\n").trimStart('\n')
    if (clamped == 0L) return body
    val sign = if (clamped > 0L) "+" else ""
    return "[offset:$sign$clamped]\n$body"
  }

  /**
   * Formats a millisecond offset for compact UI badges (e.g. `0.0s`, `+1.2s`, `-0.6s`).
   */
  fun formatOffsetSeconds(offsetMs: Long): String {
    if (offsetMs == 0L) return "0.0s"
    val tenths = kotlin.math.round(offsetMs / 100.0).toLong()
    val sign = if (tenths > 0L) "+" else if (tenths < 0L) "-" else ""
    val absTenths = kotlin.math.abs(tenths)
    val whole = absTenths / 10L
    val frac = absTenths % 10L
    return "$sign$whole.${frac}s"
  }

  private fun matchToMillis(match: MatchResult): Long? {
    val minutes = match.groupValues[1].toLongOrNull() ?: return null
    val seconds = match.groupValues[2].toLongOrNull() ?: return null
    val fraction = match.groupValues[3]
    val millis = when (fraction.length) {
      0 -> 0L
      1 -> (fraction.toLongOrNull() ?: return null) * 100L
      2 -> (fraction.toLongOrNull() ?: return null) * 10L
      else -> fraction.take(3).toLongOrNull() ?: return null
    }
    return minutes * 60_000L + seconds * 1_000L + millis
  }
}
