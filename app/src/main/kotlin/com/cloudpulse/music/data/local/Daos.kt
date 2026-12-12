package com.cloudpulse.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CloudAccountDao {
  @Query("SELECT * FROM cloud_accounts WHERE deleted_at IS NULL ORDER BY updated_at DESC")
  fun observeActiveAccounts(): Flow<List<CloudAccountEntity>>

  @Query("SELECT * FROM cloud_accounts WHERE provider = :provider AND deleted_at IS NULL ORDER BY updated_at DESC")
  suspend fun getActiveAccountsByProvider(provider: String): List<CloudAccountEntity>

  @Query("SELECT * FROM cloud_accounts WHERE id = :accountId AND deleted_at IS NULL LIMIT 1")
  suspend fun getById(accountId: String): CloudAccountEntity?

  @Query("SELECT * FROM cloud_accounts WHERE provider = :provider AND provider_account_id = :providerAccountId LIMIT 1")
  suspend fun findByProviderAccountId(provider: String, providerAccountId: String): CloudAccountEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(account: CloudAccountEntity)

  @Query("SELECT * FROM cloud_accounts WHERE id = :accountId LIMIT 1")
  suspend fun getByIdIncludingDeleted(accountId: String): CloudAccountEntity?

  @Query("SELECT * FROM cloud_accounts WHERE sync_state IN ('DIRTY', 'PENDING_DELETE')")
  suspend fun getPendingSync(): List<CloudAccountEntity>

  @Query("UPDATE cloud_accounts SET sync_state = 'SYNCED' WHERE id IN (:ids)")
  suspend fun markSynced(ids: List<String>)

  @Query("UPDATE cloud_accounts SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = 'PENDING_DELETE' WHERE id = :accountId")
  suspend fun softDelete(accountId: String, deletedAt: Long = System.currentTimeMillis())
}

@Dao
interface SavedSourceDao {
  @Query("SELECT * FROM saved_sources WHERE deleted_at IS NULL ORDER BY updated_at DESC")
  fun observeActiveSources(): Flow<List<SavedSourceEntity>>

  @Query("SELECT * FROM saved_sources WHERE deleted_at IS NULL ORDER BY updated_at DESC")
  suspend fun getAllActive(): List<SavedSourceEntity>

  @Query("SELECT COUNT(*) FROM saved_sources WHERE deleted_at IS NULL")
  fun observeSourceCount(): Flow<Int>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(source: SavedSourceEntity)

  @Query("UPDATE saved_sources SET display_name = :newName, updated_at = :updatedAt, sync_state = 'DIRTY' WHERE id = :sourceId")
  suspend fun renameSource(sourceId: String, newName: String, updatedAt: Long = System.currentTimeMillis())

  @Query("SELECT * FROM saved_sources WHERE id = :sourceId LIMIT 1")
  suspend fun getByIdIncludingDeleted(sourceId: String): SavedSourceEntity?

  @Query("SELECT * FROM saved_sources WHERE sync_state IN ('DIRTY', 'PENDING_DELETE')")
  suspend fun getPendingSync(): List<SavedSourceEntity>

  @Query("UPDATE saved_sources SET sync_state = 'SYNCED' WHERE id IN (:ids)")
  suspend fun markSynced(ids: List<String>)

  @Query("UPDATE saved_sources SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = 'PENDING_DELETE' WHERE id = :sourceId")
  suspend fun softDelete(sourceId: String, deletedAt: Long = System.currentTimeMillis())

  @Query("UPDATE saved_sources SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = 'SYNCED' WHERE id = :sourceId")
  suspend fun markRemoteDeleted(sourceId: String, deletedAt: Long = System.currentTimeMillis())

  @Query("UPDATE saved_sources SET last_scanned_at = :scannedAt WHERE id = :sourceId")
  suspend fun updateLocalLastScannedAt(sourceId: String, scannedAt: Long?)

  @Query("SELECT * FROM saved_sources WHERE deleted_at IS NULL AND source_type = :sourceType AND remote_id = :remoteId")
  suspend fun getActiveByRemoteId(sourceType: String, remoteId: String): List<SavedSourceEntity>

  @Query(
    """
    UPDATE saved_sources
    SET cloud_account_id = :accountId
    WHERE deleted_at IS NULL
      AND stream_url IS NULL
      AND remote_id IS NOT NULL
      AND (
        cloud_account_id IS NULL
        OR cloud_account_id = ''
        OR cloud_account_id NOT IN (SELECT id FROM cloud_accounts WHERE deleted_at IS NULL)
      )
    """
  )
  suspend fun rebindOrphanedDriveSources(accountId: String)
}

@Dao
interface TrackDao {
  @Query("SELECT * FROM tracks WHERE deleted_at IS NULL ORDER BY title ASC")
  fun observeAllTracks(): Flow<List<TrackEntity>>

  @Query("SELECT * FROM tracks WHERE deleted_at IS NULL ORDER BY title ASC")
  suspend fun getAllActive(): List<TrackEntity>

  @Query("SELECT * FROM tracks WHERE deleted_at IS NULL AND download_state = 'DOWNLOADED' ORDER BY title ASC")
  fun observeDownloadedTracks(): Flow<List<TrackEntity>>

  @Query("SELECT * FROM tracks WHERE deleted_at IS NULL AND is_favorite = 1 ORDER BY updated_at DESC")
  fun observeFavoriteTracks(): Flow<List<TrackEntity>>

  @Query("SELECT * FROM tracks WHERE deleted_at IS NULL AND last_played_at IS NOT NULL ORDER BY last_played_at DESC LIMIT 10")
  fun observeRecentlyPlayed(): Flow<List<TrackEntity>>

  @Query("UPDATE tracks SET last_played_at = NULL, last_position_ms = 0 WHERE last_played_at IS NOT NULL")
  suspend fun clearRecentlyPlayed()

  @Query("SELECT COUNT(*) FROM tracks WHERE deleted_at IS NULL")
  fun observeTrackCount(): Flow<Int>

  @Query("SELECT COUNT(*) FROM tracks WHERE deleted_at IS NULL AND download_state = 'DOWNLOADED'")
  fun observeDownloadedCount(): Flow<Int>

  @Query(
    """
    SELECT * FROM tracks
    WHERE deleted_at IS NULL
      AND (title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%')
    ORDER BY title ASC
    """
  )
  fun searchTracks(query: String): Flow<List<TrackEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(track: TrackEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(tracks: List<TrackEntity>)

  @Query(
    """
    UPDATE tracks
    SET last_position_ms = :positionMs, last_played_at = :timestampMs, updated_at = :timestampMs, sync_state = 'DIRTY'
    WHERE id = :trackId
    """
  )
  suspend fun updatePlaybackProgress(trackId: String, positionMs: Long, timestampMs: Long)

  @Query(
    """
    UPDATE tracks
    SET play_count = play_count + 1, last_played_at = :timestampMs, updated_at = :timestampMs, sync_state = 'DIRTY'
    WHERE id = :trackId
    """
  )
  suspend fun incrementPlayCount(trackId: String, timestampMs: Long)

  @Query(
    """
    UPDATE tracks
    SET is_favorite = :isFavorite, updated_at = :timestampMs, sync_state = 'DIRTY'
    WHERE id = :trackId
    """
  )
  suspend fun setFavorite(trackId: String, isFavorite: Boolean, timestampMs: Long = System.currentTimeMillis())

  @Query(
    """
    UPDATE tracks
    SET album = :newAlbumName, updated_at = :timestampMs, sync_state = 'DIRTY'
    WHERE saved_source_id = :sourceId AND deleted_at IS NULL
    """
  )
  suspend fun renameAlbumBySource(sourceId: String, newAlbumName: String, timestampMs: Long = System.currentTimeMillis())

  @Query(
    """
    UPDATE tracks
    SET album = :newAlbumName, updated_at = :timestampMs, sync_state = 'DIRTY'
    WHERE LOWER(album) = LOWER(:oldAlbumName) AND deleted_at IS NULL
    """
  )
  suspend fun renameAlbumByName(oldAlbumName: String, newAlbumName: String, timestampMs: Long = System.currentTimeMillis())

  @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
  suspend fun getById(trackId: String): TrackEntity?

  @Query(
    """
    UPDATE tracks
    SET cloud_account_id = :accountId
    WHERE deleted_at IS NULL
      AND provider = 'google_drive'
      AND remote_file_id NOT LIKE 'http%'
      AND (
        cloud_account_id IS NULL
        OR cloud_account_id = ''
        OR cloud_account_id NOT IN (SELECT id FROM cloud_accounts WHERE deleted_at IS NULL)
      )
    """
  )
  suspend fun rebindOrphanedDriveTracks(accountId: String)

  @Query("SELECT * FROM tracks WHERE deleted_at IS NULL AND provider != 'local' AND local_file_path IS NOT NULL")
  suspend fun getOfflineCachedTracks(): List<TrackEntity>

  @Query("SELECT COUNT(*) FROM tracks WHERE deleted_at IS NULL AND provider != 'local' AND download_state = 'DOWNLOADED'")
  fun observeOfflineCachedCount(): Flow<Int>

  @Query(
    """
    UPDATE tracks
    SET download_state = :downloadState, updated_at = :timestampMs
    WHERE id = :trackId
    """
  )
  suspend fun updateDownloadState(
    trackId: String,
    downloadState: String,
    timestampMs: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE tracks
    SET download_state = 'DOWNLOADED', local_file_path = :localFilePath,
        file_size_bytes = CASE WHEN :fileSizeBytes > 0 THEN :fileSizeBytes ELSE file_size_bytes END,
        updated_at = :timestampMs
    WHERE id = :trackId
    """
  )
  suspend fun markDownloaded(
    trackId: String,
    localFilePath: String,
    fileSizeBytes: Long,
    timestampMs: Long = System.currentTimeMillis()
  )

  @Query(
    """
    SELECT * FROM tracks
    WHERE deleted_at IS NULL AND provider = :provider AND remote_file_id = :remoteFileId
    """
  )
  suspend fun getActiveByProviderAndRemoteFileId(
    provider: String,
    remoteFileId: String
  ): List<TrackEntity>

  @Query(
    """
    SELECT COUNT(*) FROM tracks
    WHERE deleted_at IS NULL AND local_file_path = :localFilePath AND id != :excludeTrackId
    """
  )
  suspend fun countOtherActiveTracksUsingLocalFile(
    localFilePath: String,
    excludeTrackId: String
  ): Int

  @Query(
    """
    UPDATE tracks
    SET download_state = 'DOWNLOADED', local_file_path = :localFilePath,
        file_size_bytes = CASE WHEN :fileSizeBytes > 0 THEN :fileSizeBytes ELSE file_size_bytes END,
        updated_at = :timestampMs
    WHERE deleted_at IS NULL AND provider = :provider AND remote_file_id = :remoteFileId
    """
  )
  suspend fun markDownloadedByRemoteFile(
    provider: String,
    remoteFileId: String,
    localFilePath: String,
    fileSizeBytes: Long,
    timestampMs: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE tracks
    SET download_state = :downloadState, updated_at = :timestampMs
    WHERE deleted_at IS NULL AND provider = :provider AND remote_file_id = :remoteFileId
      AND download_state != 'DOWNLOADED'
    """
  )
  suspend fun updateDownloadStateByRemoteFile(
    provider: String,
    remoteFileId: String,
    downloadState: String,
    timestampMs: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE tracks
    SET download_state = 'NOT_DOWNLOADED', local_file_path = NULL, updated_at = :timestampMs
    WHERE id = :trackId AND provider != 'local'
    """
  )
  suspend fun clearOfflineFile(trackId: String, timestampMs: Long = System.currentTimeMillis())

  @Query(
    """
    UPDATE tracks
    SET download_state = 'NOT_DOWNLOADED', local_file_path = NULL, updated_at = :timestampMs
    WHERE provider != 'local' AND (local_file_path IS NOT NULL OR download_state != 'NOT_DOWNLOADED')
    """
  )
  suspend fun clearAllOfflineFiles(timestampMs: Long = System.currentTimeMillis())

  @Query(
    """
    UPDATE tracks
    SET artwork_url = :artworkUrl, updated_at = :timestampMs
    WHERE id = :trackId
    """
  )
  suspend fun updateArtworkUrl(
    trackId: String,
    artworkUrl: String,
    timestampMs: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE tracks
    SET title = :title, artist = :artist, updated_at = :timestampMs, sync_state = 'DIRTY'
    WHERE id = :trackId
    """
  )
  suspend fun updateTitleAndArtist(
    trackId: String,
    title: String,
    artist: String,
    timestampMs: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE tracks
    SET title = :title, artist = :artist, album = :album, genre = :genre,
        artwork_url = :artworkUrl, updated_at = :timestampMs, sync_state = 'DIRTY'
    WHERE id = :trackId
    """
  )
  suspend fun updateEditableMetadata(
    trackId: String,
    title: String,
    artist: String,
    album: String,
    genre: String?,
    artworkUrl: String?,
    timestampMs: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE tracks
    SET mime_type = COALESCE(NULLIF(:mimeType, ''), mime_type),
        bitrate_kbps = COALESCE(:bitrateKbps, bitrate_kbps),
        sample_rate_hz = COALESCE(:sampleRateHz, sample_rate_hz)
    WHERE id = :trackId
    """
  )
  suspend fun updateAudioTechInfo(
    trackId: String,
    mimeType: String?,
    bitrateKbps: Int?,
    sampleRateHz: Int?
  )

  @Query("SELECT * FROM tracks WHERE saved_source_id = :sourceId AND deleted_at IS NULL")
  suspend fun getBySourceId(sourceId: String): List<TrackEntity>

  @Query("SELECT COUNT(*) FROM tracks WHERE saved_source_id = :sourceId AND deleted_at IS NULL")
  suspend fun countActiveBySourceId(sourceId: String): Int

  @Query("SELECT * FROM tracks WHERE deleted_at IS NULL AND provider != 'local'")
  suspend fun getAllActiveCloudTracks(): List<TrackEntity>

  @Query(
    """
    UPDATE tracks
    SET deleted_at = :timestampMs, local_file_path = NULL, download_state = 'NOT_DOWNLOADED',
        updated_at = :timestampMs, sync_state = 'PENDING_DELETE'
    WHERE saved_source_id = :sourceId AND deleted_at IS NULL
    """
  )
  suspend fun softDeleteBySourceId(sourceId: String, timestampMs: Long = System.currentTimeMillis())

  @Query(
    """
    UPDATE tracks
    SET deleted_at = :timestampMs, local_file_path = NULL, download_state = 'NOT_DOWNLOADED',
        updated_at = :timestampMs, sync_state = 'SYNCED'
    WHERE saved_source_id = :sourceId AND deleted_at IS NULL
    """
  )
  suspend fun cascadeRemoteDeleteBySourceId(sourceId: String, timestampMs: Long = System.currentTimeMillis())

  @Query(
    """
    UPDATE tracks
    SET deleted_at = :timestampMs, local_file_path = NULL, download_state = 'NOT_DOWNLOADED',
        updated_at = :timestampMs, sync_state = 'PENDING_DELETE'
    WHERE id IN (:trackIds) AND deleted_at IS NULL
    """
  )
  suspend fun softDeleteByIds(trackIds: List<String>, timestampMs: Long = System.currentTimeMillis())

  @Query(
    """
    UPDATE tracks
    SET deleted_at = :timestampMs, local_file_path = NULL, download_state = 'NOT_DOWNLOADED',
        updated_at = :timestampMs, sync_state = 'SYNCED'
    WHERE id IN (:trackIds) AND deleted_at IS NULL
    """
  )
  suspend fun markRemoteDeletedByIds(trackIds: List<String>, timestampMs: Long = System.currentTimeMillis())

  @Query("SELECT * FROM tracks WHERE sync_state IN ('DIRTY', 'PENDING_DELETE') AND provider != 'local'")
  suspend fun getPendingSyncCloudTracks(): List<TrackEntity>

  @Query("UPDATE tracks SET sync_state = 'SYNCED' WHERE id IN (:ids)")
  suspend fun markSynced(ids: List<String>)

  @Query(
    """
    UPDATE tracks
    SET deleted_at = :timestampMs, local_file_path = NULL, download_state = 'NOT_DOWNLOADED',
        updated_at = :timestampMs, sync_state = 'PENDING_DELETE'
    WHERE id = :trackId
    """
  )
  suspend fun softDelete(trackId: String, timestampMs: Long = System.currentTimeMillis())
}

@Dao
interface PlaylistDao {
  @Query("SELECT * FROM playlists WHERE deleted_at IS NULL ORDER BY updated_at DESC")
  fun observePlaylists(): Flow<List<PlaylistEntity>>

  @Query("SELECT * FROM playlists WHERE deleted_at IS NULL ORDER BY updated_at DESC")
  suspend fun getAllActive(): List<PlaylistEntity>

  @Query("SELECT COUNT(*) FROM playlists WHERE deleted_at IS NULL")
  fun observePlaylistCount(): Flow<Int>

  @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
  suspend fun getByIdIncludingDeleted(playlistId: String): PlaylistEntity?

  @Query("SELECT * FROM playlists WHERE sync_state IN ('DIRTY', 'PENDING_DELETE')")
  suspend fun getPendingSync(): List<PlaylistEntity>

  @Query("UPDATE playlists SET sync_state = 'SYNCED' WHERE id IN (:ids)")
  suspend fun markSynced(ids: List<String>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(playlist: PlaylistEntity)

  @Query(
    """
    UPDATE playlists
    SET name = :name, description = :description, updated_at = :updatedAt, sync_state = 'DIRTY'
    WHERE id = :playlistId
    """
  )
  suspend fun updateDetails(
    playlistId: String,
    name: String,
    description: String?,
    updatedAt: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE playlists
    SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = 'PENDING_DELETE'
    WHERE id = :playlistId
    """
  )
  suspend fun softDelete(playlistId: String, deletedAt: Long = System.currentTimeMillis())
}

@Dao
interface PlaylistTrackDao {
  @Query(
    """
    SELECT t.* FROM tracks t
    INNER JOIN playlist_tracks pt ON pt.track_id = t.id
    WHERE pt.playlist_id = :playlistId
      AND pt.deleted_at IS NULL
      AND t.deleted_at IS NULL
    ORDER BY pt.position ASC, pt.added_at ASC
    """
  )
  fun observeTracksForPlaylist(playlistId: String): Flow<List<TrackEntity>>

  @Query("SELECT * FROM playlist_tracks WHERE deleted_at IS NULL ORDER BY position ASC, added_at ASC")
  fun observeAllActiveEntries(): Flow<List<PlaylistTrackEntity>>

  @Query("SELECT * FROM playlist_tracks WHERE deleted_at IS NULL ORDER BY position ASC, added_at ASC")
  suspend fun getAllActive(): List<PlaylistTrackEntity>

  @Query("SELECT * FROM playlist_tracks WHERE playlist_id = :playlistId AND deleted_at IS NULL ORDER BY position ASC, added_at ASC")
  suspend fun getActiveEntries(playlistId: String): List<PlaylistTrackEntity>

  @Query("SELECT * FROM playlist_tracks WHERE id = :entryId LIMIT 1")
  suspend fun getByIdIncludingDeleted(entryId: String): PlaylistTrackEntity?

  @Query("SELECT * FROM playlist_tracks WHERE playlist_id = :playlistId AND track_id = :trackId LIMIT 1")
  suspend fun findByPlaylistAndTrack(playlistId: String, trackId: String): PlaylistTrackEntity?

  @Query("SELECT * FROM playlist_tracks WHERE sync_state IN ('DIRTY', 'PENDING_DELETE')")
  suspend fun getPendingSync(): List<PlaylistTrackEntity>

  @Query("UPDATE playlist_tracks SET sync_state = 'SYNCED' WHERE id IN (:ids)")
  suspend fun markSynced(ids: List<String>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entry: PlaylistTrackEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(entries: List<PlaylistTrackEntity>)

  @Query(
    """
    UPDATE playlist_tracks
    SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = 'PENDING_DELETE'
    WHERE playlist_id = :playlistId AND track_id = :trackId AND deleted_at IS NULL
    """
  )
  suspend fun softDeleteByPlaylistAndTrack(
    playlistId: String,
    trackId: String,
    deletedAt: Long = System.currentTimeMillis()
  )

  @Query(
    """
    UPDATE playlist_tracks
    SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = 'PENDING_DELETE'
    WHERE playlist_id = :playlistId AND deleted_at IS NULL
    """
  )
  suspend fun softDeleteByPlaylistId(playlistId: String, deletedAt: Long = System.currentTimeMillis())
}

@Dao
interface EqPresetDao {
  @Query("SELECT * FROM eq_presets WHERE deleted_at IS NULL ORDER BY is_system DESC, name ASC")
  fun observePresets(): Flow<List<EqPresetEntity>>

  @Query("SELECT * FROM eq_presets WHERE deleted_at IS NULL ORDER BY is_system DESC, name ASC")
  suspend fun getAllActive(): List<EqPresetEntity>

  @Query("SELECT * FROM eq_presets WHERE id = :presetId AND deleted_at IS NULL LIMIT 1")
  suspend fun getById(presetId: String): EqPresetEntity?

  @Query("SELECT * FROM eq_presets WHERE id = :presetId LIMIT 1")
  suspend fun getByIdIncludingDeleted(presetId: String): EqPresetEntity?

  @Query("SELECT * FROM eq_presets WHERE assigned_device_key = :deviceKey AND deleted_at IS NULL LIMIT 1")
  suspend fun findByAssignedDevice(deviceKey: String): EqPresetEntity?

  @Query("SELECT * FROM eq_presets WHERE deleted_at IS NULL AND is_system = 0 ORDER BY name ASC")
  suspend fun getAllCustomActive(): List<EqPresetEntity>

  @Query("SELECT * FROM eq_presets WHERE is_system = 0 AND sync_state IN ('DIRTY', 'PENDING_DELETE')")
  suspend fun getPendingSyncCustom(): List<EqPresetEntity>

  @Query("UPDATE eq_presets SET sync_state = 'SYNCED' WHERE id IN (:ids)")
  suspend fun markSynced(ids: List<String>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(preset: EqPresetEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(presets: List<EqPresetEntity>)

  @Query("UPDATE eq_presets SET assigned_device_key = NULL, updated_at = :timestampMs, sync_state = 'DIRTY' WHERE assigned_device_key = :deviceKey")
  suspend fun clearDeviceAssignment(deviceKey: String, timestampMs: Long = System.currentTimeMillis())

  @Query("UPDATE eq_presets SET assigned_device_key = :deviceKey, updated_at = :timestampMs, sync_state = 'DIRTY' WHERE id = :presetId")
  suspend fun assignToDevice(presetId: String, deviceKey: String, timestampMs: Long = System.currentTimeMillis())

  @Query("UPDATE eq_presets SET peq_bands_json = :peqBandsJson WHERE id = :presetId AND is_system = 0")
  suspend fun updatePeqBandsJsonLocal(presetId: String, peqBandsJson: String?)

  @Query("UPDATE eq_presets SET deleted_at = :timestampMs, updated_at = :timestampMs, sync_state = 'PENDING_DELETE' WHERE id = :presetId AND is_system = 0")
  suspend fun softDeleteCustom(presetId: String, timestampMs: Long = System.currentTimeMillis())
}

@Dao
interface TrackLyricsDao {
  @Query("SELECT * FROM track_lyrics WHERE deleted_at IS NULL")
  suspend fun getAll(): List<TrackLyricsEntity>

  @Query("SELECT * FROM track_lyrics WHERE track_id = :trackId AND deleted_at IS NULL LIMIT 1")
  fun observeByTrackId(trackId: String): Flow<TrackLyricsEntity?>

  @Query("SELECT * FROM track_lyrics WHERE track_id = :trackId AND deleted_at IS NULL LIMIT 1")
  suspend fun getByTrackId(trackId: String): TrackLyricsEntity?

  @Query("SELECT * FROM track_lyrics WHERE track_id = :trackId LIMIT 1")
  suspend fun getByTrackIdIncludingDeleted(trackId: String): TrackLyricsEntity?

  @Query("SELECT * FROM track_lyrics WHERE sync_state IN ('DIRTY', 'PENDING_DELETE')")
  suspend fun getPendingSync(): List<TrackLyricsEntity>

  @Query("UPDATE track_lyrics SET sync_state = 'SYNCED' WHERE track_id IN (:trackIds)")
  suspend fun markSynced(trackIds: List<String>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(lyrics: TrackLyricsEntity)

  @Query("UPDATE track_lyrics SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = 'PENDING_DELETE' WHERE track_id = :trackId")
  suspend fun softDeleteByTrackId(trackId: String, deletedAt: Long = System.currentTimeMillis())

  @Query("DELETE FROM track_lyrics WHERE track_id = :trackId")
  suspend fun deleteByTrackId(trackId: String)
}
