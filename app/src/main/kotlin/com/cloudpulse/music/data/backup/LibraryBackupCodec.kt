package com.cloudpulse.music.data.backup

import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.data.local.PlaylistEntity
import com.cloudpulse.music.data.local.PlaylistTrackEntity
import com.cloudpulse.music.data.local.SavedSourceEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.local.TrackLyricsEntity
import com.cloudpulse.music.domain.model.SyncState
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BackupSavedSource(
  val id: String,
  val sourceType: String,
  val displayName: String,
  val remoteId: String? = null,
  val remotePath: String? = null,
  val streamUrl: String? = null,
  val autoSync: Boolean = true,
  val lastScannedAtEpochMs: Long? = null,
  val updatedAtEpochMs: Long = 0L
)

@Serializable
data class BackupTrack(
  val id: String,
  val savedSourceId: String? = null,
  val provider: String,
  val remoteFileId: String,
  val title: String,
  val artist: String = "Unknown Artist",
  val album: String = "Unknown Album",
  val albumArtist: String? = null,
  val genre: String? = null,
  val durationMs: Long = 0L,
  val fileSizeBytes: Long = 0L,
  val mimeType: String? = null,
  val artworkUrl: String? = null,
  val isFavorite: Boolean = false,
  val playCount: Int = 0,
  val lastPositionMs: Long = 0L,
  val lastPlayedAtEpochMs: Long? = null,
  val cueStartMs: Long? = null,
  val cueEndMs: Long? = null,
  val cueTrackNumber: Int = 0,
  val updatedAtEpochMs: Long = 0L
)

@Serializable
data class BackupPlaylist(
  val id: String,
  val name: String,
  val description: String? = null,
  val coverUrl: String? = null,
  val isPinnedOffline: Boolean = false,
  val updatedAtEpochMs: Long = 0L
)

@Serializable
data class BackupPlaylistTrack(
  val id: String,
  val playlistId: String,
  val trackId: String,
  val position: Int = 0,
  val addedAtEpochMs: Long = 0L,
  val updatedAtEpochMs: Long = 0L
)

@Serializable
data class BackupLyrics(
  val trackId: String,
  val syncedLrc: String? = null,
  val plainLyrics: String? = null,
  val source: String = "manual",
  val updatedAtEpochMs: Long = 0L
)

@Serializable
data class BackupEqPreset(
  val id: String,
  val name: String,
  val preampDb: Float = 0f,
  val bassBoostDb: Float = 0f,
  val trebleDb: Float = 0f,
  val virtualizerStrength: Int = 0,
  val limiterEnabled: Boolean = true,
  val bandsDbJson: String = "[0,0,0,0,0,0,0,0,0,0]",
  val peqBandsJson: String? = null,
  val assignedDeviceKey: String? = null,
  val updatedAtEpochMs: Long = 0L
)

@Serializable
data class LibraryBackupPayload(
  val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
  val appName: String = "Music-C",
  val exportedAtEpochMs: Long = System.currentTimeMillis(),
  val savedSources: List<BackupSavedSource> = emptyList(),
  val tracks: List<BackupTrack> = emptyList(),
  val playlists: List<BackupPlaylist> = emptyList(),
  val playlistTracks: List<BackupPlaylistTrack> = emptyList(),
  val lyrics: List<BackupLyrics> = emptyList(),
  val customEqPresets: List<BackupEqPreset> = emptyList()
) {
  companion object {
    const val CURRENT_SCHEMA_VERSION = 1
  }
}

/**
 * Pure-Kotlin JSON serializer/deserializer for portable Music-C offline library backups.
 * Strictly excludes OAuth tokens, Gemini API keys, and device-specific local file paths.
 */
object LibraryBackupCodec {
  private val json = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  fun buildPayload(
    sources: List<SavedSourceEntity>,
    tracks: List<TrackEntity>,
    playlists: List<PlaylistEntity>,
    playlistTracks: List<PlaylistTrackEntity>,
    lyrics: List<TrackLyricsEntity>,
    customEqPresets: List<EqPresetEntity>,
    exportedAtEpochMs: Long = System.currentTimeMillis()
  ): LibraryBackupPayload = LibraryBackupPayload(
    schemaVersion = LibraryBackupPayload.CURRENT_SCHEMA_VERSION,
    appName = "Music-C",
    exportedAtEpochMs = exportedAtEpochMs,
    savedSources = sources.filter { it.deletedAtEpochMs == null }.map { src ->
      BackupSavedSource(
        id = src.id,
        sourceType = src.sourceType,
        displayName = src.displayName,
        remoteId = src.remoteId,
        remotePath = src.remotePath,
        streamUrl = src.streamUrl,
        autoSync = src.autoSync,
        lastScannedAtEpochMs = src.lastScannedAtEpochMs,
        updatedAtEpochMs = src.updatedAtEpochMs
      )
    },
    tracks = tracks.filter { it.deletedAtEpochMs == null }.map { t ->
      val portableArt = t.artworkUrl?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
      }
      BackupTrack(
        id = t.id,
        savedSourceId = t.savedSourceId,
        provider = t.provider,
        remoteFileId = t.remoteFileId,
        title = t.title,
        artist = t.artist,
        album = t.album,
        albumArtist = t.albumArtist,
        genre = t.genre,
        durationMs = t.durationMs,
        fileSizeBytes = t.fileSizeBytes,
        mimeType = t.mimeType,
        artworkUrl = portableArt,
        isFavorite = t.isFavorite,
        playCount = t.playCount,
        lastPositionMs = t.lastPositionMs,
        lastPlayedAtEpochMs = t.lastPlayedAtEpochMs,
        cueStartMs = t.cueStartMs,
        cueEndMs = t.cueEndMs,
        cueTrackNumber = t.cueTrackNumber,
        updatedAtEpochMs = t.updatedAtEpochMs
      )
    },
    playlists = playlists.filter { it.deletedAtEpochMs == null }.map { pl ->
      BackupPlaylist(
        id = pl.id,
        name = pl.name,
        description = pl.description,
        coverUrl = pl.coverUrl?.takeIf { it.startsWith("http", ignoreCase = true) },
        isPinnedOffline = pl.isPinnedOffline,
        updatedAtEpochMs = pl.updatedAtEpochMs
      )
    },
    playlistTracks = playlistTracks.filter { it.deletedAtEpochMs == null }.map { pt ->
      BackupPlaylistTrack(
        id = pt.id,
        playlistId = pt.playlistId,
        trackId = pt.trackId,
        position = pt.position,
        addedAtEpochMs = pt.addedAtEpochMs,
        updatedAtEpochMs = pt.updatedAtEpochMs
      )
    },
    lyrics = lyrics.map { l ->
      BackupLyrics(
        trackId = l.trackId,
        syncedLrc = l.syncedLrc,
        plainLyrics = l.plainLyrics,
        source = l.source,
        updatedAtEpochMs = l.updatedAtEpochMs
      )
    },
    customEqPresets = customEqPresets.filter { !it.isSystem && it.deletedAtEpochMs == null }.map { eq ->
      BackupEqPreset(
        id = eq.id,
        name = eq.name,
        preampDb = eq.preampDb,
        bassBoostDb = eq.bassBoostDb,
        trebleDb = eq.trebleDb,
        virtualizerStrength = eq.virtualizerStrength,
        limiterEnabled = eq.limiterEnabled,
        bandsDbJson = eq.bandsDbJson,
        peqBandsJson = eq.peqBandsJson,
        assignedDeviceKey = eq.assignedDeviceKey,
        updatedAtEpochMs = eq.updatedAtEpochMs
      )
    }
  )

  fun encode(payload: LibraryBackupPayload): String = json.encodeToString(payload)

  fun decode(rawJson: String): Result<LibraryBackupPayload> = runCatching {
    val clean = rawJson.trim()
    require(clean.isNotEmpty()) { "File sao lưu JSON bị rỗng." }
    val payload = json.decodeFromString<LibraryBackupPayload>(clean)
    require(payload.schemaVersion >= 1) { "Phiên bản file sao lưu không hợp lệ." }
    payload
  }

  fun toSavedSourceEntity(dto: BackupSavedSource): SavedSourceEntity = SavedSourceEntity(
    id = dto.id,
    cloudAccountId = null,
    sourceType = dto.sourceType,
    displayName = dto.displayName,
    remoteId = dto.remoteId,
    remotePath = dto.remotePath,
    streamUrl = dto.streamUrl,
    autoSync = dto.autoSync,
    lastScannedAtEpochMs = dto.lastScannedAtEpochMs,
    updatedAtEpochMs = dto.updatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
    deletedAtEpochMs = null,
    syncState = SyncState.DIRTY.name
  )

  fun toTrackEntity(dto: BackupTrack): TrackEntity = TrackEntity(
    id = dto.id,
    savedSourceId = dto.savedSourceId,
    cloudAccountId = null,
    provider = dto.provider,
    remoteFileId = dto.remoteFileId,
    title = dto.title,
    artist = dto.artist,
    album = dto.album,
    albumArtist = dto.albumArtist,
    genre = dto.genre,
    durationMs = dto.durationMs,
    fileSizeBytes = dto.fileSizeBytes,
    mimeType = dto.mimeType,
    artworkUrl = dto.artworkUrl,
    isFavorite = dto.isFavorite,
    playCount = dto.playCount,
    lastPositionMs = dto.lastPositionMs,
    lastPlayedAtEpochMs = dto.lastPlayedAtEpochMs,
    cueStartMs = dto.cueStartMs,
    cueEndMs = dto.cueEndMs,
    cueTrackNumber = dto.cueTrackNumber,
    updatedAtEpochMs = dto.updatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
    deletedAtEpochMs = null,
    syncState = SyncState.DIRTY.name
  )

  fun toPlaylistEntity(dto: BackupPlaylist): PlaylistEntity = PlaylistEntity(
    id = dto.id,
    name = dto.name,
    description = dto.description,
    coverUrl = dto.coverUrl,
    isPinnedOffline = dto.isPinnedOffline,
    updatedAtEpochMs = dto.updatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
    deletedAtEpochMs = null,
    syncState = SyncState.DIRTY.name
  )

  fun toPlaylistTrackEntity(dto: BackupPlaylistTrack): PlaylistTrackEntity = PlaylistTrackEntity(
    id = dto.id,
    playlistId = dto.playlistId,
    trackId = dto.trackId,
    position = dto.position,
    addedAtEpochMs = dto.addedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
    updatedAtEpochMs = dto.updatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
    deletedAtEpochMs = null,
    syncState = SyncState.DIRTY.name
  )

  fun toLyricsEntity(dto: BackupLyrics): TrackLyricsEntity = TrackLyricsEntity(
    trackId = dto.trackId,
    syncedLrc = dto.syncedLrc,
    plainLyrics = dto.plainLyrics,
    source = dto.source,
    updatedAtEpochMs = dto.updatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis()
  )

  fun toEqPresetEntity(dto: BackupEqPreset): EqPresetEntity = EqPresetEntity(
    id = dto.id,
    name = dto.name,
    isSystem = false,
    preampDb = dto.preampDb,
    bassBoostDb = dto.bassBoostDb,
    trebleDb = dto.trebleDb,
    virtualizerStrength = dto.virtualizerStrength,
    limiterEnabled = dto.limiterEnabled,
    bandsDbJson = dto.bandsDbJson,
    peqBandsJson = dto.peqBandsJson,
    assignedDeviceKey = dto.assignedDeviceKey,
    updatedAtEpochMs = dto.updatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
    deletedAtEpochMs = null,
    syncState = SyncState.DIRTY.name
  )
}
