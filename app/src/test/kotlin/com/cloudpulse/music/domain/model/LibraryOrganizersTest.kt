package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryOrganizersTest {

  private fun track(
    id: String,
    title: String,
    artist: String,
    album: String,
    updatedAt: Long = 1_000L
  ) = TrackEntity(
    id = id,
    provider = CloudProviderType.DIRECT_URL.dbValue,
    remoteFileId = "https://example.com/$id.mp3",
    title = title,
    artist = artist,
    album = album,
    updatedAtEpochMs = updatedAt
  )

  @Test
  fun sectionLetterFor_normalizesVietnameseDiacriticsAndDigits() {
    assertEquals("A", AlphabetSectionHelper.sectionLetterFor("Ánh Trăng"))
    assertEquals("A", AlphabetSectionHelper.sectionLetterFor("Ăn Sáng"))
    assertEquals("A", AlphabetSectionHelper.sectionLetterFor("Âm Thanh"))
    assertEquals("D", AlphabetSectionHelper.sectionLetterFor("Đêm Đông"))
    assertEquals("E", AlphabetSectionHelper.sectionLetterFor("Êm Đềm"))
    assertEquals("O", AlphabetSectionHelper.sectionLetterFor("Ở Đâu"))
    assertEquals("U", AlphabetSectionHelper.sectionLetterFor("Ước Mơ"))
    assertEquals("#", AlphabetSectionHelper.sectionLetterFor("1990s Hits"))
    assertEquals("#", AlphabetSectionHelper.sectionLetterFor("   "))
  }

  @Test
  fun albumSorter_sortsAndGroupsIntoAlphabetSections() {
    val tracks = listOf(
      track("1", "S1", "A", "Đêm Nhạc Acoustic", updatedAt = 100L),
      track("2", "S2", "A", "Ánh Sáng", updatedAt = 500L),
      track("3", "S3", "A", "Ánh Sáng", updatedAt = 500L),
      track("4", "S4", "B", "90s Classics", updatedAt = 300L)
    )
    val albums = AlbumGrouper.groupTracks(tracks)

    val sectionsAsc = AlbumSorter.groupIntoAlphabetSections(albums, descending = false)
    assertEquals(listOf("A", "D", "#"), sectionsAsc.map { it.letter })

    val byCount = AlbumSorter.sort(albums, AlbumSortOption.TRACK_COUNT_DESC)
    assertEquals("Ánh Sáng", byCount.first().name)

    val byRecent = AlbumSorter.sort(albums, AlbumSortOption.RECENTLY_ADDED)
    assertEquals("Ánh Sáng", byRecent.first().name)
    assertEquals("90s Classics", byRecent[1].name)
  }

  @Test
  fun artistGrouper_groupsTracksByArtistAndBuildsAlphabetSections() {
    val tracks = listOf(
      track("1", "Diễm Xưa", "Khánh Ly", "Album 1"),
      track("2", "Cát Bụi", "Khánh Ly", "Album 2"),
      track("3", "Lạc Trôi", "Đức Phúc", "Single")
    )

    val artists = ArtistGrouper.groupTracks(tracks)
    assertEquals(2, artists.size)
    assertEquals("Đức Phúc", artists[0].name)
    assertEquals("Khánh Ly", artists[1].name)
    assertEquals(2, artists[1].albumCount)
    assertEquals(2, artists[1].trackCount)

    val sections = ArtistGrouper.groupIntoAlphabetSections(artists)
    assertEquals(listOf("D", "K"), sections.map { it.letter })
  }
}
