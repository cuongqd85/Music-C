package com.cloudpulse.music.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.SyncState
import java.util.UUID

@Entity(
  tableName = "cloud_accounts",
  indices = [Index("provider"), Index("sync_state")]
)
data class CloudAccountEntity(
  @PrimaryKey val id: String = UUID.randomUUID().toString(),
  val provider: String,
  @ColumnInfo(name = "account_label") val accountLabel: String,
  @ColumnInfo(name = "provider_account_id") val providerAccountId: String? = null,
  @ColumnInfo(name = "account_email") val accountEmail: String? = null,
  @ColumnInfo(name = "server_url") val serverUrl: String? = null,
  @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "deleted_at") val deletedAtEpochMs: Long? = null,
  @ColumnInfo(name = "sync_state") val syncState: String = SyncState.DIRTY.name
)

@Entity(
  tableName = "saved_sources",
  foreignKeys = [
    ForeignKey(
      entity = CloudAccountEntity::class,
      parentColumns = ["id"],
      childColumns = ["cloud_account_id"],
      onDelete = ForeignKey.SET_NULL
    )
  ],
  indices = [Index("cloud_account_id"), Index("sync_state")]
)
data class SavedSourceEntity(
  @PrimaryKey val id: String = UUID.randomUUID().toString(),
  @ColumnInfo(name = "cloud_account_id") val cloudAccountId: String? = null,
  @ColumnInfo(name = "source_type") val sourceType: String,
  @ColumnInfo(name = "display_name") val displayName: String,
  @ColumnInfo(name = "remote_id") val remoteId: String? = null,
  @ColumnInfo(name = "remote_path") val remotePath: String? = null,
  @ColumnInfo(name = "stream_url") val streamUrl: String? = null,
  @ColumnInfo(name = "auto_sync") val autoSync: Boolean = true,
  @ColumnInfo(name = "last_scanned_at") val lastScannedAtEpochMs: Long? = null,
  @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "deleted_at") val deletedAtEpochMs: Long? = null,
  @ColumnInfo(name = "sync_state") val syncState: String = SyncState.DIRTY.name
)

@Entity(
  tableName = "tracks",
  foreignKeys = [
    ForeignKey(
      entity = SavedSourceEntity::class,
      parentColumns = ["id"],
      childColumns = ["saved_source_id"],
      onDelete = ForeignKey.SET_NULL
    ),
    ForeignKey(
      entity = CloudAccountEntity::class,
      parentColumns = ["id"],
      childColumns = ["cloud_account_id"],
      onDelete = ForeignKey.SET_NULL
    )
  ],
  indices = [
    Index("saved_source_id"),
    Index("cloud_account_id"),
    Index(value = ["provider", "remote_file_id", "cue_track_number"], unique = true),
    Index("is_favorite"),
    Index("download_state"),
    Index("sync_state")
  ]
)
data class TrackEntity(
  @PrimaryKey val id: String = UUID.randomUUID().toString(),
  @ColumnInfo(name = "saved_source_id") val savedSourceId: String? = null,
  @ColumnInfo(name = "cloud_account_id") val cloudAccountId: String? = null,
  val provider: String,
  @ColumnInfo(name = "remote_file_id") val remoteFileId: String,
  val title: String,
  val artist: String = "Unknown Artist",
  val album: String = "Unknown Album",
  @ColumnInfo(name = "album_artist") val albumArtist: String? = null,
  val genre: String? = null,
  @ColumnInfo(name = "duration_ms") val durationMs: Long = 0L,
  @ColumnInfo(name = "file_size_bytes") val fileSizeBytes: Long = 0L,
  @ColumnInfo(name = "mime_type") val mimeType: String? = null,
  @ColumnInfo(name = "bitrate_kbps") val bitrateKbps: Int? = null,
  @ColumnInfo(name = "sample_rate_hz") val sampleRateHz: Int? = null,
  @ColumnInfo(name = "artwork_url") val artworkUrl: String? = null,
  @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
  @ColumnInfo(name = "play_count") val playCount: Int = 0,
  @ColumnInfo(name = "last_position_ms") val lastPositionMs: Long = 0L,
  @ColumnInfo(name = "last_played_at") val lastPlayedAtEpochMs: Long? = null,
  // Local-only offline download state
  @ColumnInfo(name = "local_file_path") val localFilePath: String? = null,
  @ColumnInfo(name = "download_state") val downloadState: String = DownloadState.NOT_DOWNLOADED.name,
  // CUE Sheet virtual track boundaries (null / 0 for regular single-song files)
  @ColumnInfo(name = "cue_start_ms") val cueStartMs: Long? = null,
  @ColumnInfo(name = "cue_end_ms") val cueEndMs: Long? = null,
  @ColumnInfo(name = "cue_track_number", defaultValue = "0") val cueTrackNumber: Int = 0,
  @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "deleted_at") val deletedAtEpochMs: Long? = null,
  @ColumnInfo(name = "sync_state") val syncState: String = SyncState.DIRTY.name
) {
  val isCueTrack: Boolean
    get() = cueStartMs != null || cueTrackNumber > 0
}

@Entity(
  tableName = "playlists",
  indices = [Index("sync_state")]
)
data class PlaylistEntity(
  @PrimaryKey val id: String = UUID.randomUUID().toString(),
  val name: String,
  val description: String? = null,
  @ColumnInfo(name = "cover_url") val coverUrl: String? = null,
  @ColumnInfo(name = "is_pinned_offline") val isPinnedOffline: Boolean = false,
  @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "deleted_at") val deletedAtEpochMs: Long? = null,
  @ColumnInfo(name = "sync_state") val syncState: String = SyncState.DIRTY.name
)

@Entity(
  tableName = "playlist_tracks",
  foreignKeys = [
    ForeignKey(
      entity = PlaylistEntity::class,
      parentColumns = ["id"],
      childColumns = ["playlist_id"],
      onDelete = ForeignKey.CASCADE
    ),
    ForeignKey(
      entity = TrackEntity::class,
      parentColumns = ["id"],
      childColumns = ["track_id"],
      onDelete = ForeignKey.CASCADE
    )
  ],
  indices = [Index("playlist_id", "position"), Index("track_id"), Index("sync_state")]
)
data class PlaylistTrackEntity(
  @PrimaryKey val id: String = UUID.randomUUID().toString(),
  @ColumnInfo(name = "playlist_id") val playlistId: String,
  @ColumnInfo(name = "track_id") val trackId: String,
  val position: Int = 0,
  @ColumnInfo(name = "added_at") val addedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "deleted_at") val deletedAtEpochMs: Long? = null,
  @ColumnInfo(name = "sync_state") val syncState: String = SyncState.DIRTY.name
)

@Entity(
  tableName = "eq_presets",
  indices = [Index("assigned_device_key"), Index("sync_state")]
)
data class EqPresetEntity(
  @PrimaryKey val id: String = UUID.randomUUID().toString(),
  val name: String,
  @ColumnInfo(name = "is_system") val isSystem: Boolean = false,
  @ColumnInfo(name = "preamp_db") val preampDb: Float = 0f,
  @ColumnInfo(name = "bass_boost_db") val bassBoostDb: Float = 0f,
  @ColumnInfo(name = "treble_db") val trebleDb: Float = 0f,
  @ColumnInfo(name = "virtualizer_strength") val virtualizerStrength: Int = 0,
  @ColumnInfo(name = "limiter_enabled") val limiterEnabled: Boolean = true,
  @ColumnInfo(name = "bands_db_json") val bandsDbJson: String = "[0,0,0,0,0,0,0,0,0,0]",
  @ColumnInfo(name = "peq_bands_json") val peqBandsJson: String? = null,
  @ColumnInfo(name = "assigned_device_key") val assignedDeviceKey: String? = null,
  @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "deleted_at") val deletedAtEpochMs: Long? = null,
  @ColumnInfo(name = "sync_state") val syncState: String = SyncState.DIRTY.name
)

@Entity(tableName = "track_lyrics")
data class TrackLyricsEntity(
  @PrimaryKey
  @ColumnInfo(name = "track_id")
  val trackId: String,
  @ColumnInfo(name = "synced_lrc")
  val syncedLrc: String? = null,
  @ColumnInfo(name = "plain_lyrics")
  val plainLyrics: String? = null,
  val source: String = "manual",
  @ColumnInfo(name = "updated_at")
  val updatedAtEpochMs: Long = System.currentTimeMillis(),
  @ColumnInfo(name = "sync_state")
  val syncState: String = SyncState.DIRTY.name,
  @ColumnInfo(name = "deleted_at")
  val deletedAtEpochMs: Long? = null
)
