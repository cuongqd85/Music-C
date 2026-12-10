package com.cloudpulse.music.playback

import com.cloudpulse.music.data.local.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHandoffSelectorTest {

  private fun track(
    id: String,
    lastPlayedAt: Long?,
    lastPosMs: Long = 0L,
    durationMs: Long = 240_000L,
    deletedAt: Long? = null
  ) = TrackEntity(
    id = id,
    provider = "google_drive",
    remoteFileId = "remote_$id",
    title = "Track $id",
    artist = "Artist",
    album = "Album",
    durationMs = durationMs,
    lastPositionMs = lastPosMs,
    lastPlayedAtEpochMs = lastPlayedAt,
    deletedAtEpochMs = deletedAt
  )

  @Test
  fun returnsNullWhenNoTracksHavePlaybackHistory() {
    assertNull(PlaybackHandoffSelector.selectMostRecent(emptyList()))
    assertNull(
      PlaybackHandoffSelector.selectMostRecent(
        listOf(track("1", lastPlayedAt = null), track("2", lastPlayedAt = 0L))
      )
    )
  }

  @Test
  fun selectsMostRecentActiveTrackAndPreservesMidTrackResumePosition() {
    val older = track("old", lastPlayedAt = 1_000L, lastPosMs = 45_000L)
    val deletedNewer = track("del", lastPlayedAt = 9_000L, lastPosMs = 80_000L, deletedAt = 9_500L)
    val latest = track("latest", lastPlayedAt = 5_000L, lastPosMs = 92_000L, durationMs = 240_000L)

    val selected = PlaybackHandoffSelector.selectMostRecent(listOf(older, deletedNewer, latest))
    assertNotNull(selected)
    assertEquals("latest", selected!!.track.id)
    assertEquals(92_000L, selected.resumePositionMs)
    assertTrue(selected.hasResumePosition)
  }

  @Test
  fun resetsResumePositionWhenTooEarlyOrNearTrackEnd() {
    val early = track("early", lastPlayedAt = 5_000L, lastPosMs = 3_500L, durationMs = 200_000L)
    val earlySelected = PlaybackHandoffSelector.selectMostRecent(listOf(early))
    assertNotNull(earlySelected)
    assertEquals(0L, earlySelected!!.resumePositionMs)
    assertFalse(earlySelected.hasResumePosition)

    val nearEnd = track("end", lastPlayedAt = 6_000L, lastPosMs = 195_000L, durationMs = 200_000L)
    val endSelected = PlaybackHandoffSelector.selectMostRecent(listOf(nearEnd))
    assertNotNull(endSelected)
    assertEquals(0L, endSelected!!.resumePositionMs)
    assertFalse(endSelected.hasResumePosition)
  }
}
