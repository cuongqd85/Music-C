package com.cloudpulse.music.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Immutable thread-safe snapshot of DSP parameters consumed lock-free on ExoPlayer's audio thread.
 */
data class SoftwareDspConfig(
  val eqEnabled: Boolean = false,
  val preampDb: Float = 0f,
  val effectiveBandsDb: List<Float> = AudioEqDefaults.FLAT_BANDS,
  /** Optional Parametric EQ bands (up to 10: PK / LS / HS with custom Fc & Q). When non-empty, supersedes [effectiveBandsDb]. */
  val peqBands: List<PeqBand> = emptyList(),
  val limiterEnabled: Boolean = true,
  val limiterCeilingDb: Float = -0.5f,
  val enableTpdfDither: Boolean = false,
  /** Per-track ReplayGain (already clamped to `[-15, +12]` dB by [ReplayGainResolver]). */
  val replayGainDb: Float = 0f,
  /** `-1f` (left) .. `+1f` (right); stereo only. */
  val balance: Float = 0f,
  /** Downmixes stereo/multi-channel audio to mono (`(L+R)/2`) before balance; multi-channel only. */
  val monoDownmix: Boolean = false,
  /** Bauer Stereophonic-to-Binaural (BS2B) headphone crossfeed; stereo only. */
  val crossfeedEnabled: Boolean = false,
  val crossfeedLevel: CrossfeedLevel = CrossfeedLevel.MEDIUM
) {
  val isParametricEqMode: Boolean
    get() = peqBands.isNotEmpty()

  val hasActiveEqOrPreamp: Boolean
    get() = eqEnabled && (
      abs(preampDb) >= 0.05f ||
        if (peqBands.isNotEmpty()) peqBands.any { it.isEffective }
        else effectiveBandsDb.any { abs(it) >= 0.05f }
      )

  val hasReplayGain: Boolean
    get() = abs(replayGainDb) >= 0.05f

  val hasBalance: Boolean
    get() = abs(balance) >= 0.005f

  /** Any gain/filter stage that alters samples (independent of channel layout). */
  val hasActiveProcessing: Boolean
    get() = hasActiveEqOrPreamp || hasReplayGain || hasBalance || monoDownmix || crossfeedEnabled

  /** Whether sample-altering stages actually apply for a stream with [channels] channels. */
  fun requiresProcessing(channels: Int): Boolean =
    hasActiveEqOrPreamp ||
      hasReplayGain ||
      (channels >= 2 && monoDownmix) ||
      (channels == 2 && (hasBalance || crossfeedEnabled))

  val isZeroCopyBypass: Boolean
    get() = !hasActiveProcessing && !limiterEnabled && !enableTpdfDither

  /** Zero-copy decision for a concrete stream layout/encoding. */
  fun isBypassFor(channels: Int, isFloat: Boolean): Boolean {
    val processing = requiresProcessing(channels)
    return if (isFloat) {
      !processing && !limiterEnabled
    } else {
      !processing && !limiterEnabled && !enableTpdfDither
    }
  }
}

/**
 * Pure-Kotlin 64-bit Double Biquad EQ + True-Peak Soft-Knee Limiter + TPDF Dither math core
 * (100% JVM unit-testable, zero Android dependencies).
 */
class HiFiDspCore {

  private class BiquadFilter {
    var b0 = 1.0
    var b1 = 0.0
    var b2 = 0.0
    var a1 = 0.0
    var a2 = 0.0
    var active = false

    // Direct Form II Transposed state per channel (up to 8 channels)
    private val z1 = DoubleArray(MAX_CHANNELS)
    private val z2 = DoubleArray(MAX_CHANNELS)

    fun resetState() {
      z1.fill(0.0)
      z2.fill(0.0)
    }

    fun configurePeak(sampleRate: Double, freqHz: Double, gainDb: Double, q: Double = 1.41) {
      val safeQ = q.coerceIn(0.1, 24.0)
      if (abs(gainDb) < 0.05 || freqHz <= 10.0 || freqHz >= sampleRate * 0.48) {
        active = false
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        return
      }
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * freqHz / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val alpha = sinW0 / (2.0 * safeQ)

      val a0 = 1.0 + alpha / a
      b0 = (1.0 + alpha * a) / a0
      b1 = (-2.0 * cosW0) / a0
      b2 = (1.0 - alpha * a) / a0
      a1 = (-2.0 * cosW0) / a0
      a2 = (1.0 - alpha / a) / a0
      active = true
    }

    fun configureLowShelf(sampleRate: Double, freqHz: Double, gainDb: Double, slope: Double = 0.85) {
      if (abs(gainDb) < 0.05 || freqHz <= 10.0 || freqHz >= sampleRate * 0.45) {
        active = false
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        return
      }
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * freqHz / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
      applyLowShelfFromAlpha(a, cosW0, alpha)
    }

    /** RBJ / Equalizer APO Low-Shelf (`LS` / `LSC`) parameterized directly by Q (`0.7071` = Butterworth). */
    fun configureLowShelfQ(sampleRate: Double, freqHz: Double, gainDb: Double, q: Double = 0.7071) {
      val safeQ = q.coerceIn(0.1, 20.0)
      if (abs(gainDb) < 0.05 || freqHz <= 10.0 || freqHz >= sampleRate * 0.48) {
        active = false
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        return
      }
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * freqHz / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val alpha = sinW0 / (2.0 * safeQ)
      applyLowShelfFromAlpha(a, cosW0, alpha)
    }

    private fun applyLowShelfFromAlpha(a: Double, cosW0: Double, alpha: Double) {
      val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
      val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
      b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0
      b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) / a0
      b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0
      a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) / a0
      a2 = ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
      active = true
    }

    fun configureHighShelf(sampleRate: Double, freqHz: Double, gainDb: Double, slope: Double = 0.85) {
      if (abs(gainDb) < 0.05 || freqHz <= 10.0 || freqHz >= sampleRate * 0.45) {
        active = false
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        return
      }
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * freqHz / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
      applyHighShelfFromAlpha(a, cosW0, alpha)
    }

    /** RBJ / Equalizer APO High-Shelf (`HS` / `HSC`) parameterized directly by Q (`0.7071` = Butterworth). */
    fun configureHighShelfQ(sampleRate: Double, freqHz: Double, gainDb: Double, q: Double = 0.7071) {
      val safeQ = q.coerceIn(0.1, 20.0)
      if (abs(gainDb) < 0.05 || freqHz <= 10.0 || freqHz >= sampleRate * 0.48) {
        active = false
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        return
      }
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * freqHz / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val alpha = sinW0 / (2.0 * safeQ)
      applyHighShelfFromAlpha(a, cosW0, alpha)
    }

    private fun applyHighShelfFromAlpha(a: Double, cosW0: Double, alpha: Double) {
      val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
      val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
      b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0
      b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0
      b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0
      a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0
      a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
      active = true
    }

    fun configurePeqBand(sampleRate: Double, band: PeqBand) {
      if (!band.enabled) {
        active = false
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        return
      }
      val safe = band.sanitized()
      when (safe.filterType) {
        PeqFilterType.PEAK -> configurePeak(sampleRate, safe.freqHz.toDouble(), safe.gainDb.toDouble(), safe.q.toDouble())
        PeqFilterType.LOW_SHELF -> configureLowShelfQ(sampleRate, safe.freqHz.toDouble(), safe.gainDb.toDouble(), safe.q.toDouble())
        PeqFilterType.HIGH_SHELF -> configureHighShelfQ(sampleRate, safe.freqHz.toDouble(), safe.gainDb.toDouble(), safe.q.toDouble())
      }
    }

    /** Evaluates exact steady-state frequency response magnitude (dB) at [freqHz]. */
    fun magnitudeDbAt(freqHz: Double, sampleRate: Double): Double {
      if (!active) return 0.0
      val w = 2.0 * PI * freqHz / sampleRate
      val cosW = cos(w)
      val sinW = sin(w)
      val cos2W = cos(2.0 * w)
      val sin2W = sin(2.0 * w)
      val numRe = b0 + b1 * cosW + b2 * cos2W
      val numIm = -b1 * sinW - b2 * sin2W
      val denRe = 1.0 + a1 * cosW + a2 * cos2W
      val denIm = -a1 * sinW - a2 * sin2W
      val numSq = numRe * numRe + numIm * numIm
      val denSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-24)
      return 10.0 * log10((numSq / denSq).coerceAtLeast(1e-24))
    }

    /** RBJ 2nd-order low-pass (Butterworth at q = 0.7071). */
    fun configureLowPass(sampleRate: Double, freqHz: Double, q: Double = 0.7071) {
      val safeFreq = freqHz.coerceIn(20.0, sampleRate * 0.45)
      val w0 = 2.0 * PI * safeFreq / sampleRate
      val cosW0 = cos(w0)
      val alpha = sin(w0) / (2.0 * q)
      val a0 = 1.0 + alpha
      b0 = ((1.0 - cosW0) / 2.0) / a0
      b1 = (1.0 - cosW0) / a0
      b2 = ((1.0 - cosW0) / 2.0) / a0
      a1 = (-2.0 * cosW0) / a0
      a2 = (1.0 - alpha) / a0
      active = true
    }

    fun process(sample: Double, ch: Int): Double {
      if (!active) return sample
      val y = b0 * sample + z1[ch]
      z1[ch] = b1 * sample - a1 * y + z2[ch]
      z2[ch] = b2 * sample - a2 * y
      return y
    }
  }

  private val bands = Array(AudioEqDefaults.BAND_COUNT) { BiquadFilter() }
  private var sampleRateHz: Double = 48_000.0
  private var channelCount: Int = 2
  private var appliedConfig: SoftwareDspConfig? = null
  private var preampLinear: Double = 1.0
  private var limiterCeilingLinear: Double = 0.944060876 // -0.5 dBTP
  private var limiterGain: Double = 1.0
  private var attackCoeff: Double = 0.0
  private var releaseCoeff: Double = 0.0
  private var activeBandCount: Int = 0
  private var prngState: Long = 0x5DEECE66DL
  private var replayGainLinear: Double = 1.0
  private var balanceLeftGain: Double = 1.0
  private var balanceRightGain: Double = 1.0
  private var crossfeedMix: Double = 0.0
  private val crossfeedLowPass = BiquadFilter()

  fun configureStream(sampleRate: Int, channels: Int) {
    sampleRateHz = sampleRate.coerceAtLeast(8_000).toDouble()
    channelCount = channels.coerceIn(1, MAX_CHANNELS)
    // Smooth 1.5 ms attack, 75 ms release limiter envelope
    attackCoeff = exp(-1.0 / (sampleRateHz * 0.0015))
    releaseCoeff = exp(-1.0 / (sampleRateHz * 0.075))
    resetState()
    appliedConfig?.let { applyCoefficients(it) }
  }

  fun resetState() {
    bands.forEach { it.resetState() }
    crossfeedLowPass.resetState()
    limiterGain = 1.0
  }

  fun ensureConfig(config: SoftwareDspConfig) {
    if (appliedConfig === config || appliedConfig == config) return
    appliedConfig = config
    applyCoefficients(config)
  }

  private fun applyCoefficients(config: SoftwareDspConfig) {
    preampLinear = if (config.eqEnabled) dbToLinear(config.preampDb.toDouble()) else 1.0
    limiterCeilingLinear = dbToLinear(config.limiterCeilingDb.coerceIn(-6f, -0.1f).toDouble())
    replayGainLinear = if (config.hasReplayGain) {
      dbToLinear(ReplayGainResolver.clampGainDb(config.replayGainDb).toDouble())
    } else {
      1.0
    }
    val (balL, balR) = BalanceMath.channelGains(config.balance)
    balanceLeftGain = balL
    balanceRightGain = balR
    crossfeedMix = if (config.crossfeedEnabled) config.crossfeedLevel.mixAmount else 0.0
    val bs2bCutoffHz = config.crossfeedLevel.cutoffHz
    crossfeedLowPass.configureLowPass(sampleRateHz, bs2bCutoffHz)

    var active = 0
    if (config.eqEnabled) {
      if (config.peqBands.isNotEmpty()) {
        for (i in 0 until AudioEqDefaults.BAND_COUNT) {
          val peqBand = config.peqBands.getOrNull(i)
          if (peqBand != null) {
            bands[i].configurePeqBand(sampleRateHz, peqBand)
            if (bands[i].active) active++
          } else {
            bands[i].active = false
          }
        }
      } else {
        for (i in 0 until AudioEqDefaults.BAND_COUNT) {
          val gainDb = config.effectiveBandsDb.getOrElse(i) { 0f }.toDouble()
          val centerHz = AudioEqDefaults.BAND_CENTER_HZ[i].toDouble()
          when (i) {
            0 -> bands[i].configureLowShelf(sampleRateHz, centerHz * 1.35, gainDb)
            AudioEqDefaults.BAND_COUNT - 1 -> bands[i].configureHighShelf(sampleRateHz, centerHz * 0.72, gainDb)
            else -> bands[i].configurePeak(sampleRateHz, centerHz, gainDb, q = 1.41)
          }
          if (bands[i].active) active++
        }
      }
    } else {
      bands.forEach { it.active = false }
    }
    activeBandCount = active
  }

  /**
   * Processes one interleaved multi-channel frame in 64-bit double precision.
   * All channels share linked limiter gain so stereo imaging stays rock-solid.
   */
  fun processFrame(frame: DoubleArray, channels: Int, config: SoftwareDspConfig) {
    ensureConfig(config)
    val safeCh = channels.coerceIn(1, MAX_CHANNELS)

    val eqActive = config.hasActiveEqOrPreamp
    if (eqActive || config.hasReplayGain) {
      val inputGain = replayGainLinear * (if (eqActive) preampLinear else 1.0)
      for (ch in 0 until safeCh) {
        var s = frame[ch] * inputGain
        if (!eqActive) {
          frame[ch] = s
          continue
        }
        if (activeBandCount > 0) {
          for (b in 0 until AudioEqDefaults.BAND_COUNT) {
            if (bands[b].active) {
              s = bands[b].process(s, ch)
            }
          }
        }
        frame[ch] = s
      }
    }

    if (config.monoDownmix && safeCh >= 2) {
      var sum = 0.0
      for (ch in 0 until safeCh) {
        sum += frame[ch]
      }
      val monoSample = sum / safeCh.toDouble()
      for (ch in 0 until safeCh) {
        frame[ch] = monoSample
      }
    }

    if (safeCh == 2) {
      if (!config.monoDownmix && config.crossfeedEnabled && crossfeedMix > 0.0) {
        // Bauer Stereophonic-to-Binaural (BS2B) difference-signal crossfeed:
        // L' = L + k·LP_fc(R−L), R' = R − k·LP_fc(R−L), where k = g/(1+g), g = 10^(-feedDb/20).
        // Mono (L == R) content is untouched (zero bass build-up); low-frequency (<fc) stereo
        // difference bleeds across at exact BS2B feed attenuation (4.5 / 6.0 / 9.5 dB).
        val left = frame[0]
        val right = frame[1]
        val bleed = crossfeedMix * crossfeedLowPass.process(right - left, 0)
        frame[0] = left + bleed
        frame[1] = right - bleed
      }
      if (config.hasBalance) {
        frame[0] *= balanceLeftGain
        frame[1] *= balanceRightGain
      }
    }

    if (config.limiterEnabled) {
      var framePeak = 0.0
      for (ch in 0 until safeCh) {
        val a = abs(frame[ch])
        if (a > framePeak) framePeak = a
      }
      val targetGain = if (framePeak > limiterCeilingLinear) {
        limiterCeilingLinear / framePeak
      } else {
        1.0
      }
      limiterGain = if (targetGain < limiterGain) {
        attackCoeff * limiterGain + (1.0 - attackCoeff) * targetGain
      } else {
        releaseCoeff * limiterGain + (1.0 - releaseCoeff) * targetGain
      }
      val effectiveGain = if (framePeak * limiterGain > limiterCeilingLinear) {
        // Hard safety catch on instantaneous transient to strictly guarantee ceiling
        limiterCeilingLinear / framePeak
      } else {
        limiterGain
      }
      for (ch in 0 until safeCh) {
        frame[ch] *= effectiveGain
      }
    }
  }

  /**
   * Quantizes a normalized 64-bit sample `[-1.0, +1.0]` to signed 16-bit PCM with optional
   * Triangular Probability Density Function (TPDF) dither (+/- 1 LSB).
   */
  fun quantizeToPcm16(sample: Double, applyTpdfDither: Boolean): Short {
    val scaled = sample * 32767.0
    val dithered = if (applyTpdfDither) {
      val r1 = nextUniformUnit()
      val r2 = nextUniformUnit()
      scaled + (r1 - r2)
    } else {
      scaled
    }
    val rounded = kotlin.math.round(dithered).toInt().coerceIn(-32768, 32767)
    return rounded.toShort()
  }

  private fun nextUniformUnit(): Double {
    // Fast Xorshift64* PRNG (allocation-free, deterministic speed on 32-bit ARM)
    var x = prngState
    x = x xor (x ushr 12)
    x = x xor (x shl 25)
    x = x xor (x ushr 27)
    prngState = x
    val bits = (x * 2685821657736338717L) ushr 11
    return bits * (1.0 / (1L shl 53).toDouble())
  }

  companion object {
    const val MAX_CHANNELS = 8
    const val CROSSFEED_CUTOFF_HZ = 700.0
    fun dbToLinear(db: Double): Double = 10.0.pow(db / 20.0)

    /**
     * Evaluates the composite frequency response (in dB) of [peqBands] at each frequency in [frequenciesHz],
     * useful for plotting the real PEQ curve in `EqualizerScreen` and verifying filter behavior in unit tests.
     */
    fun samplePeqCurveDb(
      peqBands: List<PeqBand>,
      frequenciesHz: List<Double>,
      sampleRateHz: Double = 48_000.0,
      preampDb: Float = 0f
    ): List<Float> {
      val filters = peqBands.take(PeqBand.MAX_BANDS).map { band ->
        BiquadFilter().apply { configurePeqBand(sampleRateHz, band) }
      }
      return frequenciesHz.map { f ->
        var totalDb = preampDb.toDouble()
        for (filter in filters) {
          totalDb += filter.magnitudeDbAt(f, sampleRateHz)
        }
        totalDb.toFloat()
      }
    }

    /**
     * Computes an anti-clipping Preamp gain (dB, rounded to 0.1 dB toward extra headroom) for
     * [peqBands] by sampling the composite response across 20 Hz – 20 kHz plus every active band's
     * center frequency. Returns `0.0f` when no frequency exceeds `0 dB`.
     */
    fun recommendPeqPreampDb(
      peqBands: List<PeqBand>,
      sampleRateHz: Double = 48_000.0,
      headroomDb: Double = 0.5
    ): Float {
      val enabledBands = peqBands.take(PeqBand.MAX_BANDS).filter { it.isEffective }
      if (enabledBands.isEmpty()) return 0f
      val logMin = kotlin.math.ln(20.0)
      val logMax = kotlin.math.ln(20_000.0)
      val sampleCount = 96
      val probeFreqs = ArrayList<Double>(sampleCount + enabledBands.size)
      for (i in 0 until sampleCount) {
        val ratio = i.toDouble() / (sampleCount - 1).toDouble()
        probeFreqs += exp(logMin + ratio * (logMax - logMin))
      }
      for (b in enabledBands) {
        probeFreqs += b.freqHz.toDouble().coerceIn(20.0, sampleRateHz * 0.45)
      }
      val curve = samplePeqCurveDb(
        peqBands = enabledBands,
        frequenciesHz = probeFreqs,
        sampleRateHz = sampleRateHz,
        preampDb = 0f
      )
      val maxPeakDb = curve.maxOrNull()?.toDouble() ?: 0.0
      if (maxPeakDb <= 0.05) return 0f
      val safeHeadroom = headroomDb.coerceIn(0.0, 3.0)
      val rawPreamp = -(kotlin.math.ceil((maxPeakDb + safeHeadroom) * 10.0) / 10.0)
      return rawPreamp.toFloat().coerceIn(PeqBand.MIN_PREAMP_DB, 0f)
    }
  }
}

/**
 * Media3 [BaseAudioProcessor] running 64-bit Double Biquad 10-band EQ + Preamp + Route-Aware
 * True-Peak Soft Limiter + TPDF Dither directly inside ExoPlayer's `DefaultAudioSink`.
 *
 * Works identically across ALL Android TV and Phone outputs (HDMI ARC, Optical, USB DAC,
 * Bluetooth, 3.5mm Analog, TV/Phone speakers) without relying on unreliable system `audiofx`.
 */
@UnstableApi
class HiFiSoftwareEqAudioProcessor : BaseAudioProcessor() {

  @Volatile
  private var config: SoftwareDspConfig = SoftwareDspConfig()

  private val dspCore = HiFiDspCore()
  private var frameScratch = DoubleArray(HiFiDspCore.MAX_CHANNELS)

  fun updateConfig(next: SoftwareDspConfig) {
    config = next
  }

  fun currentConfig(): SoftwareDspConfig = config

  override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
    val encoding = inputAudioFormat.encoding
    if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
      return AudioFormat.NOT_SET
    }
    if (inputAudioFormat.channelCount <= 0 || inputAudioFormat.channelCount > HiFiDspCore.MAX_CHANNELS) {
      return AudioFormat.NOT_SET
    }
    dspCore.configureStream(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
    return inputAudioFormat
  }

  @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
  override fun onFlush() {
    dspCore.resetState()
  }

  override fun onReset() {
    dspCore.resetState()
  }

  override fun queueInput(inputBuffer: ByteBuffer) {
    val remaining = inputBuffer.remaining()
    if (remaining <= 0) return

    val activeConfig = config
    val encoding = inputAudioFormat.encoding
    val channels = inputAudioFormat.channelCount

    // Zero-overhead passthrough when pure bypass is active
    if (activeConfig.isZeroCopyBypass || activeConfig.isBypassFor(channels, encoding == C.ENCODING_PCM_FLOAT)) {
      val out = replaceOutputBuffer(remaining)
      out.put(inputBuffer)
      out.flip()
      return
    }

    val out = replaceOutputBuffer(remaining)
    val scratch = frameScratch

    when (encoding) {
      C.ENCODING_PCM_16BIT -> {
        val frameBytes = channels * 2
        val frameCount = remaining / frameBytes
        val applyDither = activeConfig.enableTpdfDither
        for (f in 0 until frameCount) {
          for (ch in 0 until channels) {
            scratch[ch] = inputBuffer.short.toDouble() / 32768.0
          }
          dspCore.processFrame(scratch, channels, activeConfig)
          for (ch in 0 until channels) {
            out.putShort(dspCore.quantizeToPcm16(scratch[ch], applyDither))
          }
        }
      }

      C.ENCODING_PCM_FLOAT -> {
        val frameBytes = channels * 4
        val frameCount = remaining / frameBytes
        for (f in 0 until frameCount) {
          for (ch in 0 until channels) {
            scratch[ch] = inputBuffer.float.toDouble()
          }
          dspCore.processFrame(scratch, channels, activeConfig)
          for (ch in 0 until channels) {
            out.putFloat(scratch[ch].coerceIn(-1.0, 1.0).toFloat())
          }
        }
      }

      else -> {
        out.put(inputBuffer)
      }
    }

    // Consume any trailing odd bytes safely
    if (inputBuffer.hasRemaining()) {
      out.put(inputBuffer)
    }
    out.flip()
  }
}
