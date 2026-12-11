package com.cloudpulse.music.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvMediaKeyMapperTest {

  @Test
  fun mapsAllRemoteMediaKeysOnActionDown() {
    assertEquals(
      TvMediaAction.PLAY_PAUSE,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_PLAY_PAUSE, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.PLAY,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_PLAY, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.PAUSE,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_PAUSE, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.NEXT,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_NEXT, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.PREVIOUS,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_PREVIOUS, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.FAST_FORWARD,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_FAST_FORWARD, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.REWIND,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_REWIND, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.NEXT,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_CHANNEL_UP, TvMediaKeyMapper.ACTION_DOWN)
    )
    assertEquals(
      TvMediaAction.PREVIOUS,
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_CHANNEL_DOWN, TvMediaKeyMapper.ACTION_DOWN)
    )
  }

  @Test
  fun ignoresActionUpAndUnrelatedKeys() {
    assertNull(
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_PLAY_PAUSE, TvMediaKeyMapper.ACTION_UP)
    )
    assertNull(
      TvMediaKeyMapper.mapKeyEvent(TvMediaKeyMapper.KEYCODE_MEDIA_NEXT, TvMediaKeyMapper.ACTION_UP)
    )
    // D-Pad up/down/center & Volume keys must not be intercepted as media keys
    assertNull(TvMediaKeyMapper.mapKeyEvent(19, TvMediaKeyMapper.ACTION_DOWN))
    assertNull(TvMediaKeyMapper.mapKeyEvent(23, TvMediaKeyMapper.ACTION_DOWN))
    assertNull(TvMediaKeyMapper.mapKeyEvent(24, TvMediaKeyMapper.ACTION_DOWN))
  }

  @Test
  fun tvModeDetectorCombinesHardwareFlagsAndPreviewOverride() {
    assertFalse(TvModeDetector.shouldUseTvUi(isTelevisionUiMode = false, hasLeanbackFeature = false, previewTvModeEnabled = false))
    assertTrue(TvModeDetector.shouldUseTvUi(isTelevisionUiMode = true, hasLeanbackFeature = false, previewTvModeEnabled = false))
    assertTrue(TvModeDetector.shouldUseTvUi(isTelevisionUiMode = false, hasLeanbackFeature = true, previewTvModeEnabled = false))
    assertTrue(TvModeDetector.shouldUseTvUi(isTelevisionUiMode = false, hasLeanbackFeature = false, previewTvModeEnabled = true))
  }
}
