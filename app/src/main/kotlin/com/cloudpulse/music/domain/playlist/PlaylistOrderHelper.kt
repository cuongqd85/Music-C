package com.cloudpulse.music.domain.playlist

import com.cloudpulse.music.data.local.PlaylistTrackEntity
import com.cloudpulse.music.domain.model.SyncState

/**
 * Pure-Kotlin Playlist ordering & deduplication helpers (unit-testable on JVM).
 */
object PlaylistOrderHelper {

  /**
   * Filters [candidateTrackIds] against [existingTrackIds], preserving insertion order
   * and preventing duplicate entries within a single playlist.
   */
  fun filterNewUniqueTrackIds(
    existingTrackIds: List<String>,
    candidateTrackIds: List<String>
  ): List<String> {
    val seen = existingTrackIds.toHashSet()
    val result = mutableListOf<String>()
    for (id in candidateTrackIds) {
      if (id.isNotBlank() && seen.add(id)) {
        result += id
      }
    }
    return result
  }

  /**
   * Reorders [entries] by moving [fromIndex] to [toIndex] and assigns contiguous
   * `0..lastIndex` positions, marking affected rows `DIRTY` for cloud sync.
   */
  fun moveEntry(
    entries: List<PlaylistTrackEntity>,
    fromIndex: Int,
    toIndex: Int,
    nowEpochMs: Long = System.currentTimeMillis()
  ): List<PlaylistTrackEntity> {
    if (entries.size <= 1) return entries
    if (fromIndex !in entries.indices || toIndex !in entries.indices || fromIndex == toIndex) {
      return entries
    }
    val mutable = entries.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable.mapIndexed { idx, entry ->
      if (entry.position == idx) {
        entry
      } else {
        entry.copy(
          position = idx,
          updatedAtEpochMs = nowEpochMs,
          syncState = SyncState.DIRTY.name
        )
      }
    }
  }

  /**
   * Re-indexes remaining playlist entries into contiguous `0..lastIndex` positions after a deletion.
   */
  fun reindexContiguous(
    entries: List<PlaylistTrackEntity>,
    nowEpochMs: Long = System.currentTimeMillis()
  ): List<PlaylistTrackEntity> = entries.mapIndexed { idx, entry ->
    if (entry.position == idx) {
      entry
    } else {
      entry.copy(
        position = idx,
        updatedAtEpochMs = nowEpochMs,
        syncState = SyncState.DIRTY.name
      )
    }
  }
}
