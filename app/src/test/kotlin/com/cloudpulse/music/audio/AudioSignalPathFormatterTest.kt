package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSignalPathFormatterTest {

  @Test
  fun build_formatsIdleStateCleanly() {
    val idleDefault = AudioSignalPathFormatter.build(SignalPathSnapshot())
    assertFalse(idleDefault.isPlaying)
    assertTrue(idleDefault.isBitTransparent)
    assertEquals(4, idleDefault.stages.size)
    assertEquals("Chưa phát", idleDefault.stage(SignalPathStageKind.SOURCE)?.summary)
    assertEquals("${AudioSignalPathFormatter.BYPASS_LABEL} (Limiter chờ)", idleDefault.stage(SignalPathStageKind.DSP)?.summary)

    val pureIdle = AudioSignalPathFormatter.build(
      SignalPathSnapshot(dspConfig = SoftwareDspConfig(limiterEnabled = false))
    )
    assertEquals(AudioSignalPathFormatter.BYPASS_LABEL, pureIdle.stage(SignalPathStageKind.DSP)?.summary)
  }

  @Test
  fun build_formatsBitTransparentHiResFlacToUsbDac() {
    val path = AudioSignalPathFormatter.build(
      SignalPathSnapshot(
        mimeType = "audio/flac",
        sampleRateHz = 96_000,
        bitrateKbps = 2850,
        channelCount = 2,
        decoderName = "ffmpeg",
        dspConfig = SoftwareDspConfig(
          eqEnabled = false,
          limiterEnabled = false,
          enableTpdfDither = false
        ),
        routeType = AudioRouteType.USB_DAC,
        routeDisplayName = "FiiO KA13 USB DAC",
        outputPcmLabel = "PCM 32-bit Float / 96 kHz"
      )
    )

    assertTrue(path.isPlaying)
    assertTrue(path.isBitTransparent)
    assertEquals("FLAC · 96 kHz · 2850 kbps", path.stage(SignalPathStageKind.SOURCE)?.summary)
    assertEquals("FFmpeg", path.stage(SignalPathStageKind.DECODER)?.summary)
    assertEquals("Bypass nguyên bản", path.stage(SignalPathStageKind.DSP)?.summary)
    assertEquals("USB DAC", path.stage(SignalPathStageKind.OUTPUT)?.summary)
    assertEquals("FLAC 96 kHz · Bypass → USB DAC", path.badgeLabel)
    assertEquals(
      "FLAC · 96 kHz · 2850 kbps → FFmpeg → Bypass nguyên bản → USB DAC",
      path.compactLine()
    )
  }

  @Test
  fun build_formatsFull64BitDspChainWithEqReplayGainCrossfeedBalance() {
    val rg = ReplayGainDecision(
      gainDb = -4.5f,
      source = ReplayGainSource.ALBUM,
      peakLimited = true,
      requiresLimiter = false
    )
    val dsp = SoftwareDspConfig(
      eqEnabled = true,
      preampDb = -1.0f,
      effectiveBandsDb = List(10) { if (it == 0) 3.0f else 0f },
      limiterEnabled = true,
      limiterCeilingDb = -1.0f,
      replayGainDb = -4.5f,
      balance = -0.25f,
      crossfeedEnabled = true,
      crossfeedLevel = CrossfeedLevel.STRONG
    )

    val path = AudioSignalPathFormatter.build(
      SignalPathSnapshot(
        mimeType = "audio/mpeg",
        sampleRateHz = 44_100,
        bitrateKbps = 320,
        channelCount = 2,
        decoderName = "c2.android.mp3.decoder",
        dspConfig = dsp,
        presetName = "Bass Boost",
        replayGain = rg,
        routeType = AudioRouteType.BLUETOOTH,
        routeDisplayName = "Sony WH-1000XM5"
      )
    )

    assertFalse(path.isBitTransparent)
    assertEquals("MP3 · 44.1 kHz · 320 kbps", path.stage(SignalPathStageKind.SOURCE)?.summary)
    assertEquals("ExoPlayer (MediaCodec)", path.stage(SignalPathStageKind.DECODER)?.summary)
    val dspStage = path.stage(SignalPathStageKind.DSP)!!
    assertTrue(dspStage.summary.contains("RG Album gain · -4.5 dB"))
    assertTrue(dspStage.summary.contains("64-bit EQ (Bass Boost)"))
    assertTrue(dspStage.summary.contains("Crossfeed Mạnh"))
    assertTrue(dspStage.summary.contains("Balance Trái 25%"))
    assertTrue(dspStage.details.any { it.contains("True-Peak Limiter -1.0 dBTP") })
    assertTrue(dspStage.details.any { it.contains("chống clipping") })
    assertEquals("Bluetooth", path.stage(SignalPathStageKind.OUTPUT)?.summary)
    assertEquals("MP3 44.1 kHz · DSP 64-bit → Bluetooth", path.badgeLabel)
  }

  @Test
  fun build_mapsAllOutputRoutesAndHandlesNonStereoCrossfeedGracefully() {
    assertEquals("Loa máy", AudioSignalPathFormatter.formatOutput(AudioRouteType.PHONE_SPEAKER))
    assertEquals("Loa máy", AudioSignalPathFormatter.formatOutput(AudioRouteType.TV_SPEAKER))
    assertEquals("Bluetooth", AudioSignalPathFormatter.formatOutput(AudioRouteType.BLUETOOTH))
    assertEquals("USB DAC", AudioSignalPathFormatter.formatOutput(AudioRouteType.USB_DAC))
    assertEquals("Tai nghe dây", AudioSignalPathFormatter.formatOutput(AudioRouteType.WIRED_ANALOG))

    // Mono stream with crossfeed enabled stays bit-transparent since crossfeed is stereo-only
    val monoPath = AudioSignalPathFormatter.build(
      SignalPathSnapshot(
        mimeType = "audio/flac",
        sampleRateHz = 44_100,
        channelCount = 1,
        dspConfig = SoftwareDspConfig(
          eqEnabled = false,
          limiterEnabled = false,
          crossfeedEnabled = true,
          crossfeedLevel = CrossfeedLevel.MEDIUM
        ),
        routeType = AudioRouteType.WIRED_ANALOG
      )
    )
    assertTrue(monoPath.isBitTransparent)
    assertTrue(monoPath.stage(SignalPathStageKind.DSP)!!.details.any { it.contains("Stereo") })

    // Stereo stream with monoDownmix active reports Mono stage cleanly
    val downmixPath = AudioSignalPathFormatter.build(
      SignalPathSnapshot(
        mimeType = "audio/flac",
        sampleRateHz = 48_000,
        channelCount = 2,
        dspConfig = SoftwareDspConfig(
          eqEnabled = false,
          limiterEnabled = false,
          monoDownmix = true,
          crossfeedEnabled = true,
          crossfeedLevel = CrossfeedLevel.STRONG
        ),
        routeType = AudioRouteType.WIRED_ANALOG
      )
    )
    assertFalse(downmixPath.isBitTransparent)
    assertEquals("Mono", downmixPath.stage(SignalPathStageKind.DSP)?.summary)
  }
}
