package com.cloudpulse.music.domain.lyrics

data class LyricsSourceInfo(
  val origin: String,
  val matchedTitle: String? = null,
  val matchedArtist: String? = null
) {
  val isStudioLocked: Boolean
    get() = origin.equals("studio_locked", ignoreCase = true)

  val displayOrigin: String
    get() = when (origin) {
      "studio_locked" -> "🔒 Studio"
      "youtube_captions" -> "Phụ đề YouTube"
      "youtube_captions_auto" -> "Phụ đề YouTube (Tự động)"
      "lrclib" -> "LRCLIB"
      "user_picked" -> "Đã chọn chuẩn"
      "ai_fingerprint" -> "AI / Sóng âm"
      "manual" -> "Tự nhập"
      "sidecar_lrc" -> "File .lrc"
      "flac_vorbis", "id3_uslt", "embedded" -> "Nhúng trong file"
      else -> "Đã lưu"
    }

  val hasMatchedTitle: Boolean
    get() = !matchedTitle.isNullOrBlank() && !LyricsMatcher.isGenericTrackTitle(matchedTitle)

  fun differsFrom(currentTitle: String, currentArtist: String): Boolean {
    if (!hasMatchedTitle) return false
    val normNewTitle = LyricsMatcher.normalizeForMatch(matchedTitle)
    val normCurTitle = LyricsMatcher.normalizeForMatch(currentTitle)
    if (normNewTitle.isNotBlank() && normNewTitle != normCurTitle) return true

    val normNewArtist = LyricsMatcher.normalizeForMatch(matchedArtist)
    val normCurArtist = LyricsMatcher.normalizeForMatch(currentArtist)
    return normNewArtist.isNotBlank() && normNewArtist != normCurArtist
  }
}

/**
 * Pure-Kotlin encoder/decoder packing matched `(origin, title, artist)` into the existing
 * `track_lyrics.source` column without requiring a Room schema migration, with fallback
 * extraction from `.lrc` `[ti:...]` / `[ar:...]` tags.
 */
object LyricsSourceMeta {
  private const val SEP = "\u001F"
  private val TI_TAG_REGEX = Regex("""(?im)^\[ti:([^\]]+)\]""")
  private val AR_TAG_REGEX = Regex("""(?im)^\[ar:([^\]]+)\]""")

  fun encode(origin: String, matchedTitle: String?, matchedArtist: String?): String {
    val cleanOrigin = origin.trim().ifBlank { "lrclib" }
    val title = matchedTitle?.replace(SEP, " ")?.trim().orEmpty()
    val artist = matchedArtist?.replace(SEP, " ")?.trim().orEmpty()
    if (title.isEmpty() && artist.isEmpty()) return cleanOrigin
    return "$cleanOrigin$SEP$title$SEP$artist"
  }

  fun decode(rawSource: String?, rawSyncedLrc: String? = null): LyricsSourceInfo {
    val raw = rawSource?.trim().orEmpty()
    if (raw.contains(SEP)) {
      val parts = raw.split(SEP)
      val origin = parts.getOrNull(0)?.trim().orEmpty().ifBlank { "lrclib" }
      val title = parts.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
      val artist = parts.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }
      if (title != null || artist != null) {
        return LyricsSourceInfo(origin = origin, matchedTitle = title, matchedArtist = artist)
      }
    }

    val lrc = rawSyncedLrc.orEmpty()
    val lrcTitle = TI_TAG_REGEX.find(lrc)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    val lrcArtist = AR_TAG_REGEX.find(lrc)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    return LyricsSourceInfo(
      origin = raw.ifBlank { "lrclib" },
      matchedTitle = lrcTitle,
      matchedArtist = lrcArtist
    )
  }
}
