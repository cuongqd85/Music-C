package com.cloudpulse.music.playback

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-Kotlin utilities for playback speed snapping (`0.50x`..`2.00x`, step `0.05x`)
 * and clean display formatting.
 */
object PlaybackSpeedHelper {
  const val MIN_SPEED: Float = 0.50f
  const val MAX_SPEED: Float = 2.00f
  const val DEFAULT_SPEED: Float = 1.00f
  const val STEP: Float = 0.05f

  val PRESETS: List<Float> = listOf(0.50f, 0.75f, 1.00f, 1.25f, 1.50f, 1.75f, 2.00f)

  /**
   * Clamps [rawSpeed] into [MIN_SPEED]..[MAX_SPEED] and snaps to the nearest `0.05x` increment
   * using integer hundredths math to avoid floating-point drift (e.g., `1.1500001f`).
   */
  fun snapToStep(rawSpeed: Float): Float {
    if (rawSpeed.isNaN() || rawSpeed.isInfinite()) return DEFAULT_SPEED
    val clamped = rawSpeed.coerceIn(MIN_SPEED, MAX_SPEED)
    val stepsCount = (clamped / STEP).roundToInt()
    val hundredths = (stepsCount * 5).coerceIn(50, 200)
    return hundredths / 100f
  }

  /**
   * Steps [currentSpeed] by [deltaSteps] * `0.05x` (e.g., `-1` for `-0.05x`, `+1` for `+0.05x`).
   */
  fun stepBy(currentSpeed: Float, deltaSteps: Int): Float {
    val currentHundredths = (snapToStep(currentSpeed) * 100f).roundToInt()
    val nextHundredths = (currentHundredths + deltaSteps * 5).coerceIn(50, 200)
    return nextHundredths / 100f
  }

  /**
   * Formats speed cleanly for chips and headers: `1.0x`, `1.25x`, `0.5x`, `1.05x`.
   */
  fun formatSpeed(speed: Float): String {
    val snapped = snapToStep(speed)
    val hundredths = (snapped * 100f).roundToInt()
    return if (hundredths % 10 == 0) {
      String.format(Locale.US, "%.1fx", snapped)
    } else {
      String.format(Locale.US, "%.2fx", snapped)
    }
  }
}
