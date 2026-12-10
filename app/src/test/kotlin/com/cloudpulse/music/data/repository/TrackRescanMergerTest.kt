package com.cloudpulse.music.data.repository

import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackRescanMergerTest {

  @Test
  fun mergePreservingUserState_keepsFavoritesPlaysOfflineArtworkAndEditedMetadata() {
    val existing = TrackEntity(
      id = "t1",
      savedSourceId = "src1",
      provider = "mega",
      remoteFileId = "mega://abc/key",
      title = "Diễm Xưa (Đã sửa tên)",
      artist = "Khánh Ly",
      album = "Trịnh Công Sơn",
      durationMs = 265_000L,
      fileSizeBytes = 25_000_000L,
      mimeType = "audio/flac",
      bitrateKbps = 920,
      sampleRateHz = 44_100,
      artworkUrl = "https://is1-ssl.mzstatic.com/cover.jpg",
      localFilePath = "/data/user/0/com.cloudpulse.music/files/offline/t1.flac",
      downloadState = DownloadState.DOWNLOADED.name,
      isFavorite = true,
      playCount = 19,
      lastPositionMs = 48_000L,
      lastPlayedAtEpochMs = 1_750_000_000_000L
    )

    val rescannedIncoming = TrackEntity(
      id = "t1",
      savedSourceId = "src1",
      provider = "mega",
      remoteFileId = "mega://abc/key",
      title = "01_AudioTrack",
      artist = "MEGA",
      album = "Trịnh Công Sơn",
      fileSizeBytes = 25_000_000L,
      mimeType = "audio/flac"
    )

    val merged = TrackRescanMerger.mergePreservingUserState(existing, rescannedIncoming)
    assertEquals("Diễm Xưa (Đã sửa tên)", merged.title)
    assertEquals("Khánh Ly", merged.artist)
    assertEquals(265_000L, merged.durationMs)
    assertEquals(920, merged.bitrateKbps)
    assertEquals("https://is1-ssl.mzstatic.com/cover.jpg", merged.artworkUrl)
    assertEquals(existing.localFilePath, merged.localFilePath)
    assertEquals(DownloadState.DOWNLOADED.name, merged.downloadState)
    assertTrue(merged.isFavorite)
    assertEquals(19, merged.playCount)
    assertEquals(48_000L, merged.lastPositionMs)
    assertNull(merged.deletedAtEpochMs)
  }

  @Test
  fun mergeBatch_countsOnlyNewOrResurrectedTracks() {
    val existingActive = TrackEntity(
      id = "t1",
      provider = "google_drive",
      remoteFileId = "f1",
      title = "Old Song",
      artist = "Artist A",
      album = "Album 1",
      playCount = 5
    )
    val existingDeleted = TrackEntity(
      id = "t2",
      provider = "google_drive",
      remoteFileId = "f2",
      title = "Deleted Song",
      artist = "Artist A",
      album = "Album 1",
      deletedAtEpochMs = 1_700_000_000_000L
    )

    val incoming = listOf(
      existingActive.copy(title = "Raw Filename 1", playCount = 0),
      existingDeleted.copy(title = "Restored Song", deletedAtEpochMs = null),
      TrackEntity(
        id = "t3",
        provider = "google_drive",
        remoteFileId = "f3",
        title = "Brand New Song",
        artist = "Artist B",
        album = "Album 1"
      )
    )

    val (merged, newCount) = TrackRescanMerger.mergeBatch(
      existingById = mapOf("t1" to existingActive, "t2" to existingDeleted),
      incoming = incoming
    )

    assertEquals(3, merged.size)
    assertEquals(2, newCount) // t2 resurrected + t3 brand new
    assertEquals("Old Song", merged[0].title)
    assertEquals(5, merged[0].playCount)
    assertEquals("Restored Song", merged[1].title)
    assertNull(merged[1].deletedAtEpochMs)
    assertEquals("Brand New Song", merged[2].title)
  }
}
