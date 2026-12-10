package com.cloudpulse.music.domain.metadata

/**
 * User-entered track metadata from the "Chỉnh sửa thông tin" editor.
 */
data class TrackMetadataEdit(
  val title: String,
  val artist: String,
  val album: String,
  val genre: String = "",
  val artworkUrl: String = ""
)

/** Normalized, validated metadata ready to be written to Room DB. */
data class NormalizedTrackMetadata(
  val title: String,
  val artist: String,
  val album: String,
  val genre: String?,
  val artworkUrl: String?
)

sealed class MetadataValidationResult {
  data class Valid(val metadata: NormalizedTrackMetadata) : MetadataValidationResult()
  data class Invalid(val errors: Map<MetadataField, String>) : MetadataValidationResult()
}

enum class MetadataField { TITLE, ARTIST, ALBUM, GENRE, ARTWORK_URL }

object TrackMetadataValidator {
  const val DEFAULT_ARTIST = "Nghệ sĩ chưa rõ"
  const val DEFAULT_ALBUM = "Album chưa rõ"
  const val MAX_TITLE_LENGTH = 200
  const val MAX_FIELD_LENGTH = 120

  private val WHITESPACE_REGEX = Regex("\\s+")

  fun collapseWhitespace(value: String): String = value.trim().replace(WHITESPACE_REGEX, " ")

  /**
   * Normalizes an artwork URL:
   * - blank -> `null` (keep / clear artwork)
   * - `//host/path` -> `https://host/path`
   * - `www.host/path` or `host.tld/path` without scheme -> `https://...`
   * - `http://` is upgraded to `https://` for known HTTPS-capable CDNs (mzstatic, googleusercontent)
   * - `content://` and `file://` local URIs are allowed (picked from device)
   * Returns `Result.failure` for unsupported schemes or malformed values.
   */
  fun normalizeArtworkUrl(raw: String): Result<String?> {
    val value = raw.trim()
    if (value.isEmpty()) return Result.success(null)
    if (value.any { it.isWhitespace() }) {
      return Result.failure(IllegalArgumentException("URL ảnh bìa không được chứa khoảng trắng"))
    }

    val lower = value.lowercase()
    val normalized = when {
      lower.startsWith("https://") -> value
      lower.startsWith("http://") -> {
        val hostPart = lower.removePrefix("http://")
        if (hostPart.contains("mzstatic.com") || hostPart.contains("googleusercontent.com")) {
          "https://" + value.substring("http://".length)
        } else {
          value
        }
      }
      lower.startsWith("content://") || lower.startsWith("file://") -> value
      value.startsWith("//") -> "https:$value"
      lower.contains("://") -> {
        return Result.failure(IllegalArgumentException("Chỉ hỗ trợ URL ảnh bìa dạng http(s)://"))
      }
      lower.substringBefore('/').contains('.') -> "https://$value"
      else -> return Result.failure(IllegalArgumentException("URL ảnh bìa không hợp lệ"))
    }

    val host = normalized.substringAfter("://").substringBefore('/').substringBefore('?')
    val isLocal = normalized.startsWith("content://", ignoreCase = true) ||
      normalized.startsWith("file://", ignoreCase = true)
    if (!isLocal && (host.isBlank() || !host.contains('.'))) {
      return Result.failure(IllegalArgumentException("URL ảnh bìa thiếu tên miền hợp lệ"))
    }
    return Result.success(normalized)
  }

  fun validate(edit: TrackMetadataEdit): MetadataValidationResult {
    val errors = linkedMapOf<MetadataField, String>()

    val title = collapseWhitespace(edit.title)
    if (title.isEmpty()) {
      errors[MetadataField.TITLE] = "Tên bài hát không được để trống"
    } else if (title.length > MAX_TITLE_LENGTH) {
      errors[MetadataField.TITLE] = "Tên bài hát tối đa $MAX_TITLE_LENGTH ký tự"
    }

    val artist = collapseWhitespace(edit.artist)
    if (artist.length > MAX_FIELD_LENGTH) errors[MetadataField.ARTIST] = "Tên ca sĩ tối đa $MAX_FIELD_LENGTH ký tự"

    val album = collapseWhitespace(edit.album)
    if (album.length > MAX_FIELD_LENGTH) errors[MetadataField.ALBUM] = "Tên album tối đa $MAX_FIELD_LENGTH ký tự"

    val genre = collapseWhitespace(edit.genre)
    if (genre.length > MAX_FIELD_LENGTH) errors[MetadataField.GENRE] = "Thể loại tối đa $MAX_FIELD_LENGTH ký tự"

    val artworkResult = normalizeArtworkUrl(edit.artworkUrl)
    artworkResult.exceptionOrNull()?.let { errors[MetadataField.ARTWORK_URL] = it.message ?: "URL ảnh bìa không hợp lệ" }

    if (errors.isNotEmpty()) return MetadataValidationResult.Invalid(errors)

    return MetadataValidationResult.Valid(
      NormalizedTrackMetadata(
        title = title,
        artist = artist.ifEmpty { DEFAULT_ARTIST },
        album = album.ifEmpty { DEFAULT_ALBUM },
        genre = genre.ifEmpty { null },
        artworkUrl = artworkResult.getOrNull()
      )
    )
  }
}
