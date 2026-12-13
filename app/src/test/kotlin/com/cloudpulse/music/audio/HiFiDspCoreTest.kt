package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class HiFiDspCoreTest {

  @Test
  fun zeroGainEq_preservesSignalTransparency() {
    val core = HiFiDspCore()
    core.configureStream(sampleRate = 48_000, channels = 2)
    val cfg = SoftwareDspConfig(
      eqEnabled = true,
      preampDb = 0f,
      effectiveBandsDb = AudioEqDefaults.FLAT_BANDS,
      limiterEnabled = false,
      enableTpdfDither = false
    )
    val frame = doubleArrayOf(0.42, -0.37)
    core.processFrame(frame, 2, cfg)
    assertEquals(0.42, frame[0], 1e-6)
    assertEquals(-0.37, frame[1], 1e-6)
  }

  @Test
  fun biquadEq_boostsTargetBandFrequencyAndLimiterEnforcesCeiling() {
    val core = HiFiDspCore()
    val sampleRate = 48_000
    core.configureStream(sampleRate = sampleRate, channels = 2)

    val bands = List(10) { idx -> if (idx == 5) 6.0f else 0f } // +6 dB at 1 kHz
    val eqCfg = SoftwareDspConfig(
      eqEnabled = true,
      preampDb = 0f,
      effectiveBandsDb = bands,
      limiterEnabled = false
    )

    var sumSqIn = 0.0
    var sumSqOut = 0.0
    val frame = DoubleArray(2)
    for (n in 0 until 2048) {
      val s = 0.1 * sin(2.0 * PI * 1000.0 * n / sampleRate)
      frame[0] = s
      frame[1] = s
      core.processFrame(frame, 2, eqCfg)
      if (n >= 512) {
        sumSqIn += s * s
        sumSqOut += frame[0] * frame[0]
      }
    }
    val rmsRatio = sqrt(sumSqOut / sumSqIn)
    assertTrue("Expected ~2x (+6 dB) boost at 1kHz, got ratio=$rmsRatio", rmsRatio in 1.7..2.3)

    // True-Peak Limiter strictly clamps loud overdrive below -1.0 dBTP (~0.8913)
    val btLimiterCfg = SoftwareDspConfig(
      eqEnabled = true,
      preampDb = 12f,
      effectiveBandsDb = AudioEqDefaults.FLAT_BANDS,
      limiterEnabled = true,
      limiterCeilingDb = -1.0f
    )
    val ceilingLinear = HiFiDspCore.dbToLinear(-1.0)
    core.resetState()
    for (n in 0 until 512) {
      val s = 0.8 * sin(2.0 * PI * 440.0 * n / sampleRate)
      frame[0] = s
      frame[1] = -s
      core.processFrame(frame, 2, btLimiterCfg)
      assertTrue("Left exceeded limiter ceiling", abs(frame[0]) <= ceilingLinear + 1e-5)
      assertTrue("Right exceeded limiter ceiling", abs(frame[1]) <= ceilingLinear + 1e-5)
    }
  }

  @Test
  fun quantizeToPcm16_tpdfDitherStaysWithinOneLsbAndClampsFullScale() {
    val core = HiFiDspCore()
    val mid = core.quantizeToPcm16(0.5, applyTpdfDither = true)
    assertTrue("Mid-scale dithered sample out of range: $mid", mid in 16380..16388)
    assertEquals(Short.MAX_VALUE, core.quantizeToPcm16(1.5, applyTpdfDither = true))
    assertEquals(Short.MIN_VALUE, core.quantizeToPcm16(-1.5, applyTpdfDither = true))
  }

  @Test
  fun balanceMath_attenuatesOppositeChannelAndPreservesNonStereo() {
    assertEquals(1.0 to 1.0, BalanceMath.channelGains(0f))
    assertEquals(1.0 to 0.0, BalanceMath.channelGains(-1f))
    assertEquals(0.0 to 1.0, BalanceMath.channelGains(1f))
    val (lHalf, rHalf) = BalanceMath.channelGains(0.5f)
    assertEquals(0.5, lHalf, 1e-6)
    assertEquals(1.0, rHalf, 1e-6)
    assertEquals("Cân giữa", BalanceMath.formatLabel(0f))
    assertEquals("Trái 50%", BalanceMath.formatLabel(-0.5f))
    assertEquals("Phải 100%", BalanceMath.formatLabel(1f))

    val core = HiFiDspCore()
    core.configureStream(sampleRate = 48_000, channels = 2)
    val leftBiasCfg = SoftwareDspConfig(
      eqEnabled = false,
      limiterEnabled = false,
      balance = -0.6f
    )
    val stereo = doubleArrayOf(0.5, 0.5)
    core.processFrame(stereo, 2, leftBiasCfg)
    assertEquals(0.5, stereo[0], 1e-6)
    assertEquals(0.2, stereo[1], 1e-6)

    // Mono stream is unaffected by stereo-only balance
    val mono = doubleArrayOf(0.5)
    core.processFrame(mono, 1, leftBiasCfg)
    assertEquals(0.5, mono[0], 1e-6)
  }

  @Test
  fun crossfeed_preservesMonoBassBleedsLowFreqStereoAndRejectsHighFreq() {
    val sampleRate = 48_000
    val core = HiFiDspCore()
    core.configureStream(sampleRate = sampleRate, channels = 2)

    // 1. Center-panned (L == R) 100 Hz bass must NOT bloat or change amplitude
    val strongCfg = SoftwareDspConfig(
      eqEnabled = false,
      limiterEnabled = false,
      crossfeedEnabled = true,
      crossfeedLevel = CrossfeedLevel.STRONG
    )
    val frame = DoubleArray(2)
    for (n in 0 until 1024) {
      val bass = 0.6 * sin(2.0 * PI * 100.0 * n / sampleRate)
      frame[0] = bass
      frame[1] = bass
      core.processFrame(frame, 2, strongCfg)
      assertEquals("Mono bass left changed", bass, frame[0], 1e-9)
      assertEquals("Mono bass right changed", bass, frame[1], 1e-9)
    }

    // 2. Measure bleed RMS from hard-left sine into right channel
    fun measureRightBleedRms(freqHz: Double, level: CrossfeedLevel): Double {
      core.resetState()
      val cfg = SoftwareDspConfig(
        eqEnabled = false,
        limiterEnabled = false,
        crossfeedEnabled = true,
        crossfeedLevel = level
      )
      var sumSqRight = 0.0
      var count = 0
      for (n in 0 until 4096) {
        frame[0] = 0.5 * sin(2.0 * PI * freqHz * n / sampleRate)
        frame[1] = 0.0
        core.processFrame(frame, 2, cfg)
        if (n >= 1024) {
          sumSqRight += frame[1] * frame[1]
          count++
        }
      }
      return sqrt(sumSqRight / count)
    }

    val lightLow = measureRightBleedRms(150.0, CrossfeedLevel.LIGHT)
    val medLow = measureRightBleedRms(150.0, CrossfeedLevel.MEDIUM)
    val strongLow = measureRightBleedRms(150.0, CrossfeedLevel.STRONG)
    assertTrue("Expected monotonic crossfeed bleed: $lightLow < $medLow < $strongLow", lightLow > 0.03 && lightLow < medLow && medLow < strongLow)

    // 3. 700 Hz low-pass must strongly attenuate high-frequency (8 kHz) crossfeed bleed
    val strongHigh = measureRightBleedRms(8_000.0, CrossfeedLevel.STRONG)
    assertTrue(
      "Expected 8 kHz crossfeed bleed ($strongHigh) to be far below 150 Hz ($strongLow)",
      strongHigh < strongLow * 0.05
    )

    // 4. Non-stereo streams skip crossfeed and allow zero-copy bypass
    assertTrue(strongCfg.isBypassFor(channels = 1, isFloat = true))
    assertTrue(strongCfg.isBypassFor(channels = 6, isFloat = true))
    assertTrue(!strongCfg.isBypassFor(channels = 2, isFloat = true))
  }

  @Test
  fun replayGain_scalesAmplitudeIn64BitAndRespectsLimiter() {
    val core = HiFiDspCore()
    core.configureStream(sampleRate = 48_000, channels = 2)

    val minus6Db = SoftwareDspConfig(
      eqEnabled = false,
      limiterEnabled = false,
      replayGainDb = -6.0206f
    )
    val frame = doubleArrayOf(0.8, -0.4)
    core.processFrame(frame, 2, minus6Db)
    assertEquals(0.4, frame[0], 1e-3)
    assertEquals(-0.2, frame[1], 1e-3)

    // Positive ReplayGain with limiter active strictly respects ceiling
    val boostWithLimiter = SoftwareDspConfig(
      eqEnabled = false,
      limiterEnabled = true,
      limiterCeilingDb = -0.5f,
      replayGainDb = 12f
    )
    val ceiling = HiFiDspCore.dbToLinear(-0.5)
    core.resetState()
    for (n in 0 until 256) {
      val s = 0.7 * sin(2.0 * PI * 440.0 * n / 48_000.0)
      frame[0] = s
      frame[1] = s
      core.processFrame(frame, 2, boostWithLimiter)
      assertTrue("ReplayGain + Limiter exceeded ceiling", abs(frame[0]) <= ceiling + 1e-5)
    }
  }

  @Test
  fun parametricEq_peakLowShelfHighShelf_shapeTargetFrequenciesAccurately() {
    val sampleRate = 48_000

    fun measureGainRatio(freqHz: Double, config: SoftwareDspConfig): Double {
      val core = HiFiDspCore()
      core.configureStream(sampleRate = sampleRate, channels = 2)
      val frame = DoubleArray(2)
      var sumSqIn = 0.0
      var sumSqOut = 0.0
      val totalSamples = 8192
      val warmupSamples = 2048
      for (n in 0 until totalSamples) {
        val s = 0.1 * sin(2.0 * PI * freqHz * n / sampleRate)
        frame[0] = s
        frame[1] = s
        core.processFrame(frame, 2, config)
        if (n >= warmupSamples) {
          sumSqIn += s * s
          sumSqOut += frame[0] * frame[0]
        }
      }
      return sqrt(sumSqOut / sumSqIn)
    }

    // 1. Peak (PK): +6 dB (~2.0x) at 2500 Hz, Q = 2.0 -> 2500 Hz boosted, 100 Hz untouched (~1.0x)
    val peakCfg = SoftwareDspConfig(
      eqEnabled = true,
      limiterEnabled = false,
      peqBands = listOf(PeqBand(freqHz = 2500f, gainDb = 6.0f, q = 2.0f, filterType = PeqFilterType.PEAK))
    )
    val pkAtCenter = measureGainRatio(2500.0, peakCfg)
    val pkFarAway = measureGainRatio(100.0, peakCfg)
    assertTrue("Expected PK ~2.0x at 2500 Hz, got $pkAtCenter", pkAtCenter in 1.85..2.15)
    assertTrue("Expected PK ~1.0x at 100 Hz, got $pkFarAway", pkFarAway in 0.95..1.05)

    // 2. Low-Shelf (LS): +6 dB (~2.0x) below 150 Hz, Q = 0.7071 -> 35 Hz boosted, 4000 Hz untouched
    val lsCfg = SoftwareDspConfig(
      eqEnabled = true,
      limiterEnabled = false,
      peqBands = listOf(PeqBand(freqHz = 150f, gainDb = 6.0f, q = 0.7071f, filterType = PeqFilterType.LOW_SHELF))
    )
    val lsAtBass = measureGainRatio(35.0, lsCfg)
    val lsAtTreble = measureGainRatio(4000.0, lsCfg)
    assertTrue("Expected LS ~2.0x at 35 Hz, got $lsAtBass", lsAtBass in 1.80..2.15)
    assertTrue("Expected LS ~1.0x at 4000 Hz, got $lsAtTreble", lsAtTreble in 0.95..1.05)

    // 3. High-Shelf (HS): -6 dB (~0.5x) above 4000 Hz, Q = 0.7071 -> 12000 Hz cut, 200 Hz untouched
    val hsCfg = SoftwareDspConfig(
      eqEnabled = true,
      limiterEnabled = false,
      peqBands = listOf(PeqBand(freqHz = 4000f, gainDb = -6.0f, q = 0.7071f, filterType = PeqFilterType.HIGH_SHELF))
    )
    val hsAtTreble = measureGainRatio(12_000.0, hsCfg)
    val hsAtBass = measureGainRatio(200.0, hsCfg)
    assertTrue("Expected HS ~0.5x at 12 kHz, got $hsAtTreble", hsAtTreble in 0.45..0.60)
    assertTrue("Expected HS ~1.0x at 200 Hz, got $hsAtBass", hsAtBass in 0.95..1.05)

    // 4. Disabled PEQ band passes signal through unchanged
    val disabledBandCfg = SoftwareDspConfig(
      eqEnabled = true,
      limiterEnabled = false,
      peqBands = listOf(PeqBand(freqHz = 1000f, gainDb = 9.0f, q = 1.0f, filterType = PeqFilterType.PEAK, enabled = false))
    )
    assertEquals(1.0, measureGainRatio(1000.0, disabledBandCfg), 1e-4)

    // 5. Analytical frequency response curve matches LS / PK / HS + Preamp
    val combined = listOf(
      PeqBand(105f, 4.5f, 0.70f, PeqFilterType.LOW_SHELF),
      PeqBand(2000f, -3.0f, 2.0f, PeqFilterType.PEAK),
      PeqBand(10_000f, 3.0f, 0.71f, PeqFilterType.HIGH_SHELF)
    )
    val curve = HiFiDspCore.samplePeqCurveDb(
      peqBands = combined,
      frequenciesHz = listOf(30.0, 2000.0, 16_000.0),
      sampleRateHz = 48_000.0,
      preampDb = -4.0f
    )
    assertEquals(3, curve.size)
    assertTrue("Expected ~+0.5 dB at 30 Hz (-4 preamp + ~4.5 LS), got ${curve[0]}", curve[0] in -0.5f..1.2f)
    assertTrue("Expected ~-7.0 dB at 2 kHz (-4 preamp - 3 PK), got ${curve[1]}", curve[1] in -7.8f..-6.2f)
    assertTrue("Expected ~-1.0 dB at 16 kHz (-4 preamp + ~3 HS), got ${curve[2]}", curve[2] in -2.2f..0.0f)
  }

  @Test
  fun bs2bCrossfeed_matchesOfficialFeedAttenuationDb() {
    val sampleRate = 48_000
    val core = HiFiDspCore()
    core.configureStream(sampleRate = sampleRate, channels = 2)
    val frame = DoubleArray(2)

    for (level in CrossfeedLevel.entries) {
      core.resetState()
      val cfg = SoftwareDspConfig(
        eqEnabled = false,
        limiterEnabled = false,
        crossfeedEnabled = true,
        crossfeedLevel = level
      )
      var sumSqL = 0.0
      var sumSqR = 0.0
      // Low frequency (60 Hz << 650/700 Hz) steady-state hard-left tone
      for (n in 0 until 8192) {
        frame[0] = 0.5 * sin(2.0 * PI * 60.0 * n / sampleRate)
        frame[1] = 0.0
        core.processFrame(frame, 2, cfg)
        if (n >= 2048) {
          sumSqL += frame[0] * frame[0]
          sumSqR += frame[1] * frame[1]
        }
      }
      val measuredFeedDb = -20.0 * kotlin.math.log10(sqrt(sumSqR / sumSqL))
      assertEquals(
        "BS2B ${level.bs2bName} feed attenuation mismatch",
        level.feedDb,
        measuredFeedDb,
        0.35
      )
    }

    assertEquals(CrossfeedLevel.LIGHT, CrossfeedLevel.fromDb("jan_meier"))
    assertEquals(CrossfeedLevel.MEDIUM, CrossfeedLevel.fromDb("cmoy"))
    assertEquals(CrossfeedLevel.STRONG, CrossfeedLevel.fromDb("bs2b_default"))
  }

  @Test
  fun monoDownmix_averagesChannelsBeforeBalanceAndPreservesMonoBypass() {
    val core = HiFiDspCore()
    core.configureStream(sampleRate = 48_000, channels = 2)

    val monoOnlyCfg = SoftwareDspConfig(
      eqEnabled = false,
      limiterEnabled = false,
      monoDownmix = true
    )
    val stereo = doubleArrayOf(0.8, 0.2)
    core.processFrame(stereo, 2, monoOnlyCfg)
    assertEquals(0.5, stereo[0], 1e-6)
    assertEquals(0.5, stereo[1], 1e-6)

    // Mono downmix + Balance (-0.5f attenuates Right by 50%)
    val monoBalancedCfg = monoOnlyCfg.copy(balance = -0.5f)
    val stereo2 = doubleArrayOf(0.8, 0.2)
    core.processFrame(stereo2, 2, monoBalancedCfg)
    assertEquals(0.5, stereo2[0], 1e-6)
    assertEquals(0.25, stereo2[1], 1e-6)

    // True mono stream (1 channel) allows zero-copy bypass even when monoDownmix is enabled
    assertTrue(monoOnlyCfg.isBypassFor(channels = 1, isFloat = true))
    assertTrue(!monoOnlyCfg.isBypassFor(channels = 2, isFloat = true))
  }

  @Test
  fun recommendPeqPreampDb_computesSafeAntiClippingHeadroom() {
    // 1. Cut-only or empty bands require 0 dB preamp
    assertEquals(0f, HiFiDspCore.recommendPeqPreampDb(emptyList()), 1e-4f)
    val cutOnly = listOf(
      PeqBand(1000f, -4.0f, 1.5f, PeqFilterType.PEAK),
      PeqBand(8000f, -2.5f, 0.71f, PeqFilterType.HIGH_SHELF)
    )
    assertEquals(0f, HiFiDspCore.recommendPeqPreampDb(cutOnly), 1e-4f)

    // 2. Single +6.0 dB peak -> recommends -6.5 dB (6.0 + 0.5 headroom)
    val singleBoost = listOf(PeqBand(1200f, 6.0f, 2.0f, PeqFilterType.PEAK))
    val recSingle = HiFiDspCore.recommendPeqPreampDb(singleBoost, headroomDb = 0.5)
    assertTrue("Expected ~-6.5 dB preamp, got $recSingle", recSingle in -6.7f..-6.5f)

    // 3. Disabled boost band is ignored
    val disabledBoost = listOf(PeqBand(1200f, 10.0f, 1.0f, PeqFilterType.PEAK, enabled = false))
    assertEquals(0f, HiFiDspCore.recommendPeqPreampDb(disabledBoost), 1e-4f)

    // 4. Applying recommended preamp keeps full 20 Hz..20 kHz curve strictly below 0 dB
    val stacked = listOf(
      PeqBand(120f, 5.5f, 0.71f, PeqFilterType.LOW_SHELF),
      PeqBand(50f, 3.0f, 1.4f, PeqFilterType.PEAK),
      PeqBand(6000f, 4.0f, 2.5f, PeqFilterType.PEAK)
    )
    val recStacked = HiFiDspCore.recommendPeqPreampDb(stacked, headroomDb = 0.5)
    assertTrue("Expected strong negative preamp for stacked boosts, got $recStacked", recStacked <= -7.5f)
    val verifiedCurve = HiFiDspCore.samplePeqCurveDb(
      peqBands = stacked,
      frequenciesHz = listOf(25.0, 50.0, 80.0, 120.0, 500.0, 6000.0, 16_000.0),
      preampDb = recStacked
    )
    assertTrue("All curve points must stay <= -0.3 dB after Auto-Preamp: $verifiedCurve", verifiedCurve.all { it <= -0.3f })
  }
}
