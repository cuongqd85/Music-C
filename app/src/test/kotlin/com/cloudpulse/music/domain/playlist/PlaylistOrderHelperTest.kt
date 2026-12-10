package com.cloudpulse.music.domain.playlist

import com.cloudpulse.music.data.local.PlaylistTrackEntity
import com.cloudpulse.music.domain.model.SyncState
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistOrderHelperTest {

  @Test
  fun filterNewUniqueTrackIds_deduplicatesAgainstExistingAndInput() {
    val existing = listOf("t1", "t2")
    val incoming = listOf("t2", "t3", "t1", "t3", "t4", "")
    assertEquals(listOf("t3", "t4"), PlaylistOrderHelper.filterNewUniqueTrackIds(existing, incoming))
  }

  @Test
  fun moveEntry_reordersAndUpdatesContiguousPositionsAndDirtyState() {
    val entries = listOf(
      PlaylistTrackEntity(id = "e0", playlistId = "p1", trackId = "t0", position = 0, syncState = SyncState.SYNCED.name),
      PlaylistTrackEntity(id = "e1", playlistId = "p1", trackId = "t1", position = 1, syncState = SyncState.SYNCED.name),
      PlaylistTrackEntity(id = "e2", playlistId = "p1", trackId = "t2", position = 2, syncState = SyncState.SYNCED.name)
    )

    val moved = PlaylistOrderHelper.moveEntry(entries, fromIndex = 2, toIndex = 0, nowEpochMs = 5_000L)
    assertEquals(listOf("t2", "t0", "t1"), moved.map { it.trackId })
    assertEquals(listOf(0, 1, 2), moved.map { it.position })
    assertEquals(SyncState.DIRTY.name, moved[0].syncState)
    assertEquals(5_000L, moved[0].updatedAtEpochMs)
  }

  @Test
  fun reindexContiguous_closesGapsAfterDeletion() {
    val remaining = listOf(
      PlaylistTrackEntity(id = "e0", playlistId = "p1", trackId = "t0", position = 0, syncState = SyncState.SYNCED.name),
      PlaylistTrackEntity(id = "e2", playlistId = "p1", trackId = "t2", position = 3, syncState = SyncState.SYNCED.name)
    )
    val reindexed = PlaylistOrderHelper.reindexContiguous(remaining, nowEpochMs = 8_000L)
    assertEquals(listOf(0, 1), reindexed.map { it.position })
    assertEquals(SyncState.SYNCED.name, reindexed[0].syncState)
    assertEquals(SyncState.DIRTY.name, reindexed[1].syncState)
  }
}
