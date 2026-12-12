package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity

/**
 * Disc / track position parsed from a track title (or file name).
 * `disc == null` means the title carries no explicit disc marker (treated as disc 1).
 */
data class AlbumTrackPosition(
  val disc: Int?,
  val track: Int
)

/**
 * Pure-Kotlin helper that restores the original release order of tracks inside an Album.
 *
 * Design note (schema vs. domain): instead of adding `track_number` / `disc_number` columns to
 * `TrackEntity` (which would require a Room migration, Cloud-Sync/backup codec changes and a full
 * rescan before any value exists), the order is derived on the fly from the title / file name that
 * every scanner already stores. Zero schema change → zero risk of losing existing user data.
 *
 * Ordering rules:
 * 1. Tracks with a recognised leading number (`01.`, `01 -`, `1-02.`, `CD1 - 01.`, `Disc 2 - 3`,
 *    `Track 02`, `[03]`) come first, ordered by (disc, track).
 * 2. Everything else follows, ordered by a natural (`1, 2, …, 10`) Vietnamese-aware comparison
 *    using [AlphabetSectionHelper.sortKey].
 */
object AlbumTrackOrder {

  // `CD1 - 01. Title`, `CD 2-03 Title`, `Disc 1 - 02 - Title`, `Đĩa 2 - 05`
  private val DISC_PREFIX_REGEX = Regex(
    """^\s*(?:cd|disc|disk|dia|đĩa|đia)\s*[-_.]?\s*(\d{1,2})(?:\s*[-_.:)\]]+\s*|\s+)(\d{1,3})(?=$|[\s._\-:)\]])""",
    RegexOption.IGNORE_CASE
  )

  // `1-02. Title`, `2.05 - Title`, `1_03 Title` (compact disc-track, no spaces around the joiner)
  private val COMPACT_DISC_TRACK_REGEX = Regex("""^\s*(\d{1,2})[-._](\d{2,3})(?=$|[\s._\-:)\]])""")

  // `Track 02`, `Track02 - Title`, `Bài 3. Title`, `#04 Title`
  private val TRACK_WORD_REGEX = Regex(
    """^\s*(?:track|tr|bài|bai|#)\s*[-_.]?\s*(\d{1,3})(?=$|[\s._\-:)\]])""",
    RegexOption.IGNORE_CASE
  )

  // `[01] Title`, `(01) Title`
  private val BRACKET_TRACK_REGEX = Regex("""^\s*[\[(](\d{1,3})[\])]""")

  // `01. Title`, `01 - Title`, `1) Title`, `01_Title`, `03: Title`
  private val LEADING_NUMBER_SEP_REGEX = Regex("""^\s*(\d{1,3})\s*[.\-_:)]+(?!\d)""")

  // `01 Title` (plain space allowed only with a zero-padded number to avoid "99 Luftballons")
  private val LEADING_ZERO_SPACE_REGEX = Regex("""^\s*(0\d{1,2})\s+\S""")

  private val AUDIO_EXTENSIONS = setOf(
    "mp3", "flac", "wav", "m4a", "aac", "ogg", "oga", "opus", "alac", "aiff", "aif", "wma", "mka", "ape", "dsf", "dff"
  )

  /** Parses a disc/track position from the start of [raw], or `null` when none is present. */
  fun parsePosition(raw: String?): AlbumTrackPosition? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null

    DISC_PREFIX_REGEX.find(text)?.let { m ->
      val disc = m.groupValues[1].toIntOrNull()
      val track = m.groupValues[2].toIntOrNull()
      if (disc != null && track != null) return AlbumTrackPosition(disc, track)
    }
    COMPACT_DISC_TRACK_REGEX.find(text)?.let { m ->
      val disc = m.groupValues[1].toIntOrNull()
      val track = m.groupValues[2].toIntOrNull()
      if (disc != null && track != null && disc in 1..20) return AlbumTrackPosition(disc, track)
    }
    TRACK_WORD_REGEX.find(text)?.let { m ->
      m.groupValues[1].toIntOrNull()?.let { return AlbumTrackPosition(null, it) }
    }
    BRACKET_TRACK_REGEX.find(text)?.let { m ->
      m.groupValues[1].toIntOrNull()?.let { return AlbumTrackPosition(null, it) }
    }
    LEADING_NUMBER_SEP_REGEX.find(text)?.let { m ->
      m.groupValues[1].toIntOrNull()?.let { return AlbumTrackPosition(null, it) }
    }
    LEADING_ZERO_SPACE_REGEX.find(text)?.let { m ->
      m.groupValues[1].toIntOrNull()?.let { return AlbumTrackPosition(null, it) }
    }
    return null
  }

  /**
   * Resolves the position of [track]: title first, then the file name embedded in
   * `remoteFileId` / `localFilePath` (only when it clearly is an audio file name).
   */
  fun positionOf(track: TrackEntity): AlbumTrackPosition? {
    if (track.cueTrackNumber > 0) {
      return AlbumTrackPosition(disc = null, track = track.cueTrackNumber)
    }
    parsePosition(track.title)?.let { return it }
    return sequenceOf(track.localFilePath, track.remoteFileId)
      .mapNotNull(::audioFileBaseName)
      .firstNotNullOfOrNull(::parsePosition)
  }

  internal fun audioFileBaseName(raw: String?): String? {
    val clean = raw?.substringBefore('?')?.trim().orEmpty()
    if (clean.isEmpty()) return null
    val name = clean.substringAfterLast('/').substringAfterLast('\\')
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext !in AUDIO_EXTENSIONS) return null
    return name.substringBeforeLast('.')
  }

  /**
   * Natural comparison: digit runs compare numerically (`2 < 10`), text runs compare by
   * Vietnamese-aware [AlphabetSectionHelper.sortKey].
   */
  fun naturalCompare(a: String, b: String): Int {
    val ka = AlphabetSectionHelper.sortKey(a)
    val kb = AlphabetSectionHelper.sortKey(b)
    var i = 0
    var j = 0
    while (i < ka.length && j < kb.length) {
      val ca = ka[i]
      val cb = kb[j]
      if (ca.isDigit() && cb.isDigit()) {
        val startA = i
        val startB = j
        while (i < ka.length && ka[i].isDigit()) i++
        while (j < kb.length && kb[j].isDigit()) j++
        val numA = ka.substring(startA, i).trimStart('0')
        val numB = kb.substring(startB, j).trimStart('0')
        if (numA.length != numB.length) return numA.length - numB.length
        val cmp = numA.compareTo(numB)
        if (cmp != 0) return cmp
      } else {
        if (ca != cb) return ca.compareTo(cb)
        i++
        j++
      }
    }
    return (ka.length - i) - (kb.length - j)
  }

  val NATURAL_TITLE_COMPARATOR: Comparator<String> = Comparator { a, b -> naturalCompare(a, b) }

  /** Comparator implementing the album ordering rules described on [AlbumTrackOrder]. */
  val TRACK_COMPARATOR: Comparator<TrackEntity> = Comparator { a, b ->
    compareResolved(a, positionOf(a), b, positionOf(b))
  }

  fun sortTracks(tracks: List<TrackEntity>): List<TrackEntity> {
    if (tracks.size < 2) return tracks
    // Pre-compute positions once (regex parsing is not free on 1000+ track libraries).
    val positions = HashMap<TrackEntity, AlbumTrackPosition?>(tracks.size * 2)
    tracks.forEach { positions[it] = positionOf(it) }
    return tracks.sortedWith { a, b -> compareResolved(a, positions[a], b, positions[b]) }
  }

  private fun compareResolved(
    a: TrackEntity,
    pa: AlbumTrackPosition?,
    b: TrackEntity,
    pb: AlbumTrackPosition?
  ): Int {
    if (pa != null && pb != null) {
      val disc = (pa.disc ?: 1).compareTo(pb.disc ?: 1)
      if (disc != 0) return disc
      val track = pa.track.compareTo(pb.track)
      if (track != 0) return track
    } else if (pa != null) {
      return -1
    } else if (pb != null) {
      return 1
    }
    val title = naturalCompare(a.title, b.title)
    return if (title != 0) title else a.id.compareTo(b.id)
  }
}