package com.cloudpulse.music.sync

import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.local.SavedSourceEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.SourceType
import com.cloudpulse.music.domain.model.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

  @Test
  fun resolveLocalCloudAccountId_mapsPersonalDriveWithoutDependingOnPhoneUuid() {
    val tvAccount = CloudAccountEntity(
      id = "tv-local-uuid-999",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      accountLabel = "Cuong Drive",
      providerAccountId = "perm-123",
      accountEmail = "cuong@example.com"
    )
    // Different UUID from Phone, matched by provider fallback even without email/providerId
    val resolvedByProvider = SyncConflictResolver.resolveLocalCloudAccountId(
      remoteAccountId = "phone-uuid-111",
      remoteProvider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteProviderAccountId = null,
      remoteAccountEmail = null,
      localActiveAccounts = listOf(tvAccount)
    )
    assertEquals("tv-local-uuid-999", resolvedByProvider)

    // Matched by email (case-insensitive)
    val resolvedByEmail = SyncConflictResolver.resolveLocalCloudAccountId(
      remoteAccountId = "phone-uuid-111",
      remoteProvider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteProviderAccountId = null,
      remoteAccountEmail = "CUONG@EXAMPLE.COM",
      localActiveAccounts = listOf(tvAccount)
    )
    assertEquals("tv-local-uuid-999", resolvedByEmail)

    // No local account -> returns null (never inserts dangling foreign key UUID)
    val resolvedEmpty = SyncConflictResolver.resolveLocalCloudAccountId(
      remoteAccountId = "phone-uuid-111",
      remoteProvider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteProviderAccountId = "perm-123",
      remoteAccountEmail = "cuong@example.com",
      localActiveAccounts = emptyList()
    )
    assertNull(resolvedEmpty)
  }

  @Test
  fun resolveLocalLastScannedAtOnPull_resetsForNewOrEmptySourcesAndPreservesScanned() {
    // New source on TV -> must be null so auto-scan runs
    assertNull(
      SyncConflictResolver.resolveLocalLastScannedAtOnPull(
        local = null,
        remoteDeletedAtMs = null,
        remoteId = "folder123",
        remoteStreamUrl = null,
        activeLocalTrackCount = 0
      )
    )

    val existingScanned = SavedSourceEntity(
      id = "s1",
      sourceType = SourceType.FOLDER.dbValue,
      displayName = "Nhạc Vàng",
      remoteId = "folder123",
      lastScannedAtEpochMs = 55_000L
    )

    // Existing source with active tracks -> preserves local lastScannedAt
    assertEquals(
      55_000L,
      SyncConflictResolver.resolveLocalLastScannedAtOnPull(
        local = existingScanned,
        remoteDeletedAtMs = null,
        remoteId = "folder123",
        remoteStreamUrl = null,
        activeLocalTrackCount = 12
      )
    )

    // Existing source with 0 local tracks -> resets to null so auto-scan repairs it
    assertNull(
      SyncConflictResolver.resolveLocalLastScannedAtOnPull(
        local = existingScanned,
        remoteDeletedAtMs = null,
        remoteId = "folder123",
        remoteStreamUrl = null,
        activeLocalTrackCount = 0
      )
    )

    // Remote soft-deleted -> null
    assertNull(
      SyncConflictResolver.resolveLocalLastScannedAtOnPull(
        local = existingScanned,
        remoteDeletedAtMs = 99_000L,
        remoteId = "folder123",
        remoteStreamUrl = null,
        activeLocalTrackCount = 12
      )
    )
  }

  @Test
  fun reconcileHelpers_detectOrphanedCloudTracksAndStaleSyncedSourcesOnly() {
    val activeSourceIds = setOf("src-active")
    val tracks = listOf(
      TrackEntity(id = "t-ok", savedSourceId = "src-active", provider = CloudProviderType.GOOGLE_DRIVE.dbValue, remoteFileId = "f1", title = "OK"),
      TrackEntity(id = "t-orphan-null", savedSourceId = null, provider = CloudProviderType.GOOGLE_DRIVE.dbValue, remoteFileId = "f2", title = "Orphan 1"),
      TrackEntity(id = "t-orphan-deleted", savedSourceId = "src-deleted", provider = CloudProviderType.DIRECT_URL.dbValue, remoteFileId = "https://x/a.mp3", title = "Orphan 2"),
      TrackEntity(id = "t-local", savedSourceId = null, provider = CloudProviderType.LOCAL.dbValue, remoteFileId = "content://media/1", title = "Local Song")
    )
    val orphans = SyncConflictResolver.findOrphanedCloudTracks(tracks, activeSourceIds)
    assertEquals(setOf("t-orphan-null", "t-orphan-deleted"), orphans.map { it.id }.toSet())

    val sources = listOf(
      SavedSourceEntity(id = "src-active", sourceType = SourceType.FOLDER.dbValue, displayName = "Active", syncState = SyncState.SYNCED.name),
      SavedSourceEntity(id = "src-stale", sourceType = SourceType.FOLDER.dbValue, displayName = "Stale", syncState = SyncState.SYNCED.name),
      SavedSourceEntity(id = "src-dirty-offline", sourceType = SourceType.FOLDER.dbValue, displayName = "Offline New", syncState = SyncState.DIRTY.name),
      SavedSourceEntity(id = "src-local", sourceType = SourceType.LOCAL_FOLDER.dbValue, displayName = "Local", syncState = SyncState.SYNCED.name)
    )
    val stale = SyncConflictResolver.findStaleSyncedSources(sources, activeSourceIds)
    assertEquals(listOf("src-stale"), stale.map { it.id })

    // On Pull-Only Android TV, dirty stale cloud sources absent from Supabase are also purged (local folders still kept)
    val staleTvPullOnly = SyncConflictResolver.findStaleSyncedSources(
      localActiveSources = sources,
      remoteActiveSourceIds = activeSourceIds,
      includeDirtyWhenPullOnly = true
    )
    assertEquals(setOf("src-stale", "src-dirty-offline"), staleTvPullOnly.map { it.id }.toSet())
  }

  @Test
  fun shouldPushToCloud_allowsPhoneAlwaysAndLocksTvWhenPullOnlyEnabled() {
    // Phone/Tablet: always 2-way push + pull regardless of TV pull-only flag
    assertTrue(SyncConflictResolver.shouldPushToCloud(isTvDevice = false, tvPullOnlyEnabled = true))
    assertTrue(SyncConflictResolver.shouldPushToCloud(isTvDevice = false, tvPullOnlyEnabled = false))

    // Android TV: Pull-Only by default (no push), allows push only when explicitly disabled
    assertFalse(SyncConflictResolver.shouldPushToCloud(isTvDevice = true, tvPullOnlyEnabled = true))
    assertTrue(SyncConflictResolver.shouldPushToCloud(isTvDevice = true, tvPullOnlyEnabled = false))
  }

  @Test
  fun canonicalIdsAndPersonalDriveDetection_areDeterministicAcrossDevices() {
    val s1 = SyncConflictResolver.canonicalCloudSourceId("google_drive", "folder_abc")
    val s2 = SyncConflictResolver.canonicalCloudSourceId("GOOGLE_DRIVE", " folder_abc ")
    assertEquals(s1, s2)
    assertEquals(s1, UUID.fromString(s1).toString())

    val t1 = SyncConflictResolver.canonicalCloudTrackId("google_drive", "file_xyz")
    val t2 = SyncConflictResolver.canonicalCloudTrackId("google_drive", "file_xyz")
    assertEquals(t1, t2)

    assertTrue(
      SyncConflictResolver.isPersonalGoogleDriveSource(
        cloudAccountId = null,
        sourceType = SourceType.FOLDER.dbValue,
        remoteId = "1AbCdEfGhI",
        remotePath = "Google Drive / Nhạc Trữ Tình",
        streamUrl = null
      )
    )
    assertFalse(
      SyncConflictResolver.isPersonalGoogleDriveSource(
        cloudAccountId = null,
        sourceType = SourceType.FOLDER.dbValue,
        remoteId = "1AbCdEfGhI",
        remotePath = "Google Drive (Chia sẻ) / Album",
        streamUrl = "https://drive.google.com/drive/folders/1AbCdEfGhI"
      )
    )
  }

  @Test
  fun mergeRemoteTrackPreservingLocalOffline_preservesCueBoundariesFromLocal() {
    val localCue = TrackEntity(
      id = "cue-track-2",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteFileId = "disc-file-id",
      title = "Hạ Trắng",
      artist = "Khánh Ly",
      album = "Sơn Ca 7",
      localFilePath = "/offline/cue_abc.flac",
      downloadState = DownloadState.DOWNLOADED.name,
      cueStartMs = 252_000L,
      cueEndMs = 510_000L,
      cueTrackNumber = 2,
      updatedAtEpochMs = 1_000L
    )
    // Remote row from Supabase has no cue_* columns (defaults to null / 0)
    val remoteWithoutCue = TrackEntity(
      id = "cue-track-2",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteFileId = "disc-file-id",
      title = "Hạ Trắng (Remastered)",
      artist = "Khánh Ly",
      album = "Sơn Ca 7",
      isFavorite = true,
      cueStartMs = null,
      cueEndMs = null,
      cueTrackNumber = 0,
      updatedAtEpochMs = 5_000L
    )

    val merged = SyncConflictResolver.mergeRemoteTrackPreservingLocalOffline(localCue, remoteWithoutCue)
    assertEquals("Hạ Trắng (Remastered)", merged.title)
    assertTrue(merged.isFavorite)
    assertEquals("/offline/cue_abc.flac", merged.localFilePath)
    assertEquals(252_000L, merged.cueStartMs)
    assertEquals(510_000L, merged.cueEndMs)
    assertEquals(2, merged.cueTrackNumber)
  }
}
