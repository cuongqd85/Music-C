package com.cloudpulse.music.playback

import com.cloudpulse.music.cloud.GoogleDriveConfig
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaItemMapperTest {

  @Test
  fun resolvePlaybackUri_jsonRestoredGoogleDriveTrackWithoutAccountId_usesAutoAccountScheme() {
    val restoredTrack = TrackEntity(
      id = "t1",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      cloudAccountId = null,
      remoteFileId = "15B1Ac3Jq_Az41rzleAwVq5DA5gbKz4U5",
      title = "Diễm Xưa",
      artist = "Elvis Phương",
      album = "Trịnh Công Sơn"
    )

    val uri = MediaItemMapper.resolvePlaybackUri(restoredTrack)
    assertEquals(
      "gdrive://${GoogleDriveConfig.AUTO_ACCOUNT_ID}/15B1Ac3Jq_Az41rzleAwVq5DA5gbKz4U5",
      uri
    )
  }

  @Test
  fun resolvePlaybackUri_googleDriveWithAccountId_orDirectHttp_resolvesProperly() {
    val boundTrack = TrackEntity(
      id = "t2",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      cloudAccountId = "acc-123",
      remoteFileId = "FILE_XYZ",
      title = "Song",
      artist = "Artist",
      album = "Album"
    )
    assertEquals("gdrive://acc-123/FILE_XYZ", MediaItemMapper.resolvePlaybackUri(boundTrack))

    val publicShareTrack = TrackEntity(
      id = "t3",
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      cloudAccountId = null,
      remoteFileId = "https://drive.usercontent.google.com/download?id=ABC&export=download&confirm=t",
      title = "Public Song",
      artist = "Artist",
      album = "Album"
    )
    assertEquals(publicShareTrack.remoteFileId, MediaItemMapper.resolvePlaybackUri(publicShareTrack))
  }
}
