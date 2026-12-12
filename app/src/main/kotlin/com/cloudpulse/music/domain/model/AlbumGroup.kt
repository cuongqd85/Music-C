package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity

data class AlbumGroup(
  val key: String,
  val name: String,
  val subtitle: String,
  val artworkUrl: String?,
  val savedSourceId: String?,
  val provider: CloudProviderType,
  val tracks: List<TrackEntity>
) {
  val trackCount: Int
    get() = tracks.size
}

/**
 * Pure-Kotlin helper that groups tracks into playable Albums.
 * Every imported folder source maps cleanly to an Album carrying the user-assigned
 * (or folder-derived) album name, and local ID3 albums group seamlessly alongside them.
 */
object AlbumGrouper {
  fun groupTracks(tracks: List<TrackEntity>): List<AlbumGroup> {
    if (tracks.isEmpty()) return emptyList()

    return tracks
      .groupBy { track ->
        val cleanName = track.album.trim().ifBlank { "Album chưa rõ" }
        // Keep distinct folder sources separate only when their display album name differs,
        // otherwise merge tracks sharing the same album name (case-insensitive).
        cleanName.lowercase()
      }
      .map { (key, groupedTracks) ->
        // Original release order: disc/track numbers first, then natural Vietnamese-aware titles.
        val sortedTracks = AlbumTrackOrder.sortTracks(groupedTracks)
        val first = sortedTracks.first()
        val displayName = first.album.trim().ifBlank { "Album chưa rõ" }
        val distinctSources = sortedTracks.mapNotNull { it.savedSourceId }.distinct()
        val sharedSourceId = if (distinctSources.size == 1) distinctSources.first() else null
        val distinctArtists = sortedTracks.map { it.artist.trim() }.filter { it.isNotBlank() }.distinct()
        val subtitle = when {
          distinctArtists.isEmpty() -> CloudProviderType.fromDb(first.provider).displayName
          distinctArtists.size == 1 -> distinctArtists.first()
          else -> "Nhiều nghệ sĩ"
        }

        AlbumGroup(
          key = key,
          name = displayName,
          subtitle = subtitle,
          artworkUrl = sortedTracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) },
          savedSourceId = sharedSourceId,
          provider = CloudProviderType.fromDb(first.provider),
          tracks = sortedTracks
        )
      }
      .sortedBy { it.name.lowercase() }
  }
}
