package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioProConfigTest {

  @Test
  fun clampCrossfadeSeconds_boundsIntoZeroToFive() {
    assertEquals(0, AudioProHelper.clampCrossfadeSeconds(-10))
    assertEquals(0, AudioProHelper.clampCrossfadeSeconds(0))
    assertEquals(3, AudioProHelper.clampCrossfadeSeconds(3))
    assertEquals(5, AudioProHelper.clampCrossfadeSeconds(5))
    assertEquals(5, AudioProHelper.clampCrossfadeSeconds(99))
  }

  @Test
  fun audioProSettings_exposesClampedDurationAndFlag() {
    val gapless = AudioProSettings(skipSilenceEnabled = true, crossfadeSeconds = 0)
    assertTrue(gapless.skipSilenceEnabled)
    assertFalse(gapless.isCrossfadeEnabled)
    assertEquals(0L, gapless.crossfadeMs)

    val crossfade = AudioProSettings(skipSilenceEnabled = false, crossfadeSeconds = 8)
    assertFalse(crossfade.skipSilenceEnabled)
    assertTrue(crossfade.isCrossfadeEnabled)
    assertEquals(5_000L, crossfade.crossfadeMs)
  }

  @Test
  fun outgoingFadeGain_behavesSmoothlyWithinBounds() {
    assertEquals(1f, AudioProHelper.computeOutgoingFadeGain(remainingMs = 5_000L, crossfadeMs = 0L), 0.0001f)
    assertEquals(1f, AudioProHelper.computeOutgoingFadeGain(remainingMs = 4_000L, crossfadeMs = 3_000L), 0.0001f)
    assertEquals(0.05f, AudioProHelper.computeOutgoingFadeGain(remainingMs = 0L, crossfadeMs = 3_000L), 0.0001f)
    assertEquals(0.05f, AudioProHelper.computeOutgoingFadeGain(remainingMs = -500L, crossfadeMs = 3_000L), 0.0001f)

    val midGain = AudioProHelper.computeOutgoingFadeGain(remainingMs = 1_500L, crossfadeMs = 3_000L)
    assertTrue("Expected mid outgoing gain between 0.05 and 1.0, got $midGain", midGain in 0.05f..0.99f)
  }

  @Test
  fun incomingFadeGain_behavesSmoothlyWithinBounds() {
    assertEquals(1f, AudioProHelper.computeIncomingFadeGain(elapsedMs = 100L, crossfadeMs = 0L), 0.0001f)
    assertEquals(0.15f, AudioProHelper.computeIncomingFadeGain(elapsedMs = 0L, crossfadeMs = 3_000L), 0.0001f)
    assertEquals(1f, AudioProHelper.computeIncomingFadeGain(elapsedMs = 3_000L, crossfadeMs = 3_000L), 0.0001f)
    assertEquals(1f, AudioProHelper.computeIncomingFadeGain(elapsedMs = 5_000L, crossfadeMs = 3_000L), 0.0001f)

    val halfGain = AudioProHelper.computeIncomingFadeGain(elapsedMs = 1_500L, crossfadeMs = 3_000L)
    assertEquals(0.575f, halfGain, 0.001f)
  }

  @Test
  fun formatCrossfadeLabel_formatsGaplessAndSeconds() {
    assertEquals("Gapless (0s)", AudioProHelper.formatCrossfadeLabel(0))
    assertEquals("Gapless (0s)", AudioProHelper.formatCrossfadeLabel(-2))
    assertEquals("Crossfade 3s", AudioProHelper.formatCrossfadeLabel(3))
    assertEquals("Crossfade 5s", AudioProHelper.formatCrossfadeLabel(12))
  }
}
