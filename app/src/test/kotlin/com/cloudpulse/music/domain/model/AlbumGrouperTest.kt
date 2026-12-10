package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumGrouperTest {

  @Test
  fun groupTracks_groupsFolderTracksIntoNamedAlbumsAndPreservesSourceId() {
    val tracks = listOf(
      TrackEntity(
        id = "1",
        savedSourceId = "src-jazz",
        provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
        remoteFileId = "f1",
        title = "So What",
        artist = "Miles Davis",
        album = "Jazz Đêm Khuya"
      ),
      TrackEntity(
        id = "2",
        savedSourceId = "src-jazz",
        provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
        remoteFileId = "f2",
        title = "Blue in Green",
        artist = "Bill Evans",
        album = "Jazz Đêm Khuya"
      ),
      TrackEntity(
        id = "3",
        savedSourceId = "src-trinh",
        provider = CloudProviderType.DIRECT_URL.dbValue,
        remoteFileId = "https://example.com/a.mp3",
        title = "Diễm Xưa",
        artist = "Khánh Ly",
        album = "Nhạc Trịnh Tuyển Chọn"
      )
    )

    val albums = AlbumGrouper.groupTracks(tracks)
    assertEquals(2, albums.size)

    val jazz = albums[0]
    assertEquals("Jazz Đêm Khuya", jazz.name)
    assertEquals(2, jazz.trackCount)
    assertEquals("src-jazz", jazz.savedSourceId)
    assertEquals("Nhiều nghệ sĩ", jazz.subtitle)
    assertEquals(listOf("Blue in Green", "So What"), jazz.tracks.map { it.title })

    val trinh = albums[1]
    assertEquals("Nhạc Trịnh Tuyển Chọn", trinh.name)
    assertEquals(1, trinh.trackCount)
    assertEquals("src-trinh", trinh.savedSourceId)
    assertEquals("Khánh Ly", trinh.subtitle)
  }

  @Test
  fun groupTracks_mergesCaseInsensitiveAlbumNamesAndClearsMixedSourceId() {
    val tracks = listOf(
      TrackEntity(
        id = "1",
        savedSourceId = "s1",
        provider = CloudProviderType.DIRECT_URL.dbValue,
        remoteFileId = "u1",
        title = "Track A",
        artist = "Artist 1",
        album = "Chill Vibes"
      ),
      TrackEntity(
        id = "2",
        savedSourceId = "s2",
        provider = CloudProviderType.DIRECT_URL.dbValue,
        remoteFileId = "u2",
        title = "Track B",
        artist = "Artist 1",
        album = "chill vibes"
      )
    )

    val albums = AlbumGrouper.groupTracks(tracks)
    assertEquals(1, albums.size)
    assertEquals(2, albums.first().trackCount)
    assertNull(albums.first().savedSourceId)
  }
}
