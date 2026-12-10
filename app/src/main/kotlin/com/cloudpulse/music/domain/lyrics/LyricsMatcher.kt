package com.cloudpulse.music.domain.lyrics

import java.text.Normalizer
import kotlin.math.abs

enum class LyricsLanguageHint(
  val shortLabel: String,
  val promptInstruction: String
) {
  AUTO(
    shortLabel = "Tự động",
    promptInstruction = ""
  ),
  VIETNAMESE(
    shortLabel = "Nhạc Việt",
    promptInstruction = "LANGUAGE HINT: Vietnamese (Nhạc Việt). Transcribe vocals in Vietnamese with accurate diacritics and identify the original Vietnamese song."
  ),
  ENGLISH(
    shortLabel = "Nhạc Anh",
    promptInstruction = "LANGUAGE HINT: English (Nhạc Anh / US-UK). Transcribe vocals in English and identify the original English song."
  ),
  CHINESE(
    shortLabel = "Nhạc Hoa",
    promptInstruction = "LANGUAGE HINT: Chinese (Mandarin or Cantonese — Nhạc Hoa). Transcribe vocals in Chinese characters and identify the original Chinese song title and singer."
  ),
  KOREAN(
    shortLabel = "Nhạc Hàn",
    promptInstruction = "LANGUAGE HINT: Korean (K-Pop / Nhạc Hàn). Transcribe vocals in Korean and identify the original Korean song."
  ),
  JAPANESE(
    shortLabel = "Nhạc Nhật",
    promptInstruction = "LANGUAGE HINT: Japanese (J-Pop / Nhạc Nhật). Transcribe vocals in Japanese and identify the original Japanese song."
  );

  /**
   * Computes a lightweight script-match bonus/penalty for LRCLIB search candidates so results
   * matching the user's selected language rise to the top.
   */
  fun scoreCandidateLanguage(title: String?, lyricsSample: String?): Int {
    if (this == AUTO) return 0
    val sample = "${title.orEmpty()} ${lyricsSample.orEmpty().take(300)}"
    if (sample.isBlank()) return 0

    val hasVietnameseDiacritics = VIETNAMESE_SPECIFIC_REGEX.containsMatchIn(sample)
    val hasCjk = CJK_REGEX.containsMatchIn(sample)
    val hasHangul = HANGUL_REGEX.containsMatchIn(sample)
    val hasKana = KANA_REGEX.containsMatchIn(sample)
    val hasLatinLetters = sample.any { it in 'a'..'z' || it in 'A'..'Z' }

    return when (this) {
      VIETNAMESE -> when {
        hasVietnameseDiacritics -> 45
        hasCjk || hasHangul || hasKana -> -45
        else -> 0
      }
      ENGLISH -> when {
        hasCjk || hasHangul || hasKana || hasVietnameseDiacritics -> -45
        hasLatinLetters -> 30
        else -> 0
      }
      CHINESE -> when {
        hasCjk && !hasKana && !hasHangul -> 45
        hasVietnameseDiacritics || hasHangul -> -40
        else -> -15
      }
      KOREAN -> when {
        hasHangul -> 45
        hasVietnameseDiacritics || (hasCjk && !hasHangul) -> -40
        else -> -15
      }
      JAPANESE -> when {
        hasKana -> 45
        hasCjk && !hasHangul -> 25
        hasVietnameseDiacritics || hasHangul -> -40
        else -> -15
      }
      AUTO -> 0
    }
  }

  companion object {
    private val VIETNAMESE_SPECIFIC_REGEX = Regex("[ăâđêôơưĂÂĐÊÔƠƯáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ]")
    private val CJK_REGEX = Regex("[\\u4E00-\\u9FFF]")
    private val HANGUL_REGEX = Regex("[\\uAC00-\\uD7AF\\u1100-\\u11FF]")
    private val KANA_REGEX = Regex("[\\u3040-\\u30FF]")
  }
}

/**
 * Pure-Kotlin helpers to clean noisy cloud filenames, detect generic untagged tracks
 * (`AudioTrack 02`, `Track 01`), and strictly score LRCLIB / artwork search candidates
 * so wrong covers, remixes, or mismatched languages are never attached automatically.
 */
object LyricsMatcher {

  private val GENERIC_TITLE_REGEX = Regex(
    """^(?:audio\s*[-_ ]*track|cd\s*[-_ ]*track|track|audio|recording|song|music|file|untitled|unknown|voice|record|clip|sound)\s*[-_# .]*\d*\s*$""",
    RegexOption.IGNORE_CASE
  )
  private val PURE_NUMBER_REGEX = Regex("""^\d{1,4}$""")
  private val AUDIO_EXT_REGEX = Regex("""\.(mp3|flac|m4a|ogg|wav|opus|aac)$""", RegexOption.IGNORE_CASE)
  private val LEADING_TRACK_NO_REGEX = Regex("""^\d{1,3}\s*[-._)]\s*""")
  private val LEADING_COMPILATION_PREFIX_REGEX = Regex(
    """^(?:various(?:\s+artists?)?|v\.?a\.?|cd\s*\d+|disc\s*\d+|disk\s*\d+)\s*[-_.:|]+\s*""",
    RegexOption.IGNORE_CASE
  )
  private val NUMERIC_ONLY_ARTIST_REGEX = Regex("""^(?:track\s*)?\d{1,3}$""", RegexOption.IGNORE_CASE)
  private val NOISE_BRACKETS_REGEX = Regex(
    """\s*[\[(](?:official|mv|music video|lyric video|lyrics|audio|hq|hd|flac|320\s*kbps|256\s*kbps|128\s*kbps|lossless|remaster(?:ed)?|demo https|high quality|m4a|mp3|wav)[^)\]]*[\])]""",
    RegexOption.IGNORE_CASE
  )
  private val FEAT_SUFFIX_REGEX = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
  private val COMBINING_MARKS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
  private val NON_ALNUM_REGEX = Regex("""[^a-z0-9\s]""")

  /**
   * Strips file extensions, leading track numbers (`01.`, `02_`), underscores,
   * bitrate/format tags (`[FLAC]`, `(320kbps)`), and `feat.` suffixes.
   */
  fun cleanTrackTitleForSearch(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    return raw
      .trim()
      .let { AUDIO_EXT_REGEX.replace(it, "") }
      .let { LEADING_TRACK_NO_REGEX.replace(it, "") }
      .let { LEADING_COMPILATION_PREFIX_REGEX.replace(it, "") }
      .let { LEADING_TRACK_NO_REGEX.replace(it, "") }
      .replace('_', ' ')
      .let { NOISE_BRACKETS_REGEX.replace(it, "") }
      .let { FEAT_SUFFIX_REGEX.replace(it, "") }
      .replace(Regex("""\s+"""), " ")
      .trim()
  }

  /**
   * Local zero-token smart splitter for combined filenames such as
   * `"01. Khánh Ly - Diễm Xưa [FLAC]"` or `"Diễm Xưa - Khánh Ly"`.
   * Returns ordered `(title, artist)` candidate pairs to try on LRCLIB before invoking AI.
   */
  fun extractTitleAndArtistCandidates(
    rawTitle: String?,
    rawArtist: String? = null
  ): List<Pair<String, String>> {
    val cleaned = cleanTrackTitleForSearch(rawTitle)
    if (cleaned.isBlank()) return emptyList()

    val cleanArtist = rawArtist?.trim().orEmpty().takeUnless {
      it.lowercase() in setOf(
        "unknown artist",
        "nghệ sĩ chưa rõ",
        "google drive",
        "google drive (chia sẻ)",
        "nguồn trực tuyến",
        "various",
        "various artists",
        "va"
      ) || NUMERIC_ONLY_ARTIST_REGEX.matches(it)
    }.orEmpty()

    val result = linkedSetOf<Pair<String, String>>()
    val separatorRegex = Regex("""\s+[-–—|]\s+""")
    val parts = cleaned.split(separatorRegex).map { it.trim() }.filter { it.isNotBlank() }

    if (parts.size == 2) {
      val left = parts[0]
      val right = parts[1]
      if (cleanArtist.isNotBlank()) {
        val normArtist = normalizeForMatch(cleanArtist)
        when {
          normalizeForMatch(left).contains(normArtist) || normArtist.contains(normalizeForMatch(left)) -> {
            result.add(right to cleanArtist)
          }
          normalizeForMatch(right).contains(normArtist) || normArtist.contains(normalizeForMatch(right)) -> {
            result.add(left to cleanArtist)
          }
          else -> {
            result.add(cleaned to cleanArtist)
            result.add(right to left)
            result.add(left to right)
          }
        }
      } else {
        // Common Vietnamese & international convention: "Title - Artist" and "Artist - Title"
        result.add(left to right)
        result.add(right to left)
      }
    } else if (rawTitle != null) {
      // Handle double-space separated rip names like "Various_My Linh  Chi Toi"
      val preCollapsed = rawTitle
        .trim()
        .let { AUDIO_EXT_REGEX.replace(it, "") }
        .let { LEADING_TRACK_NO_REGEX.replace(it, "") }
        .let { LEADING_COMPILATION_PREFIX_REGEX.replace(it, "") }
        .replace('_', ' ')
        .let { NOISE_BRACKETS_REGEX.replace(it, "") }
        .trim()
      val wideSpaceParts = preCollapsed
        .split(Regex("""\s{2,}"""))
        .map { it.trim() }
        .filter { it.isNotBlank() }
      if (wideSpaceParts.size == 2) {
        val first = wideSpaceParts[0]
        val second = wideSpaceParts[1]
        result.add(second to first)
        result.add(first to second)
      }
    }

    result.add(cleaned to cleanArtist)
    return result.toList()
  }

  /**
   * Returns `true` when [title] looks like an untagged CD rip or generic filename
   * (e.g., `AudioTrack 02`, `Track 01`, `02`, `Untitled`) rather than a real song name.
   */
  fun isGenericTrackTitle(title: String?): Boolean {
    val clean = title?.trim().orEmpty()
    if (clean.isEmpty()) return true
    val withoutExt = AUDIO_EXT_REGEX.replace(clean, "").replace('_', ' ').trim()
    if (withoutExt.isEmpty()) return true
    return GENERIC_TITLE_REGEX.matches(withoutExt) || PURE_NUMBER_REGEX.matches(withoutExt)
  }

  /**
   * Normalizes text for resilient matching: lowercases, strips accents/diacritics,
   * replaces `đ -> d`, and removes punctuation.
   */
  fun normalizeForMatch(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    val decomposed = Normalizer.normalize(raw.trim().lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
    val ascii = COMBINING_MARKS_REGEX.replace(decomposed, "")
    return NON_ALNUM_REGEX.replace(ascii, " ").replace(Regex("""\s+"""), " ").trim()
  }

  /**
   * Strictly scores how well a search candidate matches the requested track.
   * Returns `-1` when the candidate is unrelated, has excessive duration mismatch,
   * or clearly belongs to a different song/language and must be rejected.
   */
  fun scoreCandidate(
    queryTitle: String,
    queryArtist: String,
    durationSec: Int?,
    candidateTitle: String?,
    candidateArtist: String?,
    candidateDurationSec: Double?,
    hasSyncedLyrics: Boolean
  ): Int {
    val cleanedQueryTitle = cleanTrackTitleForSearch(queryTitle)
    val normQueryTitle = normalizeForMatch(cleanedQueryTitle)
    val normCandTitle = normalizeForMatch(cleanTrackTitleForSearch(candidateTitle))
    if (normQueryTitle.isBlank() || normCandTitle.isBlank()) return -1

    val queryTokens = normQueryTitle.split(' ').filter { it.length >= 2 || normQueryTitle.length <= 3 }.toSet()
    val candTokens = normCandTitle.split(' ').filter { it.length >= 2 || normCandTitle.length <= 3 }.toSet()
    if (queryTokens.isEmpty() || candTokens.isEmpty()) return -1

    val exactTitle = normQueryTitle == normCandTitle
    val containsTitle = normQueryTitle.length >= 4 &&
      (normCandTitle.contains(normQueryTitle) || normQueryTitle.contains(normCandTitle))

    val sharedTokens = queryTokens.intersect(candTokens).size
    val queryRecall = sharedTokens.toDouble() / queryTokens.size.toDouble()
    val candPrecision = sharedTokens.toDouble() / candTokens.size.toDouble()

    if (!exactTitle && !containsTitle && (queryRecall < 0.6 || candPrecision < 0.45)) {
      return -1
    }

    // Strict duration guardrail: reject wildly different lengths when known
    val durationDiffSec = if (
      durationSec != null && durationSec > 0 &&
      candidateDurationSec != null && candidateDurationSec > 0.0
    ) {
      abs(candidateDurationSec - durationSec)
    } else {
      null
    }

    val normQueryArtist = normalizeForMatch(queryArtist)
    val normCandArtist = normalizeForMatch(candidateArtist)
    val hasKnownArtist = normQueryArtist.isNotBlank() && normCandArtist.isNotBlank()

    if (durationDiffSec != null && durationDiffSec > 45.0) {
      return -1
    }

    var score = 0
    if (exactTitle) score += 110
    else if (containsTitle) score += 65
    score += (queryRecall * 40).toInt()
    score += (candPrecision * 25).toInt()

    // Artist verification
    if (hasKnownArtist) {
      val exactOrContainsArtist =
        normCandArtist.contains(normQueryArtist) || normQueryArtist.contains(normCandArtist)
      val artistQueryTokens = normQueryArtist.split(' ').filter { it.length >= 2 }.toSet()
      val artistCandTokens = normCandArtist.split(' ').filter { it.length >= 2 }.toSet()
      val artistShared = artistQueryTokens.intersect(artistCandTokens).size

      when {
        exactOrContainsArtist -> score += 55
        artistShared > 0 -> score += 25
        else -> {
          // Different artist than requested -> strong penalty so covers/wrong songs don't auto-attach
          score -= 55
        }
      }
    } else {
      // Without artist, demand stronger title match and closer duration
      if (!exactTitle && queryRecall < 0.75) {
        score -= 35
      }
    }

    if (durationDiffSec != null) {
      when {
        durationDiffSec <= 5.0 -> score += 45
        durationDiffSec <= 15.0 -> score += 25
        durationDiffSec <= 25.0 -> score += 0
        else -> score -= 35
      }
    }

    if (hasSyncedLyrics) {
      score += 20
    }

    return score
  }
}
