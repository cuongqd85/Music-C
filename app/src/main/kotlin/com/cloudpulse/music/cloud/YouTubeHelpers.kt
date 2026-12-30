package com.cloudpulse.music.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.util.Locale

/**
 * Pure-Kotlin URI codec for YouTube virtual stream URIs stored in `TrackEntity.remoteFileId`:
 * - `youtube://<videoId>` -> resolved dynamically to the highest-quality audio stream at playback time
 *   so saved tracks never break when YouTube's ~6h signed stream URLs expire.
 */
object YouTubeUriCodec {
  const val SCHEME_YOUTUBE = "youtube"
  private val VIDEO_ID_REGEX = Regex("""^[A-Za-z0-9_-]{11}$""")

  fun buildVideoUri(videoId: String): String = "$SCHEME_YOUTUBE://${videoId.trim()}"

  fun isYouTubeUri(raw: String?): Boolean =
    raw?.trim()?.startsWith("$SCHEME_YOUTUBE://", ignoreCase = true) == true

  fun parseVideoId(uriOrUrl: String?): String? {
    val clean = uriOrUrl?.trim().orEmpty()
    if (clean.isEmpty()) return null
    if (clean.startsWith("$SCHEME_YOUTUBE://", ignoreCase = true)) {
      val id = clean.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').trim()
      return id.takeIf { VIDEO_ID_REGEX.matches(it) }
    }
    if (VIDEO_ID_REGEX.matches(clean)) return clean
    return ShareLinkResolver.resolve(clean).getOrNull()
      ?.takeIf { it.source == ShareLinkSource.YOUTUBE_VIDEO }
      ?.remoteFileId
  }

  fun buildWatchUrl(videoId: String): String = "https://www.youtube.com/watch?v=${videoId.trim()}"
}

/**
 * Pure-Kotlin descriptor for a candidate YouTube audio-only stream (unit-testable without NewPipe objects).
 */
data class YouTubeAudioCandidate(
  val url: String,
  val mimeType: String,
  val bitrateKbps: Int,
  val itag: Int = -1,
  val codec: String = "",
  val isProgressive: Boolean = true,
  val isOriginalTrack: Boolean = true,
  val isDubbedOrDescriptive: Boolean = false
)

data class SelectedYouTubeAudio(
  val url: String,
  val mimeType: String,
  val bitrateKbps: Int,
  val sampleRateHz: Int,
  val itag: Int,
  val qualityLabel: String
)

/**
 * Selects the highest-perceived-quality audio-only stream from YouTube candidates:
 * - Strongly prefers original audio track over AI-dubbed / descriptive tracks
 * - Strongly prefers progressive HTTP streams for instant seeking with Media3 Range requests
 * - Ranks Opus (itag 774 / 251) above AAC 128k (itag 140), while letting AAC 256k (itag 141) compete fairly
 */
object YouTubeAudioSelector {
  fun selectBest(candidates: List<YouTubeAudioCandidate>): SelectedYouTubeAudio? {
    val valid = candidates.filter { it.url.startsWith("http://", ignoreCase = true) || it.url.startsWith("https://", ignoreCase = true) }
    if (valid.isEmpty()) return null

    val best = valid.maxByOrNull { scoreCandidate(it) } ?: return null
    val cleanMime = normalizeAudioMime(best.mimeType, best.codec, best.itag)
    val effectiveBitrate = inferBitrateKbps(best)
    val sampleRate = inferSampleRateHz(cleanMime, best.itag)
    val codecLabel = when {
      cleanMime.contains("opus", ignoreCase = true) || best.codec.contains("opus", ignoreCase = true) || best.itag in setOf(249, 250, 251, 774) -> "Opus"
      cleanMime.contains("mp4", ignoreCase = true) || cleanMime.contains("aac", ignoreCase = true) || best.itag in setOf(139, 140, 141) -> "AAC"
      cleanMime.contains("vorbis", ignoreCase = true) -> "Vorbis"
      else -> "Audio"
    }
    return SelectedYouTubeAudio(
      url = best.url,
      mimeType = cleanMime,
      bitrateKbps = effectiveBitrate,
      sampleRateHz = sampleRate,
      itag = best.itag,
      qualityLabel = "YouTube $codecLabel ${effectiveBitrate}kbps"
    )
  }

  internal fun scoreCandidate(c: YouTubeAudioCandidate): Int {
    var score = inferBitrateKbps(c)
    val mimeLow = c.mimeType.lowercase(Locale.ROOT)
    val codecLow = c.codec.lowercase(Locale.ROOT)

    val isOpus = mimeLow.contains("opus") || codecLow.contains("opus") || c.itag in setOf(249, 250, 251, 774)
    val isAac = mimeLow.contains("mp4") || mimeLow.contains("m4a") || mimeLow.contains("aac") || codecLow.contains("mp4a") || c.itag in setOf(139, 140, 141)

    // Perceptual efficiency bonus: Opus 160kbps (251) perceptually outperforms AAC 128kbps (140)
    score += when {
      isOpus -> 110
      isAac -> 40
      mimeLow.contains("webm") || mimeLow.contains("ogg") -> 25
      else -> 0
    }

    // Known high-tier YouTube audio itags
    when (c.itag) {
      774 -> score += 80  // Opus 256kbps (YouTube Music High)
      141 -> score += 60  // AAC-LC 256kbps
      251 -> score += 35  // Opus ~160kbps VBR 48kHz (highest free public tier)
      140 -> score += 15  // AAC-LC 128kbps 44.1kHz
    }

    // Progressive HTTP streams support Range seeking cleanly in ExoPlayer & OfflineDownloadWorker
    if (c.isProgressive) score += 1_000

    // Never accidentally pick an AI-dubbed / audio-description track over original music
    if (c.isOriginalTrack) score += 5_000
    if (c.isDubbedOrDescriptive) score -= 5_000

    return score
  }

  private fun inferBitrateKbps(c: YouTubeAudioCandidate): Int {
    if (c.bitrateKbps > 0) return c.bitrateKbps
    return when (c.itag) {
      774, 141 -> 256
      251 -> 160
      140 -> 128
      250 -> 70
      249, 139 -> 50
      else -> 128
    }
  }

  private fun inferSampleRateHz(mimeType: String, itag: Int): Int {
    return if (mimeType.contains("opus", ignoreCase = true) || mimeType.contains("webm", ignoreCase = true) || itag in setOf(249, 250, 251, 774)) {
      48_000
    } else {
      44_100
    }
  }

  private fun normalizeAudioMime(mimeType: String, codec: String, itag: Int): String {
    val base = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
    return when {
      base == "audio/webm" || base == "audio/opus" || codec.contains("opus", ignoreCase = true) || itag in setOf(249, 250, 251, 774) -> "audio/webm; codecs=opus"
      base == "audio/mp4" || base == "audio/m4a" || base == "audio/x-m4a" || codec.contains("mp4a", ignoreCase = true) || itag in setOf(139, 140, 141) -> "audio/mp4"
      base.startsWith("audio/") -> base
      else -> "audio/mp4"
    }
  }
}

/**
 * Cleans noisy YouTube titles and channel names so tracks display cleanly in Library
 * and match accurately on LRCLIB when captions are unavailable.
 */
object YouTubeMetadataCleaner {
  private val BRACKET_NOISE_REGEX = Regex(
    """\s*[\(\[\{【][^)\]}】]*(?:official|music\s*video|lyric|lyrics|mv|m/v|audio|visualizer|4k|8k|hd|full\s*hd|remaster(?:ed)?|live|prod\.|ft\.|feat\.|karaoke|beat|hq|lossless|video|clip|shorts|sub|vietsub|engsub|color\s*coded)[^)\]}】]*[\)\]\}】]""",
    RegexOption.IGNORE_CASE
  )
  private val TRAILING_PIPE_NOISE_REGEX = Regex(
    """\s*\|\s*(?:official|mv|music|lyrics?|4k|hd|vietsub|engsub|live|audio).*$""",
    RegexOption.IGNORE_CASE
  )
  private val TRAILING_MV_REGEX = Regex("""\s+(?:official\s+)?(?:m/?v|music\s+video|lyric\s+video|lyrics|official\s+audio)\s*$""", RegexOption.IGNORE_CASE)
  private val MULTI_SPACE_REGEX = Regex("""\s+""")
  private val DASH_SPLIT_REGEX = Regex("""\s+[-–—]\s+""")

  fun cleanChannelName(rawChannel: String?): String {
    val cleaned = rawChannel?.trim().orEmpty()
      .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""\s+Official$""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""\s+Channel$""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""VEVO$"""), "")
      .trim()
    return cleaned.ifBlank { "YouTube" }
  }

  /**
   * Returns `(artist, title)` cleaned from a YouTube video title and uploader channel name.
   */
  fun cleanTitleAndArtist(rawTitle: String, rawChannel: String?): Pair<String, String> {
    val cleanChannel = cleanChannelName(rawChannel)
    var cleaned = rawTitle.trim()
      .replace(BRACKET_NOISE_REGEX, " ")
      .replace(TRAILING_PIPE_NOISE_REGEX, "")
      .replace(TRAILING_MV_REGEX, "")
      .replace(MULTI_SPACE_REGEX, " ")
      .trim()
      .trim('-', '–', '—', '|', '•', ' ')

    if (cleaned.isBlank()) {
      cleaned = rawTitle.trim().ifBlank { "YouTube Audio" }
    }

    // Split "Artist - Song Title" when both halves look meaningful
    val dashParts = DASH_SPLIT_REGEX.split(cleaned, limit = 2)
    if (dashParts.size == 2) {
      val left = dashParts[0].trim()
      val right = dashParts[1].trim()
      if (left.length in 2..60 && right.length >= 2) {
        return left to right
      }
    }

    // Fallback: split by pipe `Song Title | Artist` or `Artist | Song Title`
    if (cleaned.contains(" | ")) {
      val firstSegment = cleaned.substringBefore(" | ").trim()
      if (firstSegment.length >= 2) {
        cleaned = firstSegment
      }
    }

    return cleanChannel to cleaned
  }
}

/**
 * Pure-Kotlin descriptor for a candidate YouTube subtitle/caption track.
 */
data class YouTubeCaptionCandidate(
  val url: String,
  val languageTag: String,
  val displayName: String,
  val isAutoGenerated: Boolean,
  val formatSuffix: String = ""
)

/**
 * Selects the best YouTube subtitle track and converts TTML / XML / WebVTT / SRT / JSON3
 * into clean synced `.lrc` text (`[mm:ss.xx]line`).
 */
object YouTubeSubtitleConverter {
  private val json = Json { ignoreUnknownKeys = true }

  private val XML_P_TAG_REGEX = Regex(
    """<p\b([^>]*)>(.*?)</p>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
  )
  private val XML_TEXT_TAG_REGEX = Regex(
    """<text\b([^>]*)>(.*?)</text>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
  )
  private val ATTR_BEGIN_REGEX = Regex("""\b(?:begin|t)\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
  private val ATTR_START_REGEX = Regex("""\bstart\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
  private val VTT_CUE_TIME_REGEX = Regex("""^(?:(\d{1,2}):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->""")
  private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
  private val NOISE_ONLY_REGEX = Regex(
    """^[\[\(\{♪♫🎵🎶\s]*(?:music|âm nhạc|nhạc|instrumental|applause|vỗ tay|cheering|laughter|tiếng cười|singing|hát)?[\]\)\}♪♫🎵🎶\s]*$""",
    RegexOption.IGNORE_CASE
  )

  /**
   * Ranks available subtitle tracks so manual lyrics captions (especially Vietnamese / English)
   * always beat auto-generated ASR captions.
   */
  fun selectBestCaption(
    candidates: List<YouTubeCaptionCandidate>,
    preferredLanguages: List<String> = listOf("vi", "en")
  ): YouTubeCaptionCandidate? {
    val valid = candidates.filter { it.url.startsWith("http://", ignoreCase = true) || it.url.startsWith("https://", ignoreCase = true) }
    if (valid.isEmpty()) return null

    return valid.maxByOrNull { c ->
      var score = if (!c.isAutoGenerated) 1_000 else 100
      val lang = c.languageTag.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
      val prefIdx = preferredLanguages.indexOfFirst { it.equals(lang, ignoreCase = true) }
      if (prefIdx >= 0) {
        score += (preferredLanguages.size - prefIdx) * 100
      }
      val fmt = c.formatSuffix.lowercase(Locale.ROOT)
      if (fmt in setOf("ttml", "vtt", "srv3", "xml")) score += 20
      score
    }
  }

  /**
   * Converts raw YouTube caption payload (TTML, TimedText XML, WebVTT, SRT, or JSON3)
   * into standard synced LRC text (`[mm:ss.xx]text`). Returns null if fewer than 2 lyric lines exist.
   */
  fun convertToSyncedLrc(rawPayload: String): String? {
    val trimmed = rawPayload.trim()
    if (trimmed.isEmpty()) return null

    val entries: List<Pair<Long, String>> = when {
      trimmed.startsWith("{") -> parseJson3(trimmed)
      trimmed.startsWith("WEBVTT", ignoreCase = true) || trimmed.contains("-->") -> parseVttOrSrt(trimmed)
      trimmed.contains("<p", ignoreCase = true) || trimmed.contains("<text", ignoreCase = true) -> parseXmlCaptions(trimmed)
      else -> emptyList()
    }

    val cleaned = ArrayList<Pair<Long, String>>(entries.size)
    for ((timeMs, rawLine) in entries) {
      val line = sanitizeCaptionLine(rawLine) ?: continue
      val prev = cleaned.lastOrNull()
      if (prev != null && prev.second.equals(line, ignoreCase = true) && kotlin.math.abs(timeMs - prev.first) < 1_500L) {
        continue
      }
      cleaned += timeMs.coerceAtLeast(0L) to line
    }

    if (cleaned.size < 2) return null

    return cleaned
      .sortedBy { it.first }
      .joinToString("\n") { (ms, text) -> "${formatLrcTimestamp(ms)}$text" }
  }

  private fun parseXmlCaptions(xml: String): List<Pair<Long, String>> {
    val result = mutableListOf<Pair<Long, String>>()
    XML_P_TAG_REGEX.findAll(xml).forEach { match ->
      val attrs = match.groupValues[1]
      val body = match.groupValues[2]
      val rawTime = ATTR_BEGIN_REGEX.find(attrs)?.groupValues?.getOrNull(1) ?: return@forEach
      val timeMs = parseTimeToMs(rawTime) ?: return@forEach
      result += timeMs to body
    }
    if (result.isNotEmpty()) return result

    XML_TEXT_TAG_REGEX.findAll(xml).forEach { match ->
      val attrs = match.groupValues[1]
      val body = match.groupValues[2]
      val rawStart = ATTR_START_REGEX.find(attrs)?.groupValues?.getOrNull(1) ?: return@forEach
      val timeMs = parseTimeToMs(rawStart) ?: return@forEach
      result += timeMs to body
    }
    return result
  }

  private fun parseVttOrSrt(text: String): List<Pair<Long, String>> {
    val result = mutableListOf<Pair<Long, String>>()
    val lines = text.lines()
    var i = 0
    while (i < lines.size) {
      val line = lines[i].trim()
      val match = VTT_CUE_TIME_REGEX.find(line)
      if (match != null) {
        val hours = match.groupValues[1].toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: 0L
        val seconds = match.groupValues[3].toLongOrNull() ?: 0L
        val fracRaw = match.groupValues[4].padEnd(3, '0').take(3)
        val millis = fracRaw.toLongOrNull() ?: 0L
        val startMs = ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis

        val cueLines = mutableListOf<String>()
        i++
        while (i < lines.size && lines[i].isNotBlank()) {
          cueLines += lines[i].trim()
          i++
        }
        val combined = cueLines.joinToString(" ")
        if (combined.isNotBlank()) {
          result += startMs to combined
        }
      } else {
        i++
      }
    }
    return result
  }

  private fun parseJson3(raw: String): List<Pair<Long, String>> {
    val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
    val events = root["events"]?.jsonArray ?: return emptyList()
    val result = mutableListOf<Pair<Long, String>>()
    for (ev in events) {
      val obj = ev.jsonObject
      val startMs = obj["tStartMs"]?.jsonPrimitive?.longOrNull ?: continue
      val segs = obj["segs"]?.jsonArray ?: continue
      val text = segs.mapNotNull { it.jsonObject["utf8"]?.jsonPrimitive?.content }.joinToString("")
      if (text.isNotBlank()) {
        result += startMs to text
      }
    }
    return result
  }

  internal fun parseTimeToMs(raw: String): Long? {
    val s = raw.trim()
    if (s.isEmpty()) return null
    // Pure integer ms (YouTube srv3 `t="12340"`) or decimal seconds (`start="12.34"`)
    if (s.all { it.isDigit() }) {
      val num = s.toLongOrNull() ?: return null
      return num
    }
    if (s.endsWith("s", ignoreCase = true) && !s.endsWith("ms", ignoreCase = true)) {
      val sec = s.dropLast(1).toDoubleOrNull() ?: return null
      return (sec * 1000.0).toLong()
    }
    if (s.endsWith("ms", ignoreCase = true)) {
      return s.dropLast(2).toDoubleOrNull()?.toLong()
    }
    if (!s.contains(':')) {
      val sec = s.toDoubleOrNull() ?: return null
      return (sec * 1000.0).toLong()
    }
    val parts = s.split(':')
    return when (parts.size) {
      3 -> {
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val sec = parts[2].replace(',', '.').toDoubleOrNull() ?: return null
        ((h * 3600L + m * 60L) * 1000L) + (sec * 1000.0).toLong()
      }
      2 -> {
        val m = parts[0].toLongOrNull() ?: return null
        val sec = parts[1].replace(',', '.').toDoubleOrNull() ?: return null
        (m * 60_000L) + (sec * 1000.0).toLong()
      }
      else -> null
    }
  }

  private fun sanitizeCaptionLine(raw: String): String? {
    val stripped = raw
      .replace("<br/>", " ", ignoreCase = true)
      .replace("<br />", " ", ignoreCase = true)
      .replace("<br>", " ", ignoreCase = true)
      .replace(HTML_TAG_REGEX, "")
      .let(::unescapeEntities)
      .replace('\n', ' ')
      .replace('\r', ' ')
      .replace(Regex("""\s+"""), " ")
      .trim()
      .trim('♪', '♫', ' ')
      .trim()

    if (stripped.isBlank() || NOISE_ONLY_REGEX.matches(stripped)) return null
    return stripped
  }

  private fun unescapeEntities(input: String): String =
    input
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")
      .replace("&#x27;", "'")
      .replace("&apos;", "'")
      .replace("&nbsp;", " ")

  private fun formatLrcTimestamp(timeMs: Long): String {
    val totalCentis = (timeMs.coerceAtLeast(0L) / 10L)
    val minutes = totalCentis / 6000L
    val seconds = (totalCentis / 100L) % 60L
    val centis = totalCentis % 100L
    return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
  }

  fun appendUrlParamIfXml(url: String): String {
    val uri = runCatching { URI(url) }.getOrNull() ?: return url
    val q = uri.rawQuery.orEmpty()
    if (q.contains("fmt=", ignoreCase = true)) return url
    val sep = if (q.isBlank()) "?" else "&"
    return "$url${sep}fmt=ttml"
  }
}
