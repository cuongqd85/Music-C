package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayGainResolverTest {

  @Test
  fun parseTags_parsesVorbisId3AndR128Formats() {
    val vorbis = ReplayGainResolver.parseTags(
      mapOf(
        "REPLAYGAIN_TRACK_GAIN" to "-6.54 dB",
        "REPLAYGAIN_ALBUM_GAIN" to "+1.20 dB",
        "REPLAYGAIN_TRACK_PEAK" to "0.988525",
        "REPLAYGAIN_ALBUM_PEAK" to "1.02"
      )
    )
    assertEquals(-6.54f, vorbis.trackGainDb!!, 1e-4f)
    assertEquals(1.20f, vorbis.albumGainDb!!, 1e-4f)
    assertEquals(0.988525f, vorbis.trackPeak!!, 1e-5f)
    assertEquals(1.02f, vorbis.albumPeak!!, 1e-4f)

    // Unicode minus + comma decimal + space/lowercase key
    val localized = ReplayGainResolver.parseTags(
      mapOf("replaygain track gain" to "\u22123,25 dB")
    )
    assertEquals(-3.25f, localized.trackGainDb!!, 1e-4f)
    assertNull(localized.albumGainDb)

    // Opus R128 Q7.8 fixed point (-256 -> -1.0 dB + 5.0 dB offset = +4.0 dB)
    val opus = ReplayGainResolver.parseTags(
      mapOf("R128_TRACK_GAIN" to "-256", "R128_ALBUM_GAIN" to "-512")
    )
    assertEquals(4.0f, opus.trackGainDb!!, 1e-4f)
    assertEquals(3.0f, opus.albumGainDb!!, 1e-4f)
  }

  @Test
  fun resolve_offModeReturnsDisabledAndPreservesZeroCopyBypass() {
    val tags = ReplayGainTags(trackGainDb = -7.5f, albumGainDb = -6.0f, trackPeak = 0.99f)
    val decision = ReplayGainResolver.resolve(
      AudiophileDspSettings(replayGainMode = ReplayGainMode.OFF),
      tags
    )
    assertEquals(ReplayGainDecision.DISABLED, decision)
    assertFalse(decision.isActive)
    assertFalse(decision.requiresLimiter)

    val bypassCfg = SoftwareDspConfig(
      eqEnabled = false,
      limiterEnabled = false,
      enableTpdfDither = false,
      replayGainDb = if (decision.isActive) decision.gainDb else 0f
    )
    assertTrue(bypassCfg.isZeroCopyBypass)
  }

  @Test
  fun resolve_selectsTrackOrAlbumAndFallsBackToPreampWithoutRg() {
    val bothTags = ReplayGainTags(trackGainDb = -5.0f, albumGainDb = -3.0f, trackPeak = 0.9f)

    val trackMode = ReplayGainResolver.resolve(
      AudiophileDspSettings(replayGainMode = ReplayGainMode.TRACK),
      bothTags
    )
    assertEquals(-5.0f, trackMode.gainDb, 1e-4f)
    assertEquals(ReplayGainSource.TRACK, trackMode.source)
    assertFalse(trackMode.requiresLimiter)

    val albumMode = ReplayGainResolver.resolve(
      AudiophileDspSettings(replayGainMode = ReplayGainMode.ALBUM),
      bothTags
    )
    assertEquals(-3.0f, albumMode.gainDb, 1e-4f)
    assertEquals(ReplayGainSource.ALBUM, albumMode.source)

    // Album mode with only track tag falls back to track tag
    val onlyTrack = ReplayGainTags(trackGainDb = -4.2f)
    val fallbackToTrack = ReplayGainResolver.resolve(
      AudiophileDspSettings(replayGainMode = ReplayGainMode.ALBUM),
      onlyTrack
    )
    assertEquals(-4.2f, fallbackToTrack.gainDb, 1e-4f)
    assertEquals(ReplayGainSource.TRACK, fallbackToTrack.source)

    // No tags -> preampWithoutRgDb
    val noTags = ReplayGainResolver.resolve(
      AudiophileDspSettings(
        replayGainMode = ReplayGainMode.TRACK,
        preampWithoutRgDb = -4.0f,
        preventClipping = true
      ),
      ReplayGainTags.NONE
    )
    assertEquals(-4.0f, noTags.gainDb, 1e-4f)
    assertEquals(ReplayGainSource.PREAMP_NO_TAG, noTags.source)
    assertFalse(noTags.requiresLimiter)
  }

  @Test
  fun resolve_clampsExtremeGainsToSafeRange() {
    val settings = AudiophileDspSettings(
      replayGainMode = ReplayGainMode.TRACK,
      preventClipping = false
    )
    val tooLoud = ReplayGainResolver.resolve(settings, ReplayGainTags(trackGainDb = 24.0f))
    assertEquals(12.0f, tooLoud.gainDb, 1e-4f)

    val tooQuiet = ReplayGainResolver.resolve(settings, ReplayGainTags(trackGainDb = -30.0f))
    assertEquals(-15.0f, tooQuiet.gainDb, 1e-4f)
  }

  @Test
  fun resolve_preventClippingReducesGainByPeakAndEngagesLimiterOnPositiveGain() {
    // Peak = 0.8 -> headroom is -20 * log10(0.8) = +1.9382 dB
    val tags = ReplayGainTags(trackGainDb = 6.0f, trackPeak = 0.8f)

    val safe = ReplayGainResolver.resolve(
      AudiophileDspSettings(replayGainMode = ReplayGainMode.TRACK, preventClipping = true),
      tags
    )
    assertEquals(1.9382f, safe.gainDb, 1e-3f)
    assertTrue(safe.peakLimited)
    assertTrue(safe.requiresLimiter)

    // Peak = 1.0 with positive gain -> capped to 0 dB
    val fullScale = ReplayGainResolver.resolve(
      AudiophileDspSettings(replayGainMode = ReplayGainMode.TRACK, preventClipping = true),
      ReplayGainTags(trackGainDb = 4.0f, trackPeak = 1.0f)
    )
    assertEquals(0.0f, fullScale.gainDb, 1e-4f)
    assertTrue(fullScale.peakLimited)
    assertFalse(fullScale.requiresLimiter)

    // With preventClipping disabled, full +6 dB passes without peak capping
    val unclipped = ReplayGainResolver.resolve(
      AudiophileDspSettings(replayGainMode = ReplayGainMode.TRACK, preventClipping = false),
      tags
    )
    assertEquals(6.0f, unclipped.gainDb, 1e-4f)
    assertFalse(unclipped.peakLimited)
    assertFalse(unclipped.requiresLimiter)
  }
}
