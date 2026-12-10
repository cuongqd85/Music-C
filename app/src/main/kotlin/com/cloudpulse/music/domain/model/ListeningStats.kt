package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity

data class ArtistPlayStat(
  val artistName: String,
  val totalPlays: Int,
  val trackCount: Int
)

data class ListeningStats(
  val totalPlays: Int = 0,
  val playedTracksCount: Int = 0,
  val topTracks: List<TrackEntity> = emptyList(),
  val topArtists: List<ArtistPlayStat> = emptyList()
) {
  val hasData: Boolean get() = totalPlays > 0
}

/**
 * Pure-Kotlin personal listening analytics calculator (unit-testable on JVM).
 * Computes total plays, Top 5 most-played tracks, and Top 3 most-played artists.
 */
object ListeningStatsCalculator {
  private val GENERIC_ARTISTS = setOf(
    "",
    "unknown",
    "unknown artist",
    "nghệ sĩ chưa rõ",
    "link trực tiếp",
    "google drive",
    "google drive (chia sẻ)",
    "onedrive",
    "onedrive (chia sẻ)",
    "dropbox",
    "dropbox (chia sẻ)",
    "mediafire",
    "mega",
    "fshare"
  )

  fun compute(
    tracks: List<TrackEntity>,
    maxTopTracks: Int = 5,
    maxTopArtists: Int = 3
  ): ListeningStats {
    val played = tracks.filter { it.deletedAtEpochMs == null && it.playCount > 0 }
    if (played.isEmpty()) return ListeningStats()

    val totalPlays = played.sumOf { it.playCount }

    val topTracks = played
      .sortedWith(
        compareByDescending<TrackEntity> { it.playCount }
          .thenByDescending { it.lastPlayedAtEpochMs ?: 0L }
          .thenBy { it.title.lowercase() }
      )
      .take(maxTopTracks.coerceAtLeast(1))

    val namedArtistTracks = played.filter { it.artist.trim().lowercase() !in GENERIC_ARTISTS }
    val artistSource = namedArtistTracks.ifEmpty { played }

    val topArtists = artistSource
      .groupBy { it.artist.trim().ifBlank { "Nghệ sĩ chưa rõ" }.lowercase() }
      .values
      .map { group ->
        val bestLabel = group
          .groupingBy { it.artist.trim().ifBlank { "Nghệ sĩ chưa rõ" } }
          .eachCount()
          .maxByOrNull { it.value }
          ?.key
          ?: group.first().artist.trim().ifBlank { "Nghệ sĩ chưa rõ" }
        ArtistPlayStat(
          artistName = bestLabel,
          totalPlays = group.sumOf { it.playCount },
          trackCount = group.size
        )
      }
      .sortedWith(
        compareByDescending<ArtistPlayStat> { it.totalPlays }
          .thenByDescending { it.trackCount }
          .thenBy { it.artistName.lowercase() }
      )
      .take(maxTopArtists.coerceAtLeast(1))

    return ListeningStats(
      totalPlays = totalPlays,
      playedTracksCount = played.size,
      topTracks = topTracks,
      topArtists = topArtists
    )
  }
}
