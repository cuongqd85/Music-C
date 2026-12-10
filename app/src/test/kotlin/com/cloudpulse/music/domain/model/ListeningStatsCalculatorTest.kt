package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningStatsCalculatorTest {

  private fun track(
    id: String,
    title: String,
    artist: String,
    plays: Int,
    lastPlayed: Long? = null,
    deletedAt: Long? = null
  ) = TrackEntity(
    id = id,
    provider = "google_drive",
    remoteFileId = "r_$id",
    title = title,
    artist = artist,
    album = "Album",
    playCount = plays,
    lastPlayedAtEpochMs = lastPlayed,
    deletedAtEpochMs = deletedAt
  )

  @Test
  fun compute_withNoPlayedTracks_returnsEmptyStats() {
    val stats = ListeningStatsCalculator.compute(
      listOf(track("1", "Unplayed", "Artist A", plays = 0))
    )
    assertFalse(stats.hasData)
    assertEquals(0, stats.totalPlays)
    assertTrue(stats.topTracks.isEmpty())
    assertTrue(stats.topArtists.isEmpty())
  }

  @Test
  fun compute_ranksTop5TracksAndTop3ArtistsIgnoringDeletedAndGenericHosts() {
    val tracks = listOf(
      track("1", "Song 1", "Lệ Quyên", plays = 12, lastPlayed = 500L),
      track("2", "Song 2", "lệ quyên", plays = 8, lastPlayed = 400L),
      track("3", "Song 3", "Quang Dũng", plays = 15, lastPlayed = 300L),
      track("4", "Song 4", "Bằng Kiều", plays = 10, lastPlayed = 600L),
      track("5", "Song 5", "Mỹ Tâm", plays = 6, lastPlayed = 200L),
      track("6", "Song 6", "Trịnh Công Sơn", plays = 3, lastPlayed = 100L),
      track("7", "Generic File", "Google Drive (Chia sẻ)", plays = 25, lastPlayed = 900L),
      track("8", "Deleted Hit", "Lệ Quyên", plays = 99, deletedAt = 1_700_000_000L)
    )

    val stats = ListeningStatsCalculator.compute(tracks)
    assertTrue(stats.hasData)
    // Total excludes deleted track #8: 12+8+15+10+6+3+25 = 79
    assertEquals(79, stats.totalPlays)
    assertEquals(7, stats.playedTracksCount)

    // Top 5 tracks sorted by playCount descending
    assertEquals(5, stats.topTracks.size)
    assertEquals(listOf("7", "3", "1", "4", "2"), stats.topTracks.map { it.id })

    // Top 3 artists exclude generic "Google Drive (Chia sẻ)" when named artists exist:
    // Lệ Quyên (12+8=20), Quang Dũng (15), Bằng Kiều (10)
    assertEquals(3, stats.topArtists.size)
    assertEquals(20, stats.topArtists[0].totalPlays)
    assertEquals(2, stats.topArtists[0].trackCount)
    assertEquals("Quang Dũng", stats.topArtists[1].artistName)
    assertEquals(15, stats.topArtists[1].totalPlays)
    assertEquals("Bằng Kiều", stats.topArtists[2].artistName)
    assertEquals(10, stats.topArtists[2].totalPlays)
  }
}
