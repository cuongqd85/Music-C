package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity
import java.text.Normalizer
import java.util.Locale

data class DuplicateTrackGroup(
  val albumKey: String,
  val albumName: String,
  val normalizedTitleKey: String,
  val displayTitle: String,
  /**
   * Ordered from highest quality (index 0 = recommended to keep) to lowest quality.
   */
  val tracks: List<TrackEntity>
) {
  val recommendedKeep: TrackEntity
    get() = tracks.first()

  val recommendedDelete: List<TrackEntity>
    get() = tracks.drop(1)

  val duplicateCount: Int
    get() = (tracks.size - 1).coerceAtLeast(0)
}

data class AlbumDuplicateReport(
  val albumKey: String,
  val albumName: String,
  val groups: List<DuplicateTrackGroup>
) {
  val duplicateTrackCount: Int
    get() = groups.sumOf { it.duplicateCount }

  val recommendedDeleteIds: Set<String>
    get() = groups.flatMapTo(LinkedHashSet()) { group -> group.recommendedDelete.map { it.id } }

  val estimatedReclaimableBytes: Long
    get() = groups.sumOf { group ->
      group.recommendedDelete.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
    }
}

data class LibraryDuplicateSummary(
  val albumReports: List<AlbumDuplicateReport>
) {
  val affectedAlbumCount: Int
    get() = albumReports.size

  val totalGroupCount: Int
    get() = albumReports.sumOf { it.groups.size }

  val totalDuplicateTrackCount: Int
    get() = albumReports.sumOf { it.duplicateTrackCount }

  val recommendedDeleteIds: Set<String>
    get() = albumReports.flatMapTo(LinkedHashSet()) { it.recommendedDeleteIds }

  val estimatedReclaimableBytes: Long
    get() = albumReports.sumOf { it.estimatedReclaimableBytes }

  val hasDuplicates: Boolean
    get() = totalDuplicateTrackCount > 0
}

/**
 * Pure-Kotlin detector and quality ranker for duplicate tracks within the same Album.
 *
 * - Normalizes titles (Unicode NFC, strips audio extensions, leading track numbers, and
 *   trailing copy/quality tags like `(1)`, `[FLAC]`, `(320kbps)`) while preserving version
 *   modifiers like `(Remix)`, `(Live)`, `(Acoustic)`, `(Instrumental)`, `(Karaoke)`.
 * - Ranks duplicates within each group so the highest audio quality track is recommended to keep.
 */
object AlbumDuplicateFinder {
  private val AUDIO_EXT_REGEX =
    Regex("""\.(flac|mp3|wav|m4a|aac|ogg|oga|opus|alac|aiff|aif|wma|mka|weba|amr|dsf|dff)$""", RegexOption.IGNORE_CASE)

  // Matches leading disc/track numbers with explicit separator: "01. ", "01 - ", "1-02. ", "CD1 - 01. ", "[01] ", "(01) "
  private val LEADING_TRACK_NUM_SEP_REGEX =
    Regex("""^\s*(?:(?:cd|disc)\s*\d+\s*[-._\s]+)?(?:[\[(]\s*\d{1,3}\s*[\])]\s*|(?:(?:\d{1,2}\s*[-.])?\d{1,3})\s*[.)\-–—_]+\s*)""", RegexOption.IGNORE_CASE)

  // Matches two-digit track number followed by space and a letter: "01 Lạc Trôi" (avoids stripping "2002" or "7 Rings")
  private val LEADING_TWO_DIGIT_TRACK_REGEX =
    Regex("""^\s*\d{2}\s+(?=\p{L})""")

  // Matches trailing parenthesized/bracketed copy or quality/format tags ONLY (never Remix/Live/Acoustic/etc.)
  private val TRAILING_TAG_GROUP_REGEX =
    Regex(
      """\s*[\[(]\s*(?:copy(?:\s*\d+)?|bản sao(?:\s*\d+)?|duplicate(?:\s*\d+)?|\d{1,2}|flac|wav|alac|aiff|pcm|dsd|mqa|mp3|m4a|aac|ogg|opus|wma|lossless|hi-?res|hq|hd|cdq|\d{2,4}\s*k(?:bps)?|\d{2}\s*-?\s*bit(?:\s*[/\-]\s*\d+(?:\.\d+)?\s*k?hz)?|\d+(?:\.\d+)?\s*khz)(?:\s*[/\-,\s]+(?:flac|wav|alac|aiff|mp3|m4a|aac|ogg|opus|lossless|hi-?res|hq|\d{2,4}\s*k(?:bps)?|\d{2}\s*-?\s*bit|\d+(?:\.\d+)?\s*khz))*\s*[\])]\s*$""",
      RegexOption.IGNORE_CASE
    )

  // Matches bare trailing copy/quality suffix after a dash: " - Copy", " - Copy 2", " - 320kbps", " - FLAC", " - Lossless"
  private val TRAILING_DASH_TAG_REGEX =
    Regex(
      """\s*[-–—]\s*(?:copy(?:\s*\d+)?|bản sao(?:\s*\d+)?|flac|wav|alac|mp3|lossless|hi-?res|\d{2,4}\s*k(?:bps)?)\s*$""",
      RegexOption.IGNORE_CASE
    )

  private val SEPARATOR_CLEAN_REGEX = Regex("""[\s_–—]+""")
  private val PLACEHOLDER_ARTISTS = setOf(
    "unknown artist",
    "nghệ sĩ chưa rõ",
    "<unknown>",
    "google drive",
    "google drive (chia sẻ)",
    "onedrive",
    "mega",
    "mega.nz",
    "mediafire",
    "fshare",
    "dropbox",
    "direct url",
    "cloud"
  )
  private const val MAX_DUPLICATE_DURATION_DIFF_MS = 45_000L

  /**
   * Smart filename splitter handling both `"Artist - Title"` and Vietnamese numbered
   * `"02. Boi Bac - Duong Hong Loan"` / `"[02] Song - Artist"` conventions.
   * Returns `(artist, title)`.
   */
  fun splitFilenameArtistAndTitle(baseName: String, fallbackArtist: String): Pair<String, String> {
    val clean = baseName.trim()
    if (clean.isEmpty()) return fallbackArtist to "Audio Track"

    val parts = clean.split(" - ", limit = 2)
    if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
      return fallbackArtist to clean
    }

    val left = parts[0].trim()
    val right = parts[1].trim()

    val isNumericTrackPrefix = left.matches(
      Regex("""^(?:track\s*|cd\s*\d+\s*[-_.]?\s*|disc\s*\d+\s*[-_.]?\s*)?\d{1,3}$""", RegexOption.IGNORE_CASE)
    )
    val isCompilationPrefix = left.lowercase(Locale.ROOT) in setOf("various", "various artists", "va", "v.a")
    if (isNumericTrackPrefix || isCompilationPrefix) {
      return fallbackArtist to right
    }

    // Vietnamese/CD-rip pattern: "02. Boi Bac - Duong Hong Loan", "[02] Song - Artist", "02) Song - Artist", "02 Song - Artist"
    // When the LEFT segment carries a leading track number + title text while RIGHT does not,
    // LEFT is the song title (keeping track number for album sort order) and RIGHT is the artist.
    val leftHasLeadingTrackNumber = startsWithTrackNumberAndTitle(left)
    val rightHasLeadingTrackNumber = startsWithTrackNumberAndTitle(right)
    if (leftHasLeadingTrackNumber && !rightHasLeadingTrackNumber) {
      return right to left
    }

    return left to right
  }

  private fun startsWithTrackNumberAndTitle(segment: String): Boolean {
    val strippedSep = LEADING_TRACK_NUM_SEP_REGEX.replace(segment, "").trim()
    if (strippedSep != segment.trim() && strippedSep.isNotEmpty()) return true
    val strippedTwoDigit = LEADING_TWO_DIGIT_TRACK_REGEX.replace(segment, "").trim()
    return strippedTwoDigit != segment.trim() && strippedTwoDigit.isNotEmpty()
  }

  /**
   * Normalizes an artist field for duplicate disambiguation. Returns `""` for generic/placeholder
   * cloud labels so a tagged track still deduplicates against an untagged copy, while keeping real
   * artist names (and inverted numbered song titles like `"02. Boi Bac"`) distinct.
   */
  fun normalizeArtistKey(rawArtist: String?): String {
    val raw = rawArtist?.trim().orEmpty()
    if (raw.isEmpty()) return ""
    val key = normalizeTitleKey(raw, rawArtist = null)
    return if (key in PLACEHOLDER_ARTISTS) "" else key
  }

  /**
   * Produces a canonical duplicate-matching key for a track's title within an Album.
   */
  fun normalizeTitleKey(rawTitle: String, rawArtist: String? = null): String {
    var s = Normalizer.normalize(rawTitle.trim(), Normalizer.Form.NFC)
    if (s.isBlank()) return ""

    // 1. Strip audio file extension if present
    s = AUDIO_EXT_REGEX.replace(s, "").trim()

    // 2. Strip leading track number prefixes (only if something meaningful remains)
    val withoutSepNum = LEADING_TRACK_NUM_SEP_REGEX.replace(s, "").trim()
    if (withoutSepNum.isNotBlank()) {
      s = withoutSepNum
    } else {
      val withoutTwoDigit = LEADING_TWO_DIGIT_TRACK_REGEX.replace(s, "").trim()
      if (withoutTwoDigit.isNotBlank()) s = withoutTwoDigit
    }
    // Also check two-digit after disc prefix strip
    val withoutTwoDigitSecond = LEADING_TWO_DIGIT_TRACK_REGEX.replace(s, "").trim()
    if (withoutTwoDigitSecond.isNotBlank()) s = withoutTwoDigitSecond

    // 3. Iteratively strip trailing copy/quality tags
    var prev: String
    do {
      prev = s
      val strippedBracket = TRAILING_TAG_GROUP_REGEX.replace(s, "").trim()
      if (strippedBracket.isNotBlank()) s = strippedBracket
      val strippedDash = TRAILING_DASH_TAG_REGEX.replace(s, "").trim()
      if (strippedDash.isNotBlank()) s = strippedDash
    } while (s != prev)

    // 4. Normalize whitespace/underscores/dashes and lowercase (preserving Vietnamese diacritics)
    s = SEPARATOR_CLEAN_REGEX.replace(s, " ").trim().lowercase(Locale.ROOT)

    // 5. If artist is embedded as "Artist - Title" or "Title - Artist", strip redundant artist
    val cleanArtist = rawArtist
      ?.let { Normalizer.normalize(it.trim(), Normalizer.Form.NFC) }
      ?.let { SEPARATOR_CLEAN_REGEX.replace(it, " ").trim().lowercase(Locale.ROOT) }
      ?.takeIf { it.isNotBlank() && it !in PLACEHOLDER_ARTISTS }

    if (cleanArtist != null) {
      val prefix = "$cleanArtist - "
      val suffix = " - $cleanArtist"
      when {
        s.startsWith(prefix) && s.length > prefix.length -> s = s.removePrefix(prefix).trim()
        s.endsWith(suffix) && s.length > suffix.length -> s = s.removeSuffix(suffix).trim()
      }
    }

    return s
  }

  /**
   * Scans a single [AlbumGroup] for duplicate tracks and orders each group from highest quality to lowest.
   *
   * Safeguards against false positives:
   * - If tracks with the same normalized title carry distinct real artists (e.g. compilation covers OR
   *   inverted `"02. Song - Artist"` naming where `title` holds the artist and `artist` holds `"02. Song"`),
   *   sub-groups by `(titleKey, artistKey)` so distinct songs are NEVER marked as duplicates.
   * - When both tracks have known durations (`>= 15s`) differing by more than 45 seconds, keeps them separate.
   */
  fun findDuplicatesInAlbum(album: AlbumGroup): AlbumDuplicateReport? {
    if (album.tracks.size < 2) return null

    val groupedByTitle = LinkedHashMap<String, MutableList<TrackEntity>>()
    for (track in album.tracks) {
      val key = normalizeTitleKey(track.title, track.artist)
      if (key.isBlank()) continue
      groupedByTitle.getOrPut(key) { mutableListOf() }.add(track)
    }

    val duplicateGroups = mutableListOf<DuplicateTrackGroup>()

    for ((titleKey, bucket) in groupedByTitle) {
      if (bucket.size < 2) continue

      val artistKeysById = bucket.associate { it.id to normalizeArtistKey(it.artist) }
      val distinctRealArtists = artistKeysById.values.filter { it.isNotEmpty() }.toSet()
      val splitByArtist = distinctRealArtists.size >= 2

      val candidateSubBuckets: List<Pair<String, List<TrackEntity>>> = if (splitByArtist) {
        val byArtist = LinkedHashMap<String, MutableList<TrackEntity>>()
        for (t in bucket) {
          val aKey = artistKeysById[t.id].orEmpty()
          byArtist.getOrPut(aKey) { mutableListOf() }.add(t)
        }
        byArtist.entries
          .filter { it.value.size >= 2 }
          .map { (aKey, list) ->
            val compositeKey = if (aKey.isNotEmpty()) "$titleKey||$aKey" else titleKey
            compositeKey to list
          }
      } else {
        listOf(titleKey to bucket)
      }

      for ((groupKey, subBucket) in candidateSubBuckets) {
        val durationClusters = clusterByCompatibleDuration(subBucket)
        for (cluster in durationClusters) {
          if (cluster.size < 2) continue
          val ranked = rankByQualityDesc(cluster)
          val keep = ranked.first()
          val display = if (splitByArtist && keep.artist.isNotBlank()) {
            "${keep.title} — ${keep.artist}"
          } else {
            keep.title
          }
          duplicateGroups += DuplicateTrackGroup(
            albumKey = album.key,
            albumName = album.name,
            normalizedTitleKey = groupKey,
            displayTitle = display,
            tracks = ranked
          )
        }
      }
    }

    if (duplicateGroups.isEmpty()) return null
    return AlbumDuplicateReport(
      albumKey = album.key,
      albumName = album.name,
      groups = duplicateGroups.sortedBy { AlphabetSectionHelper.sortKey(it.displayTitle) }
    )
  }

  private fun clusterByCompatibleDuration(tracks: List<TrackEntity>): List<List<TrackEntity>> {
    val withDuration = tracks.filter { it.durationMs >= 15_000L }
    if (withDuration.size < 2) return listOf(tracks)

    // Fast path: all known durations are within tolerance of each other
    val minDur = withDuration.minOf { it.durationMs }
    val maxDur = withDuration.maxOf { it.durationMs }
    if (maxDur - minDur <= MAX_DUPLICATE_DURATION_DIFF_MS) return listOf(tracks)

    // Partition known-duration tracks into compatible clusters; attach unknown-duration tracks to largest cluster
    val clusters = mutableListOf<MutableList<TrackEntity>>()
    for (t in withDuration.sortedBy { it.durationMs }) {
      val match = clusters.firstOrNull { cluster ->
        kotlin.math.abs(cluster.first().durationMs - t.durationMs) <= MAX_DUPLICATE_DURATION_DIFF_MS
      }
      if (match != null) {
        match.add(t)
      } else {
        clusters.add(mutableListOf(t))
      }
    }
    val withoutDuration = tracks.filter { it.durationMs < 15_000L }
    if (withoutDuration.isNotEmpty() && clusters.isNotEmpty()) {
      clusters.maxByOrNull { it.size }?.addAll(withoutDuration)
    }
    return clusters
  }

  /**
   * Scans all [albums] for within-album duplicates.
   */
  fun findDuplicatesAcrossAlbums(albums: List<AlbumGroup>): LibraryDuplicateSummary {
    val reports = albums
      .mapNotNull { findDuplicatesInAlbum(it) }
      .sortedWith(
        compareByDescending<AlbumDuplicateReport> { it.duplicateTrackCount }
          .thenBy { AlphabetSectionHelper.sortKey(it.albumName) }
      )
    return LibraryDuplicateSummary(albumReports = reports)
  }

  /**
   * Ranks [tracks] belonging to the same duplicate group from highest quality (index 0) to lowest.
   */
  fun rankByQualityDesc(tracks: List<TrackEntity>): List<TrackEntity> {
    if (tracks.size <= 1) return tracks
    val referenceDurationMs = tracks
      .map { it.durationMs }
      .filter { it >= 5_000L }
      .maxOrNull()
      ?: 240_000L

    return tracks.sortedWith(
      Comparator { a, b ->
        compareQualityDesc(a, b, referenceDurationMs)
      }
    )
  }

  private fun compareQualityDesc(a: TrackEntity, b: TrackEntity, referenceDurationMs: Long): Int {
    val badgeA = detectTrackBadge(a)
    val badgeB = detectTrackBadge(b)

    // 1. Lossless ALWAYS beats lossy
    val losslessA = if (badgeA?.isLossless == true) 1 else 0
    val losslessB = if (badgeB?.isLossless == true) 1 else 0
    if (losslessA != losslessB) return losslessB.compareTo(losslessA)

    // 2. Effective bitrate (known bitrateKbps, or estimated from fileSizeBytes / referenceDurationMs)
    val bitrateA = effectiveBitrateKbps(a, referenceDurationMs)
    val bitrateB = effectiveBitrateKbps(b, referenceDurationMs)
    if (bitrateA != bitrateB) return bitrateB.compareTo(bitrateA)

    // 3. Known sample rate (e.g. 96 kHz > 48 kHz > 44.1 kHz)
    val srA = a.sampleRateHz?.coerceAtLeast(0) ?: 0
    val srB = b.sampleRateHz?.coerceAtLeast(0) ?: 0
    if (srA != srB) return srB.compareTo(srA)

    // 4. File size bytes (larger file = higher quality when bitrate/sample rate unavailable or tied)
    val sizeA = a.fileSizeBytes.coerceAtLeast(0L)
    val sizeB = b.fileSizeBytes.coerceAtLeast(0L)
    if (sizeA != sizeB) return sizeB.compareTo(sizeA)

    // 5. Codec preference tier
    val codecA = codecRank(badgeA?.codecLabel)
    val codecB = codecRank(badgeB?.codecLabel)
    if (codecA != codecB) return codecB.compareTo(codecA)

    // 6. User state tie-breakers: downloaded offline > favorite > play count > artwork > deterministic id
    val dlA = if (a.downloadState == DownloadState.DOWNLOADED.name) 1 else 0
    val dlB = if (b.downloadState == DownloadState.DOWNLOADED.name) 1 else 0
    if (dlA != dlB) return dlB.compareTo(dlA)

    val favA = if (a.isFavorite) 1 else 0
    val favB = if (b.isFavorite) 1 else 0
    if (favA != favB) return favB.compareTo(favA)

    if (a.playCount != b.playCount) return b.playCount.compareTo(a.playCount)

    val artA = if (!a.artworkUrl.isNullOrBlank()) 1 else 0
    val artB = if (!b.artworkUrl.isNullOrBlank()) 1 else 0
    if (artA != artB) return artB.compareTo(artA)

    return a.id.compareTo(b.id)
  }

  private fun detectTrackBadge(track: TrackEntity): AudioFormatBadge? {
    return AudioFormatHelper.detectBadge(track.mimeType, track.localFilePath)
      ?: AudioFormatHelper.detectBadge(track.mimeType, track.remoteFileId)
      ?: AudioFormatHelper.detectBadge(null, track.title)
  }

  private fun effectiveBitrateKbps(track: TrackEntity, referenceDurationMs: Long): Int {
    val explicit = track.bitrateKbps?.takeIf { it > 0 }
    if (explicit != null) return explicit
    if (track.fileSizeBytes > 0L && referenceDurationMs >= 5_000L) {
      return ((track.fileSizeBytes * 8L) / referenceDurationMs).toInt().coerceAtLeast(1)
    }
    return 0
  }

  private fun codecRank(codecLabel: String?): Int = when (codecLabel?.uppercase(Locale.US)) {
    "DSD" -> 60
    "FLAC", "ALAC" -> 55
    "WAV", "AIFF", "PCM" -> 54
    "OPUS" -> 42
    "AAC", "M4A", "OGG", "MKA" -> 40
    "MP3" -> 35
    "WMA" -> 30
    "AMR" -> 20
    null -> 10
    else -> 25
  }

  /**
   * Builds a concise quality summary string for display in the duplicate cleanup UI.
   */
  fun formatQualitySummary(track: TrackEntity): String {
    val spec = AudioFormatHelper.formatSpecLine(
      mimeType = track.mimeType,
      fileSizeBytes = track.fileSizeBytes,
      bitrateKbps = track.bitrateKbps,
      sampleRateHz = track.sampleRateHz,
      fileHint = track.localFilePath ?: track.remoteFileId,
      includeLosslessTag = true
    )
    return spec ?: CloudProviderType.fromDb(track.provider).displayName
  }
}
