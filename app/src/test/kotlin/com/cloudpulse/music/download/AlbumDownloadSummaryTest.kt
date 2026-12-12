package com.cloudpulse.music.download

import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumDownloadSummaryTest {

  private fun track(id: String, provider: CloudProviderType, state: DownloadState) = TrackEntity(
    id = id,
    provider = provider.dbValue,
    remoteFileId = "remote_$id",
    title = "Song $id",
    downloadState = state.name
  )

  @Test
  fun fromTracks_handlesLocalOnlyMixedDownloadingAndCompleteAlbums() {
    val localOnly = AlbumDownloadSummary.fromTracks(
      listOf(track("l1", CloudProviderType.LOCAL, DownloadState.NOT_DOWNLOADED))
    )
    assertFalse(localOnly.hasCloudTracks)
    assertFalse(localOnly.isDownloading)
    assertFalse(localOnly.hasDownloadedFiles)
    assertFalse(localOnly.isFullyDownloaded)

    val inProgress = AlbumDownloadSummary.fromTracks(
      listOf(
        track("c1", CloudProviderType.GOOGLE_DRIVE, DownloadState.DOWNLOADED),
        track("c2", CloudProviderType.GOOGLE_DRIVE, DownloadState.DOWNLOADING),
        track("c3", CloudProviderType.GOOGLE_DRIVE, DownloadState.QUEUED),
        track("c4", CloudProviderType.GOOGLE_DRIVE, DownloadState.FAILED),
        track("l1", CloudProviderType.LOCAL, DownloadState.NOT_DOWNLOADED)
      )
    )
    assertEquals(4, inProgress.cloudTrackCount)
    assertEquals(1, inProgress.downloadedCount)
    assertEquals(2, inProgress.inProgressCount)
    assertEquals(1, inProgress.remainingCount)
    assertTrue(inProgress.hasCloudTracks)
    assertTrue(inProgress.isDownloading)
    assertTrue(inProgress.hasDownloadedFiles)
    assertFalse(inProgress.isFullyDownloaded)

    val complete = AlbumDownloadSummary.fromTracks(
      listOf(
        track("c1", CloudProviderType.GOOGLE_DRIVE, DownloadState.DOWNLOADED),
        track("c2", CloudProviderType.DIRECT_URL, DownloadState.DOWNLOADED)
      )
    )
    assertTrue(complete.isFullyDownloaded)
    assertFalse(complete.isDownloading)
    assertTrue(complete.hasDownloadedFiles)
    assertEquals(0, complete.remainingCount)
  }

  @Test
  fun computeOfflineStorageKey_sharesOneDiscFileForCueTracksAndSeparatesRegularTracks() {
    val regular1 = track("t1", CloudProviderType.GOOGLE_DRIVE, DownloadState.NOT_DOWNLOADED)
    val regular2 = track("t2", CloudProviderType.GOOGLE_DRIVE, DownloadState.NOT_DOWNLOADED)
    assertEquals("t1", OfflineDownloadManager.computeOfflineStorageKey(regular1))
    assertEquals("t2", OfflineDownloadManager.computeOfflineStorageKey(regular2))

    val cue1 = TrackEntity(
      id = "cue_track_1",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      remoteFileId = "disc_file_abc",
      title = "Diễm Xưa",
      cueStartMs = 0L,
      cueEndMs = 240_000L,
      cueTrackNumber = 1
    )
    val cue2 = cue1.copy(
      id = "cue_track_2",
      title = "Hạ Trắng",
      cueStartMs = 240_000L,
      cueEndMs = 500_000L,
      cueTrackNumber = 2
    )
    val otherDiscCue = cue1.copy(id = "cue_other_1", remoteFileId = "disc_file_xyz")

    val key1 = OfflineDownloadManager.computeOfflineStorageKey(cue1)
    val key2 = OfflineDownloadManager.computeOfflineStorageKey(cue2)
    val keyOther = OfflineDownloadManager.computeOfflineStorageKey(otherDiscCue)
    assertTrue(key1.startsWith("cue_"))
    assertEquals(key1, key2)
    assertFalse(key1 == keyOther)
  }
}
