package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumTrackOrderTest {

  private fun track(
    id: String,
    title: String,
    album: String = "Test Album",
    remoteFileId: String = "id-$id",
    localFilePath: String? = null
  ) = TrackEntity(
    id = id,
    provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
    remoteFileId = remoteFileId,
    localFilePath = localFilePath,
    title = title,
    artist = "Artist",
    album = album
  )

  @Test
  fun parsePosition_recognizesCommonDiscAndTrackFormats() {
    assertEquals(AlbumTrackPosition(null, 1), AlbumTrackOrder.parsePosition("01. Intro"))
    assertEquals(AlbumTrackPosition(null, 2), AlbumTrackOrder.parsePosition("02 - Second Song"))
    assertEquals(AlbumTrackPosition(null, 10), AlbumTrackOrder.parsePosition("10) Tenth"))
    assertEquals(AlbumTrackPosition(null, 3), AlbumTrackOrder.parsePosition("[03] Bracketed"))
    assertEquals(AlbumTrackPosition(null, 4), AlbumTrackOrder.parsePosition("Track 04 - Finale"))
    assertEquals(AlbumTrackPosition(null, 5), AlbumTrackOrder.parsePosition("Bài 5. Nhạc Việt"))
    assertEquals(AlbumTrackPosition(null, 1), AlbumTrackOrder.parsePosition("01 Zero Padded Space"))

    assertEquals(AlbumTrackPosition(1, 2), AlbumTrackOrder.parsePosition("1-02. Compact Disc Track"))
    assertEquals(AlbumTrackPosition(2, 5), AlbumTrackOrder.parsePosition("2.05 - Disc Two Five"))
    assertEquals(AlbumTrackPosition(1, 1), AlbumTrackOrder.parsePosition("CD1 - 01. Opening"))
    assertEquals(AlbumTrackPosition(2, 12), AlbumTrackOrder.parsePosition("Disc 2 - 12 Encore"))
    assertEquals(AlbumTrackPosition(2, 3), AlbumTrackOrder.parsePosition("Đĩa 2 - 03 Khúc Hát"))

    // Should NOT treat a non-zero-padded number followed only by space as a track prefix
    assertNull(AlbumTrackOrder.parsePosition("99 Luftballons"))
    assertNull(AlbumTrackOrder.parsePosition("21 Guns"))
    assertNull(AlbumTrackOrder.parsePosition("Diễm Xưa"))
  }

  @Test
  fun sortTracks_ordersNumberedMultiDiscAndNaturalNumbersCorrectly() {
    val shuffled = listOf(
      track("1", "10. Finale"),
      track("2", "2. Second"),
      track("3", "01 - First"),
      track("4", "CD2 - 01. Disc Two Open"),
      track("5", "CD1 - 11. Bonus"),
      track("6", "1-03. Third"),
      track("7", "Track 04 - Fourth")
    )

    val sortedTitles = AlbumTrackOrder.sortTracks(shuffled).map { it.title }
    assertEquals(
      listOf(
        "01 - First",
        "2. Second",
        "1-03. Third",
        "Track 04 - Fourth",
        "10. Finale",
        "CD1 - 11. Bonus",
        "CD2 - 01. Disc Two Open"
      ),
      sortedTitles
    )
  }

  @Test
  fun sortTracks_fallsBackToNaturalAndVietnameseSortKeyForUnnumberedTracks() {
    val tracks = listOf(
      track("1", "Em Ơi"),
      track("2", "Đêm Đông"),
      track("3", "Áo Dài"),
      track("4", "Chương 10"),
      track("5", "Chương 2"),
      track("6", "Chương 1"),
      track("7", "01. Mở Đầu")
    )

    val sortedTitles = AlbumTrackOrder.sortTracks(tracks).map { it.title }
    assertEquals(
      listOf(
        "01. Mở Đầu",
        "Áo Dài",
        "Chương 1",
        "Chương 2",
        "Chương 10",
        "Đêm Đông",
        "Em Ơi"
      ),
      sortedTitles
    )
  }

  @Test
  fun sortTracks_usesAudioFileNameWhenTitleLacksTrackNumber() {
    val tracks = listOf(
      track("a", "Last Song", remoteFileId = "https://cdn.example/10 - Last Song.flac"),
      track("b", "Second Song", localFilePath = "/music/album/02. Second Song.flac"),
      track("c", "First Song", remoteFileId = "https://cdn.example/01_First_Song.flac?token=xyz")
    )

    val sortedTitles = AlbumTrackOrder.sortTracks(tracks).map { it.title }
    assertEquals(listOf("First Song", "Second Song", "Last Song"), sortedTitles)
  }

  @Test
  fun albumGrouper_usesOriginalAlbumTrackOrder() {
    val tracks = listOf(
      track("1", "10. Kết Thúc", album = "Tuyển Tập"),
      track("2", "02. Giữa", album = "Tuyển Tập"),
      track("3", "01. Mở Màn", album = "Tuyển Tập")
    )

    val albums = AlbumGrouper.groupTracks(tracks)
    assertEquals(1, albums.size)
    assertEquals(
      listOf("01. Mở Màn", "02. Giữa", "10. Kết Thúc"),
      albums.first().tracks.map { it.title }
    )
  }

  @Test
  fun naturalCompare_comparesEmbeddedNumbersNumerically() {
    assertTrue(AlbumTrackOrder.naturalCompare("Part 2", "Part 10") < 0)
    assertTrue(AlbumTrackOrder.naturalCompare("Đà Lạt", "Em") < 0)
    assertEquals(0, AlbumTrackOrder.naturalCompare("Track 02", "Track 2"))
  }
}
