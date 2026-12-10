package com.cloudpulse.music.sync

import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.DownloadState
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
}
