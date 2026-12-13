package com.cloudpulse.music.sync

import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.local.SavedSourceEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.SourceType
import com.cloudpulse.music.domain.model.SyncState
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

enum class MergeDecision {
  KEEP_LOCAL,
  APPLY_REMOTE
}

/**
 * Pure-Kotlin 2-way conflict resolution (Last-Write-Wins + Soft-Delete dominance on tie)
 * and local offline-state preservation (unit-testable on JVM).
 */
object SyncConflictResolver {

  /**
   * Resolves a conflict between a local row and a remote Supabase row using Last-Write-Wins
   * on `updated_at`. On an exact timestamp tie, a soft-delete (`deleted_at != null`) wins
   * so deleted items never resurrect across devices.
   */
  fun decideLastWriteWins(
    localUpdatedAtMs: Long,
    localDeletedAtMs: Long?,
    remoteUpdatedAtMs: Long,
    remoteDeletedAtMs: Long?
  ): MergeDecision = when {
    remoteUpdatedAtMs > localUpdatedAtMs -> MergeDecision.APPLY_REMOTE
    localUpdatedAtMs > remoteUpdatedAtMs -> MergeDecision.KEEP_LOCAL
    remoteDeletedAtMs != null && localDeletedAtMs == null -> MergeDecision.APPLY_REMOTE
    else -> MergeDecision.KEEP_LOCAL
  }

  /**
   * Merges a winning remote [TrackEntity] into Room DB while strictly preserving
   * this device's local offline download state (`localFilePath`, `downloadState`)
   * and locally extracted embedded artwork (`file://...`) when remote artwork is absent.
   */
  fun mergeRemoteTrackPreservingLocalOffline(
    local: TrackEntity?,
    remote: TrackEntity
  ): TrackEntity {
    val isRemoteDeleted = remote.deletedAtEpochMs != null
    val preservedLocalPath = if (isRemoteDeleted) null else local?.localFilePath
    val preservedDownloadState = if (isRemoteDeleted) {
      DownloadState.NOT_DOWNLOADED.name
    } else {
      local?.downloadState ?: DownloadState.NOT_DOWNLOADED.name
    }
    val preservedArtwork = remote.artworkUrl?.takeIf { it.isNotBlank() }
      ?: local?.artworkUrl?.takeIf { it.isNotBlank() }

    return remote.copy(
      artworkUrl = preservedArtwork,
      localFilePath = preservedLocalPath,
      downloadState = preservedDownloadState,
      cueStartMs = if (isRemoteDeleted) null else (remote.cueStartMs ?: local?.cueStartMs),
      cueEndMs = if (isRemoteDeleted) null else (remote.cueEndMs ?: local?.cueEndMs),
      cueTrackNumber = if (isRemoteDeleted) {
        0
      } else if (remote.cueTrackNumber > 0) {
        remote.cueTrackNumber
      } else {
        local?.cueTrackNumber ?: 0
      },
      syncState = SyncState.SYNCED.name
    )
  }

  /**
   * Ensures an identifier is a valid RFC-4122 UUID string required by Postgres `uuid` columns.
   */
  fun ensureUuid(rawId: String): String {
    val clean = rawId.trim()
    return runCatching { UUID.fromString(clean).toString() }
      .getOrElse { UUID.nameUUIDFromBytes(clean.toByteArray(Charsets.UTF_8)).toString() }
  }

  fun epochMsToIso(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

  fun isoToEpochMs(isoString: String?): Long? {
    val clean = isoString?.trim().orEmpty()
    if (clean.isEmpty()) return null
    return runCatching { Instant.parse(clean).toEpochMilli() }
      .recoverCatching { OffsetDateTime.parse(clean).toInstant().toEpochMilli() }
      .getOrNull()
  }

  /**
   * Strips HTTP request URLs, headers, and Bearer JWT tokens from Supabase SDK exceptions
   * before showing error messages in the UI.
   */
  fun sanitizeErrorMessage(raw: String?, fallback: String): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return fallback
    val safeLines = text.lineSequence()
      .map { it.trim() }
      .takeWhile { line ->
        !line.startsWith("URL:", ignoreCase = true) &&
          !line.startsWith("Headers:", ignoreCase = true) &&
          !line.startsWith("Http Method:", ignoreCase = true) &&
          !line.contains("Authorization=", ignoreCase = true) &&
          !line.contains("Bearer ", ignoreCase = true)
      }
      .filter { it.isNotEmpty() && it != "Hint: null" && it != "Details: null" }
      .take(3)
      .toList()
    return safeLines.joinToString(" • ").ifBlank { fallback }
  }

  /**
   * Resolves the best local `cloudAccountId` on this device without depending rigidly on another
   * device's local UUID. Matches by exact ID -> providerAccountId -> email -> active account for
   * the same provider -> `null` (so Room FK constraints never fail and Drive rebind can attach later).
   */
  fun resolveLocalCloudAccountId(
    remoteAccountId: String?,
    remoteProvider: String?,
    remoteProviderAccountId: String?,
    remoteAccountEmail: String?,
    localActiveAccounts: List<CloudAccountEntity>
  ): String? {
    val active = localActiveAccounts.filter { it.deletedAtEpochMs == null }
    if (active.isEmpty()) return null

    val normalizedProvider = remoteProvider?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    val providerScoped = if (normalizedProvider != null) {
      active.filter { it.provider.equals(normalizedProvider, ignoreCase = true) }
    } else {
      active
    }

    if (!remoteAccountId.isNullOrBlank()) {
      providerScoped.firstOrNull { it.id == remoteAccountId }?.let { return it.id }
    }
    if (!remoteProviderAccountId.isNullOrBlank()) {
      providerScoped.firstOrNull {
        it.providerAccountId.equals(remoteProviderAccountId, ignoreCase = true)
      }?.let { return it.id }
    }
    if (!remoteAccountEmail.isNullOrBlank()) {
      providerScoped.firstOrNull {
        it.accountEmail.equals(remoteAccountEmail, ignoreCase = true)
      }?.let { return it.id }
    }
    if (normalizedProvider != null) {
      providerScoped.firstOrNull()?.let { return it.id }
    }
    return null
  }

  /**
   * Determines whether a pulled `SavedSource` represents a personal Google Drive folder source
   * (independent of whether `cloudAccountId` was populated on the originating device).
   */
  fun isPersonalGoogleDriveSource(
    cloudAccountId: String?,
    sourceType: String,
    remoteId: String?,
    remotePath: String?,
    streamUrl: String?
  ): Boolean {
    if (sourceType == SourceType.LOCAL_FOLDER.dbValue) return false
    if (!streamUrl.isNullOrBlank()) return false
    if (!cloudAccountId.isNullOrBlank()) return true
    if (!remoteId.isNullOrBlank() && !remoteId.contains(':')) {
      val path = remotePath.orEmpty()
      if (path.isBlank() || path.contains("Google Drive", ignoreCase = true)) {
        return true
      }
    }
    return false
  }

  /**
   * Computes the local `lastScannedAtEpochMs` when pulling a `SavedSource` from Supabase.
   * Never copies the originating device's `lastScannedAt` onto a fresh/empty local device so
   * auto-scan always populates newly synced sources on Phone & Android TV.
   */
  fun resolveLocalLastScannedAtOnPull(
    local: SavedSourceEntity?,
    remoteDeletedAtMs: Long?,
    remoteId: String?,
    remoteStreamUrl: String?,
    activeLocalTrackCount: Int
  ): Long? {
    if (remoteDeletedAtMs != null) return null
    if (local == null) return null
    if (local.deletedAtEpochMs != null) return null
    if (local.remoteId != remoteId || local.streamUrl != remoteStreamUrl) return null
    if (activeLocalTrackCount <= 0) return null
    return local.lastScannedAtEpochMs
  }

  /**
   * Returns local active cloud tracks (`provider != local`) whose backing `savedSourceId` is missing
   * or no longer active — used by Reconcile to purge orphaned albums left over from older versions.
   */
  fun findOrphanedCloudTracks(
    activeCloudTracks: List<TrackEntity>,
    activeSourceIds: Set<String>
  ): List<TrackEntity> = activeCloudTracks.filter { track ->
    track.deletedAtEpochMs == null &&
      track.provider != CloudProviderType.LOCAL.dbValue &&
      (track.savedSourceId.isNullOrBlank() || track.savedSourceId !in activeSourceIds)
  }

  /**
   * Returns local active non-local `SavedSource` rows that are already marked `SYNCED`
   * (or also `DIRTY` when [includeDirtyWhenPullOnly] is true on Pull-Only Android TV)
   * yet absent from Supabase's active source snapshot.
   */
  fun findStaleSyncedSources(
    localActiveSources: List<SavedSourceEntity>,
    remoteActiveSourceIds: Set<String>,
    includeDirtyWhenPullOnly: Boolean = false
  ): List<SavedSourceEntity> = localActiveSources.filter { src ->
    src.deletedAtEpochMs == null &&
      src.sourceType != SourceType.LOCAL_FOLDER.dbValue &&
      (includeDirtyWhenPullOnly || src.syncState == SyncState.SYNCED.name) &&
      src.id !in remoteActiveSourceIds
  }

  /**
   * Determines whether this device should push local edits (sources, tracks, lyrics, E2E vault)
   * to Supabase. Phones & tablets always allow 2-way push/pull; Android TV defaults to Pull-Only
   * (`tvPullOnlyEnabled = true`) so TV never overwrites curated Web Studio / Phone data.
   */
  fun shouldPushToCloud(isTvDevice: Boolean, tvPullOnlyEnabled: Boolean): Boolean =
    !isTvDevice || !tvPullOnlyEnabled

  /**
   * Canonical deterministic UUID for a personal cloud folder source, independent of device-local
   * `cloudAccountId` UUIDs so Phone and TV converge on the exact same `saved_sources.id`.
   */
  fun canonicalCloudSourceId(providerDbValue: String, folderId: String): String =
    UUID.nameUUIDFromBytes("source:${providerDbValue.trim().lowercase()}:${folderId.trim()}".toByteArray(Charsets.UTF_8))
      .toString()

  /**
   * Canonical deterministic UUID for a cloud track, independent of device-local `cloudAccountId`
   * UUIDs so Phone, TV, and Web Hub converge on the exact same `tracks.id`.
   */
  fun canonicalCloudTrackId(providerDbValue: String, remoteFileId: String): String =
    UUID.nameUUIDFromBytes("track:${providerDbValue.trim().lowercase()}:${remoteFileId.trim()}".toByteArray(Charsets.UTF_8))
      .toString()
}
