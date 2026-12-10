package com.cloudpulse.music.playback

import androidx.media3.common.Player
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.RepeatMode
import com.cloudpulse.music.ui.player.formatDurationMs
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackLogicTest {

  @Test
  fun repeatMode_cyclesCorrectlyOffAllOneOff() {
    assertEquals(RepeatMode.ALL, MediaItemMapper.nextRepeatMode(RepeatMode.OFF))
    assertEquals(RepeatMode.ONE, MediaItemMapper.nextRepeatMode(RepeatMode.ALL))
    assertEquals(RepeatMode.OFF, MediaItemMapper.nextRepeatMode(RepeatMode.ONE))
  }

  @Test
  fun repeatMode_mapsToAndFromMedia3Constants() {
    assertEquals(Player.REPEAT_MODE_OFF, MediaItemMapper.toPlayerRepeatMode(RepeatMode.OFF))
    assertEquals(Player.REPEAT_MODE_ALL, MediaItemMapper.toPlayerRepeatMode(RepeatMode.ALL))
    assertEquals(Player.REPEAT_MODE_ONE, MediaItemMapper.toPlayerRepeatMode(RepeatMode.ONE))

    assertEquals(RepeatMode.OFF, MediaItemMapper.toDomainRepeatMode(Player.REPEAT_MODE_OFF))
    assertEquals(RepeatMode.ALL, MediaItemMapper.toDomainRepeatMode(Player.REPEAT_MODE_ALL))
    assertEquals(RepeatMode.ONE, MediaItemMapper.toDomainRepeatMode(Player.REPEAT_MODE_ONE))
  }

  @Test
  fun playbackSpeed_isClampedWithinSupportedRange() {
    assertEquals(0.5f, MediaItemMapper.clampPlaybackSpeed(0.1f), 0.001f)
    assertEquals(1.25f, MediaItemMapper.clampPlaybackSpeed(1.25f), 0.001f)
    assertEquals(2.0f, MediaItemMapper.clampPlaybackSpeed(4.0f), 0.001f)
  }

  @Test
  fun playbackUiState_calculatesSafeProgressFractions() {
    val state = PlaybackUiState(
      currentTrack = QueueTrackItem(
        trackId = "t1",
        title = "Demo",
        artist = "Artist",
        album = "Album",
        artworkUrl = null,
        provider = CloudProviderType.DIRECT_URL,
        durationMs = 200_000L,
        isOfflineAvailable = false
      ),
      currentPositionMs = 50_000L,
      bufferedPositionMs = 100_000L,
      durationMs = 200_000L
    )
    assertEquals(0.25f, state.progressFraction, 0.001f)
    assertEquals(0.5f, state.bufferedFraction, 0.001f)
  }

  @Test
  fun formatDurationMs_formatsMinutesAndHoursCleanly() {
    assertEquals("00:00", formatDurationMs(0L))
    assertEquals("00:00", formatDurationMs(-500L))
    assertEquals("03:45", formatDurationMs(225_000L))
    assertEquals("1:05:09", formatDurationMs(3_909_000L))
  }
}
