package com.cloudpulse.music.sync

import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SyncConflictResolverTest {

  @Test
  fun decideLastWriteWins_prefersNewerTimestampAndDeletionOnTie() {
    assertEquals(
      MergeDecision.APPLY_REMOTE,
      SyncConflictResolver.decideLastWriteWins(
        localUpdatedAtMs = 1_000L,
        localDeletedAtMs = null,
        remoteUpdatedAtMs = 2_000L,
        remoteDeletedAtMs = null
      )
    )
    assertEquals(
      MergeDecision.KEEP_LOCAL,
      SyncConflictResolver.decideLastWriteWins(
        localUpdatedAtMs = 3_000L,
        localDeletedAtMs = null,
        remoteUpdatedAtMs = 2_000L,
        remoteDeletedAtMs = null
      )
    )
    // Exact timestamp tie: remote deletion beats non-deleted local row
    assertEquals(
      MergeDecision.APPLY_REMOTE,
      SyncConflictResolver.decideLastWriteWins(
        localUpdatedAtMs = 5_000L,
        localDeletedAtMs = null,
        remoteUpdatedAtMs = 5_000L,
        remoteDeletedAtMs = 5_000L
      )
    )
  }

  @Test
  fun mergeRemoteTrackPreservingLocalOffline_keepsDeviceOfflineFileAndEmbeddedArt() {
    val local = TrackEntity(
      id = "t1",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteFileId = "file1",
      title = "Old Title",
      artworkUrl = "file:///data/artwork/t1.jpg",
      localFilePath = "/data/offline/t1.mp3",
      downloadState = DownloadState.DOWNLOADED.name,
      isFavorite = false
    )
    val remote = TrackEntity(
      id = "t1",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteFileId = "file1",
      title = "Rhythm of the Rain",
      artworkUrl = null,
      localFilePath = null,
      downloadState = DownloadState.NOT_DOWNLOADED.name,
      isFavorite = true,
      playCount = 12
    )

    val merged = SyncConflictResolver.mergeRemoteTrackPreservingLocalOffline(local, remote)
    assertEquals("Rhythm of the Rain", merged.title)
    assertTrue(merged.isFavorite)
    assertEquals(12, merged.playCount)
    assertEquals("/data/offline/t1.mp3", merged.localFilePath)
    assertEquals(DownloadState.DOWNLOADED.name, merged.downloadState)
    assertEquals("file:///data/artwork/t1.jpg", merged.artworkUrl)
    assertEquals(SyncState.SYNCED.name, merged.syncState)

    // When remote track is soft-deleted, local offline flags clear too
    val deletedMerged = SyncConflictResolver.mergeRemoteTrackPreservingLocalOffline(
      local,
      remote.copy(deletedAtEpochMs = 9_999L)
    )
    assertNull(deletedMerged.localFilePath)
    assertEquals(DownloadState.NOT_DOWNLOADED.name, deletedMerged.downloadState)
  }

  @Test
  fun ensureUuidAndIsoTimestamp_roundTripCleanly() {
    val existingUuid = UUID.randomUUID().toString()
    assertEquals(existingUuid, SyncConflictResolver.ensureUuid(existingUuid))

    val legacyId = SyncConflictResolver.ensureUuid("user_eq_legacy_123")
    assertEquals(legacyId, UUID.fromString(legacyId).toString())

    val epoch = 1_765_260_000_000L
    val iso = SyncConflictResolver.epochMsToIso(epoch)
    assertEquals(epoch, SyncConflictResolver.isoToEpochMs(iso))
  }

  @Test
  fun sanitizeErrorMessage_stripsHeadersUrlAndJwtTokens() {
    val raw = """
      null value in column "last_position_ms" violates not-null constraint
      Code: 23502
      Hint: null
      Details: null
      URL: https://example.supabase.co/rest/v1/tracks
      Headers: [Authorization=[Bearer eyJhbGciOiJIUzI1NiJ9.secret.token]]
    """.trimIndent()

    val clean = SyncConflictResolver.sanitizeErrorMessage(raw, "Lỗi đồng bộ")
    assertEquals(
      "null value in column \"last_position_ms\" violates not-null constraint • Code: 23502",
      clean
    )
    assertTrue(!clean.contains("Bearer"))
    assertTrue(!clean.contains("Headers:"))
    assertTrue(!clean.contains("https://"))
  }
}
