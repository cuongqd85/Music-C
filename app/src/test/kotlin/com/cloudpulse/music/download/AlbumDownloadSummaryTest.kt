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
}
