package com.cloudpulse.music.data.backup

import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.data.local.PlaylistEntity
import com.cloudpulse.music.data.local.PlaylistTrackEntity
import com.cloudpulse.music.data.local.SavedSourceEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.local.TrackLyricsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBackupCodecTest {

  @Test
  fun buildEncodeDecode_roundTripPreservesActiveRecordsAndExcludesDeletedOrSystem() {
    val activeSource = SavedSourceEntity(
      id = "src-1",
      cloudAccountId = "acc-secret-1",
      sourceType = "GOOGLE_DRIVE_FOLDER",
      displayName = "Nhac Vang Chon Loc",
      remoteId = "folder_abc",
      remotePath = "/Music/Nhac Vang",
      streamUrl = "https://drive.google.com/drive/folders/folder_abc",
      autoSync = true,
      lastScannedAtEpochMs = 1_700_000_000_000L,
      updatedAtEpochMs = 1_700_000_100_000L
    )
    val deletedSource = activeSource.copy(
      id = "src-deleted",
      deletedAtEpochMs = 1_700_000_200_000L
    )

    val activeTrack = TrackEntity(
      id = "trk-1",
      savedSourceId = "src-1",
      cloudAccountId = "acc-secret-1",
      provider = "GOOGLE_DRIVE",
      remoteFileId = "file_123",
      title = "Rhythm of the Rain",
      artist = "The Cascades",
      album = "Golden Oldies",
      durationMs = 152_000L,
      artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/art.jpg",
      localFilePath = "/data/user/0/com.cloudpulse.music/files/offline/trk-1.mp3",
      downloadState = "DOWNLOADED",
      isFavorite = true,
      playCount = 7,
      lastPositionMs = 45_000L,
      updatedAtEpochMs = 1_700_000_300_000L
    )
    val trackWithLocalArt = activeTrack.copy(
      id = "trk-2",
      title = "Local Art Song",
      artworkUrl = "file:///data/user/0/com.cloudpulse.music/files/art/trk-2.jpg"
    )
    val deletedTrack = activeTrack.copy(
      id = "trk-deleted",
      deletedAtEpochMs = 1_700_000_400_000L
    )

    val playlist = PlaylistEntity(
      id = "pl-1",
      name = "Lái xe ban đêm",
      description = "Chill & Acoustic",
      coverUrl = "https://example.com/cover.jpg",
      isPinnedOffline = true,
      updatedAtEpochMs = 1_700_000_500_000L
    )
    val deletedPlaylist = playlist.copy(id = "pl-del", deletedAtEpochMs = 1_700_000_550_000L)

    val playlistTrack = PlaylistTrackEntity(
      id = "pt-1",
      playlistId = "pl-1",
      trackId = "trk-1",
      position = 0,
      addedAtEpochMs = 1_700_000_600_000L,
      updatedAtEpochMs = 1_700_000_600_000L
    )

    val lyrics = TrackLyricsEntity(
      trackId = "trk-1",
      syncedLrc = "[00:05.00]Listen to the rhythm of the falling rain",
      plainLyrics = "Listen to the rhythm of the falling rain",
      source = "manual",
      updatedAtEpochMs = 1_700_000_700_000L
    )

    val systemEq = EqPresetEntity(
      id = "eq-sys",
      name = "Flat",
      isSystem = true,
      updatedAtEpochMs = 1_700_000_800_000L
    )
    val customEq = EqPresetEntity(
      id = "eq-custom",
      name = "MrC Bass Studio",
      isSystem = false,
      preampDb = 1.5f,
      bassBoostDb = 3.0f,
      trebleDb = 1.0f,
      limiterEnabled = true,
      bandsDbJson = "[3,2,1,0,0,0,1,1,2,2]",
      assignedDeviceKey = "bt:sony-wh1000xm5",
      updatedAtEpochMs = 1_700_000_900_000L
    )

    val payload = LibraryBackupCodec.buildPayload(
      sources = listOf(activeSource, deletedSource),
      tracks = listOf(activeTrack, trackWithLocalArt, deletedTrack),
      playlists = listOf(playlist, deletedPlaylist),
      playlistTracks = listOf(playlistTrack),
      lyrics = listOf(lyrics),
      customEqPresets = listOf(systemEq, customEq),
      exportedAtEpochMs = 1_700_001_000_000L
    )

    val encoded = LibraryBackupCodec.encode(payload)

    // Security & portability assertions: no local file paths, no cloudAccountId, no tokens/keys
    assertFalse(encoded.contains("localFilePath"))
    assertFalse(encoded.contains("/files/offline/"))
    assertFalse(encoded.contains("file:///data/"))
    assertFalse(encoded.contains("acc-secret-1"))
    assertFalse(encoded.contains("access_token"))
    assertFalse(encoded.contains("refresh_token"))
    assertFalse(encoded.contains("GEMINI_API_KEY"))

    val decodedResult = LibraryBackupCodec.decode(encoded)
    assertTrue(decodedResult.isSuccess)
    val decoded = decodedResult.getOrThrow()

    assertEquals("Music-C", decoded.appName)
    assertEquals(1, decoded.schemaVersion)
    assertEquals(1, decoded.savedSources.size)
    assertEquals(2, decoded.tracks.size)
    assertEquals(1, decoded.playlists.size)
    assertEquals(1, decoded.playlistTracks.size)
    assertEquals(1, decoded.lyrics.size)
    assertEquals(1, decoded.customEqPresets.size)

    // Remote HTTPS artwork kept; device-local file:// artwork stripped
    assertEquals(
      "https://is1-ssl.mzstatic.com/image/thumb/art.jpg",
      decoded.tracks.first { it.id == "trk-1" }.artworkUrl
    )
    assertNull(decoded.tracks.first { it.id == "trk-2" }.artworkUrl)

    // Mapping back to Room entity preserves metadata and clears device-bound account/local path
    val restoredTrack = LibraryBackupCodec.toTrackEntity(decoded.tracks.first { it.id == "trk-1" })
    assertEquals("Rhythm of the Rain", restoredTrack.title)
    assertTrue(restoredTrack.isFavorite)
    assertNull(restoredTrack.cloudAccountId)
    assertNull(restoredTrack.localFilePath)
    assertEquals("NOT_DOWNLOADED", restoredTrack.downloadState)
  }

  @Test
  fun decode_emptyOrMalformedJson_returnsFailure() {
    assertTrue(LibraryBackupCodec.decode("").isFailure)
    assertTrue(LibraryBackupCodec.decode("   ").isFailure)
    assertTrue(LibraryBackupCodec.decode("{invalid json").isFailure)
    assertTrue(LibraryBackupCodec.decode("""{"schemaVersion": 0}""").isFailure)
  }
}
