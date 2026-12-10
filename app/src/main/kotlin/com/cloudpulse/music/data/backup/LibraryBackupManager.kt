package com.cloudpulse.music.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.cloudpulse.music.data.local.CloudPulseDatabase
import com.cloudpulse.music.domain.model.SyncState
import com.cloudpulse.music.sync.MergeDecision
import com.cloudpulse.music.sync.SyncConflictResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

data class BackupStats(
  val sourcesCount: Int,
  val tracksCount: Int,
  val playlistsCount: Int,
  val lyricsCount: Int,
  val eqPresetsCount: Int
)

/**
 * Performs offline JSON Export & Smart Import via Android Storage Access Framework (SAF).
 */
class LibraryBackupManager(
  private val appContext: Context,
  private val database: CloudPulseDatabase
) {

  suspend fun exportToUri(uri: Uri): Result<BackupStats> = withContext(Dispatchers.IO) {
    runCatching {
      val sources = database.savedSourceDao().getAllActive()
      val tracks = database.trackDao().getAllActive()
      val playlists = database.playlistDao().getAllActive()
      val playlistTracks = database.playlistTrackDao().getAllActive()
      val lyrics = database.trackLyricsDao().getAll()
      val eqPresets = database.eqPresetDao().getAllCustomActive()

      val payload = LibraryBackupCodec.buildPayload(
        sources = sources,
        tracks = tracks,
        playlists = playlists,
        playlistTracks = playlistTracks,
        lyrics = lyrics,
        customEqPresets = eqPresets
      )
      val encodedJson = LibraryBackupCodec.encode(payload)

      appContext.contentResolver.openOutputStream(uri)?.use { out ->
        out.write(encodedJson.toByteArray(Charsets.UTF_8))
        out.flush()
      } ?: throw IOException("Không thể mở file đích để ghi dữ liệu sao lưu.")

      BackupStats(
        sourcesCount = payload.savedSources.size,
        tracksCount = payload.tracks.size,
        playlistsCount = payload.playlists.size,
        lyricsCount = payload.lyrics.size,
        eqPresetsCount = payload.customEqPresets.size
      )
    }
  }

  suspend fun importFromUri(uri: Uri): Result<BackupStats> = withContext(Dispatchers.IO) {
    runCatching {
      val rawJson = appContext.contentResolver.openInputStream(uri)?.use { input ->
        input.readBytes().toString(Charsets.UTF_8)
      } ?: throw IOException("Không thể đọc file sao lưu đã chọn.")

      val payload = LibraryBackupCodec.decode(rawJson).getOrThrow()

      var sourcesImported = 0
      var tracksImported = 0
      var playlistsImported = 0
      var lyricsImported = 0
      var eqImported = 0

      database.withTransaction {
        // 1. Saved Sources
        for (dto in payload.savedSources) {
          val candidate = LibraryBackupCodec.toSavedSourceEntity(dto)
          val local = database.savedSourceDao().getByIdIncludingDeleted(candidate.id)
          val shouldApply = local == null ||
            local.deletedAtEpochMs != null ||
            SyncConflictResolver.decideLastWriteWins(
              local.updatedAtEpochMs,
              local.deletedAtEpochMs,
              candidate.updatedAtEpochMs,
              null
            ) == MergeDecision.APPLY_REMOTE
          if (shouldApply) {
            database.savedSourceDao().upsert(candidate)
            sourcesImported++
          }
        }

        // 2. Tracks (preserving existing local offline files & embedded artwork)
        for (dto in payload.tracks) {
          val candidate = LibraryBackupCodec.toTrackEntity(dto)
          val local = database.trackDao().getById(candidate.id)
          val shouldApply = local == null ||
            local.deletedAtEpochMs != null ||
            SyncConflictResolver.decideLastWriteWins(
              local.updatedAtEpochMs,
              local.deletedAtEpochMs,
              candidate.updatedAtEpochMs,
              null
            ) == MergeDecision.APPLY_REMOTE
          if (shouldApply) {
            val safeSourceId = candidate.savedSourceId?.takeIf {
              database.savedSourceDao().getByIdIncludingDeleted(it) != null
            }
            val merged = SyncConflictResolver.mergeRemoteTrackPreservingLocalOffline(
              local = local,
              remote = candidate.copy(savedSourceId = safeSourceId)
            ).copy(syncState = SyncState.DIRTY.name)
            database.trackDao().upsert(merged)
            tracksImported++
          }
        }

        // 3. Playlists
        for (dto in payload.playlists) {
          val candidate = LibraryBackupCodec.toPlaylistEntity(dto)
          val local = database.playlistDao().getByIdIncludingDeleted(candidate.id)
          val shouldApply = local == null ||
            local.deletedAtEpochMs != null ||
            SyncConflictResolver.decideLastWriteWins(
              local.updatedAtEpochMs,
              local.deletedAtEpochMs,
              candidate.updatedAtEpochMs,
              null
            ) == MergeDecision.APPLY_REMOTE
          if (shouldApply) {
            database.playlistDao().upsert(candidate)
            playlistsImported++
          }
        }

        // 4. Playlist Tracks
        for (dto in payload.playlistTracks) {
          val candidate = LibraryBackupCodec.toPlaylistTrackEntity(dto)
          val hasPl = database.playlistDao().getByIdIncludingDeleted(candidate.playlistId) != null
          val hasTrack = database.trackDao().getById(candidate.trackId) != null
          if (!hasPl || !hasTrack) continue

          val existing = database.playlistTrackDao().findByPlaylistAndTrack(candidate.playlistId, candidate.trackId)
          if (existing == null || existing.deletedAtEpochMs != null) {
            database.playlistTrackDao().upsert(candidate)
          }
        }

        // 5. Lyrics
        for (dto in payload.lyrics) {
          val candidate = LibraryBackupCodec.toLyricsEntity(dto)
          val existing = database.trackLyricsDao().getByTrackId(candidate.trackId)
          if (existing == null || candidate.updatedAtEpochMs >= existing.updatedAtEpochMs) {
            database.trackLyricsDao().upsert(candidate)
            lyricsImported++
          }
        }

        // 6. Custom EQ Presets
        for (dto in payload.customEqPresets) {
          val candidate = LibraryBackupCodec.toEqPresetEntity(dto)
          val local = database.eqPresetDao().getByIdIncludingDeleted(candidate.id)
          val shouldApply = local == null ||
            local.deletedAtEpochMs != null ||
            SyncConflictResolver.decideLastWriteWins(
              local.updatedAtEpochMs,
              local.deletedAtEpochMs,
              candidate.updatedAtEpochMs,
              null
            ) == MergeDecision.APPLY_REMOTE
          if (shouldApply) {
            database.eqPresetDao().upsert(candidate)
            eqImported++
          }
        }
      }

      BackupStats(
        sourcesCount = sourcesImported,
        tracksCount = tracksImported,
        playlistsCount = playlistsImported,
        lyricsCount = lyricsImported,
        eqPresetsCount = eqImported
      )
    }
  }
}
