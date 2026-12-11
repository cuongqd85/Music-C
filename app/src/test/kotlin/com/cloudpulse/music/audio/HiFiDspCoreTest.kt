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
}
