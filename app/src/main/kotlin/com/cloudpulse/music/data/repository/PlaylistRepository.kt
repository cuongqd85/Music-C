package com.cloudpulse.music.data.repository

import androidx.room.withTransaction
import com.cloudpulse.music.data.local.CloudPulseDatabase
import com.cloudpulse.music.data.local.PlaylistEntity
import com.cloudpulse.music.data.local.PlaylistTrackEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.SyncState
import com.cloudpulse.music.domain.playlist.PlaylistOrderHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.util.UUID

data class PlaylistSummary(
  val playlist: PlaylistEntity,
  val trackCount: Int,
  val coverUrl: String?
)

/**
 * Manages user Playlists, track ordering, deduplication, and the auto-generated
 * "Bài hát yêu thích" smart playlist.
 */
class PlaylistRepository(
  private val database: CloudPulseDatabase
) {
  private val playlistDao = database.playlistDao()
  private val playlistTrackDao = database.playlistTrackDao()
  private val trackDao = database.trackDao()

  fun observeFavoriteTracks(): Flow<List<TrackEntity>> = trackDao.observeFavoriteTracks()

  fun observeTracksForPlaylist(playlistId: String): Flow<List<TrackEntity>> =
    playlistTrackDao.observeTracksForPlaylist(playlistId)

  fun observePlaylistSummaries(): Flow<List<PlaylistSummary>> = combine(
    playlistDao.observePlaylists(),
    playlistTrackDao.observeAllActiveEntries(),
    trackDao.observeAllTracks()
  ) { playlists, entries, tracks ->
    val trackMap = tracks.associateBy { it.id }
    val entriesByPlaylist = entries.groupBy { it.playlistId }
    playlists.map { pl ->
      val plTracks = entriesByPlaylist[pl.id].orEmpty().mapNotNull { trackMap[it.trackId] }
      PlaylistSummary(
        playlist = pl,
        trackCount = plTracks.size,
        coverUrl = pl.coverUrl?.takeIf { it.isNotBlank() }
          ?: plTracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) }
      )
    }
  }

  suspend fun createPlaylist(
    name: String,
    description: String? = null
  ): Result<PlaylistEntity> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanName = name.trim()
      require(cleanName.isNotBlank()) { "Tên Playlist không được để trống" }
      val now = System.currentTimeMillis()
      val entity = PlaylistEntity(
        id = UUID.randomUUID().toString(),
        name = cleanName,
        description = description?.trim()?.takeIf { it.isNotBlank() },
        updatedAtEpochMs = now,
        syncState = SyncState.DIRTY.name
      )
      playlistDao.upsert(entity)
      entity
    }
  }

  suspend fun renamePlaylist(
    playlistId: String,
    newName: String,
    newDescription: String? = null
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanName = newName.trim()
      require(cleanName.isNotBlank()) { "Tên Playlist không được để trống" }
      playlistDao.updateDetails(
        playlistId = playlistId,
        name = cleanName,
        description = newDescription?.trim()?.takeIf { it.isNotBlank() },
        updatedAt = System.currentTimeMillis()
      )
      cleanName
    }
  }

  suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    database.withTransaction {
      playlistTrackDao.softDeleteByPlaylistId(playlistId, now)
      playlistDao.softDelete(playlistId, now)
    }
  }

  /**
   * Adds a single track to [playlistId] without duplicating existing entries.
   * Returns `true` if added, `false` if the track was already in the playlist.
   */
  suspend fun addTrackToPlaylist(playlistId: String, trackId: String): Result<Boolean> =
    addTracksToPlaylist(playlistId, listOf(trackId)).map { it > 0 }

  suspend fun addTracksToPlaylist(
    playlistId: String,
    trackIds: List<String>
  ): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
      val active = playlistTrackDao.getActiveEntries(playlistId)
      val toAdd = PlaylistOrderHelper.filterNewUniqueTrackIds(
        existingTrackIds = active.map { it.trackId },
        candidateTrackIds = trackIds
      )
      if (toAdd.isEmpty()) return@runCatching 0

      val now = System.currentTimeMillis()
      var nextPosition = (active.maxOfOrNull { it.position } ?: -1) + 1
      val newEntries = toAdd.map { tid ->
        val existingRow = playlistTrackDao.findByPlaylistAndTrack(playlistId, tid)
        if (existingRow != null) {
          existingRow.copy(
            position = nextPosition++,
            addedAtEpochMs = now,
            updatedAtEpochMs = now,
            deletedAtEpochMs = null,
            syncState = SyncState.DIRTY.name
          )
        } else {
          PlaylistTrackEntity(
            id = UUID.randomUUID().toString(),
            playlistId = playlistId,
            trackId = tid,
            position = nextPosition++,
            addedAtEpochMs = now,
            updatedAtEpochMs = now,
            syncState = SyncState.DIRTY.name
          )
        }
      }
      playlistTrackDao.upsertAll(newEntries)
      newEntries.size
    }
  }

  suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    database.withTransaction {
      playlistTrackDao.softDeleteByPlaylistAndTrack(playlistId, trackId, now)
      val remaining = playlistTrackDao.getActiveEntries(playlistId)
      val reindexed = PlaylistOrderHelper.reindexContiguous(remaining, now)
      if (reindexed.isNotEmpty()) {
        playlistTrackDao.upsertAll(reindexed)
      }
    }
  }

  suspend fun moveTrackInPlaylist(
    playlistId: String,
    fromIndex: Int,
    toIndex: Int
  ) = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    database.withTransaction {
      val active = playlistTrackDao.getActiveEntries(playlistId)
      val reordered = PlaylistOrderHelper.moveEntry(active, fromIndex, toIndex, now)
      if (reordered != active) {
        playlistTrackDao.upsertAll(reordered)
      }
    }
  }

  companion object {
    const val SMART_FAVORITES_ID = "__smart_favorites__"
  }
}
