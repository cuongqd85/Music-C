package com.cloudpulse.music.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt

/**
 * Native Android audio DSP engine attached directly to ExoPlayer's `audioSessionId`.
 *
 * - On Android 9+ (API 28+): uses [DynamicsProcessing] with a true 10-band Post-EQ,
 *   Input Preamp Gain, and anti-clipping Soft-Knee Limiter (`-0.5 dB` threshold, `10:1` ratio).
 * - On Android 8.0–8.1 (API 26–27): falls back cleanly to system [Equalizer] + [BassBoost].
 */
class AudioDspEngine {

  private var attachedSessionId: Int = 0
  private var dynamicsProcessing: DynamicsProcessing? = null
  private var legacyEqualizer: Equalizer? = null
  private var legacyBassBoost: BassBoost? = null
  private var lastConfig: EqState = EqState()

  var engineLabel: String = "Sẵn sàng (DynamicsProcessing 10-Band)"
    private set

  var isAttached: Boolean = false
    private set

  @Synchronized
  fun attachToSession(audioSessionId: Int, initialState: EqState): Pair<Boolean, String> {
    lastConfig = initialState
    if (audioSessionId <= 0) {
      return isAttached to engineLabel
    }
    if (attachedSessionId == audioSessionId && isAttached) {
      applyConfigInternal(initialState)
      return isAttached to engineLabel
    }

    releaseEffectsOnly()
    attachedSessionId = audioSessionId

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val dpCreated = createDynamicsProcessing(audioSessionId)
      if (dpCreated) {
        isAttached = true
        engineLabel = "DynamicsProcessing 10-Band + Limiter"
        applyConfigInternal(initialState)
        return isAttached to engineLabel
      }
    }

    // Fallback for API 26-27 or ROMs without DynamicsProcessing
    val legacyCreated = createLegacyEffects(audioSessionId)
    isAttached = legacyCreated
    engineLabel = if (legacyCreated) {
      "Equalizer + BassBoost (Tương thích)"
    } else {
      "Thiết bị không hỗ trợ hiệu ứng âm thanh hệ thống"
    }
    if (legacyCreated) {
      applyConfigInternal(initialState)
    }
    return isAttached to engineLabel
  }

  @Synchronized
  fun applyConfig(state: EqState) {
    lastConfig = state
    if (!isAttached) return
    applyConfigInternal(state)
  }

  @Synchronized
  fun release() {
    releaseEffectsOnly()
    attachedSessionId = 0
    isAttached = false
  }

  @RequiresApi(Build.VERSION_CODES.P)
  private fun createDynamicsProcessing(audioSessionId: Int): Boolean {
    return runCatching {
      val config = DynamicsProcessing.Config.Builder(
        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
        /* channelCount = */ 2,
        /* preEqInUse = */ false,
        /* preEqBandCount = */ 0,
        /* mbcInUse = */ false,
        /* mbcBandCount = */ 0,
        /* postEqInUse = */ true,
        /* postEqBandCount = */ AudioEqDefaults.BAND_COUNT,
        /* limiterInUse = */ true
      ).build()

      dynamicsProcessing = DynamicsProcessing(0, audioSessionId, config)
      true
    }.getOrDefault(false)
  }

  private fun createLegacyEffects(audioSessionId: Int): Boolean {
    return runCatching {
      legacyEqualizer = Equalizer(0, audioSessionId)
      legacyBassBoost = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
      true
    }.getOrDefault(false)
  }

  private fun applyConfigInternal(state: EqState) {
    val effectiveBands = AudioEqDefaults.computeEffectiveBandGains(
      bandsDb = state.bandsDb,
      bassBoostDb = state.bassBoostDb,
      trebleDb = state.trebleDb
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynamicsProcessing != null) {
      applyToDynamicsProcessing(dynamicsProcessing!!, state, effectiveBands)
    } else if (legacyEqualizer != null) {
      applyToLegacyEffects(legacyEqualizer!!, legacyBassBoost, state, effectiveBands)
    }
  }

  @RequiresApi(Build.VERSION_CODES.P)
  private fun applyToDynamicsProcessing(
    dp: DynamicsProcessing,
    state: EqState,
    effectiveBands: List<Float>
  ) {
    runCatching {
      dp.enabled = state.enabled
      if (!state.enabled) return@runCatching

      dp.setInputGainAllChannelsTo(state.preampDb.coerceIn(-12f, 12f))

      val postEq = DynamicsProcessing.Eq(true, true, AudioEqDefaults.BAND_COUNT)
      for (i in 0 until AudioEqDefaults.BAND_COUNT) {
        postEq.setBand(
          i,
          DynamicsProcessing.EqBand(
            /* enabled = */ true,
            /* cutoffFrequency = */ AudioEqDefaults.BAND_CUTOFF_HZ[i],
            /* gain = */ effectiveBands[i]
          )
        )
      }
      dp.setPostEqAllChannelsTo(postEq)

      val limiter = DynamicsProcessing.Limiter(
        /* inUse = */ true,
        /* enabled = */ state.limiterEnabled,
        /* linkGroup = */ 0,
        /* attackTime = */ 2.0f,
        /* releaseTime = */ 60.0f,
        /* ratio = */ 10.0f,
        /* threshold = */ -0.5f,
        /* postGain = */ 0.0f
      )
      dp.setLimiterAllChannelsTo(limiter)
    }
  }

  private fun applyToLegacyEffects(
    eq: Equalizer,
    bassBoost: BassBoost?,
    state: EqState,
    effectiveBands: List<Float>
  ) {
    runCatching {
      eq.enabled = state.enabled
      if (state.enabled) {
        val hwBands = eq.numberOfBands.toInt().coerceAtLeast(1)
        val range = eq.bandLevelRange
        val minMb = range.getOrElse(0) { -1500 }.toInt()
        val maxMb = range.getOrElse(1) { 1500 }.toInt()

        for (hwIdx in 0 until hwBands) {
          val centerHz = eq.getCenterFreq(hwIdx.toShort()) / 1000
          val nearest10Idx = AudioEqDefaults.BAND_CENTER_HZ.indices.minByOrNull { idx ->
            kotlin.math.abs(AudioEqDefaults.BAND_CENTER_HZ[idx] - centerHz)
          } ?: 0
          val totalDb = effectiveBands[nearest10Idx] + state.preampDb * 0.5f
          val millibels = (totalDb * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
          eq.setBandLevel(hwIdx.toShort(), millibels)
        }
      }

      if (bassBoost != null && bassBoost.strengthSupported) {
        bassBoost.enabled = state.enabled && state.bassBoostDb > 0.1f
        val strength = ((state.bassBoostDb / AudioEqDefaults.MAX_BASS_DB) * 1000f)
          .roundToInt()
          .coerceIn(0, 1000)
          .toShort()
        bassBoost.setStrength(strength)
      }
    }
  }

  private fun releaseEffectsOnly() {
    runCatching { dynamicsProcessing?.release() }
    dynamicsProcessing = null
    runCatching { legacyEqualizer?.release() }
    legacyEqualizer = null
    runCatching { legacyBassBoost?.release() }
    legacyBassBoost = null
  }
}
