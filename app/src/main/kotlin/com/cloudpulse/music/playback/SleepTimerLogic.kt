package com.cloudpulse.music.playback

import java.util.Locale

enum class SleepTimerMode {
  OFF,
  COUNTDOWN,
  END_OF_TRACK
}

data class SleepTimerState(
  val mode: SleepTimerMode = SleepTimerMode.OFF,
  val remainingMs: Long = 0L,
  val isFadingOut: Boolean = false
) {
  val isActive: Boolean
    get() = mode != SleepTimerMode.OFF
}

/**
 * Pure-Kotlin helper logic for Sleep Timer calculations, countdown formatting,
 * and smooth 3-second volume fade-out curves.
 */
object SleepTimerLogic {
  const val FADE_OUT_DURATION_MS: Long = 3_000L
  const val FADE_OUT_STEPS: Int = 15
  val PRESET_MINUTES: List<Int> = listOf(15, 30, 45, 60)

  fun minutesToMs(minutes: Int): Long = minutes.coerceAtLeast(1) * 60_000L

  fun calculateRemainingMs(targetEndTimeMs: Long, nowMs: Long): Long =
    (targetEndTimeMs - nowMs).coerceAtLeast(0L)

  /**
   * Generates [steps] progressively decreasing volume levels from [initialVolume] down to `0f`
   * using a gentle ease-out curve for an unobtrusive 3-second fade-out.
   */
  fun computeFadeOutVolumes(
    initialVolume: Float,
    steps: Int = FADE_OUT_STEPS
  ): List<Float> {
    val safeStart = initialVolume.coerceIn(0f, 1f)
    val safeSteps = steps.coerceAtLeast(1)
    return (1..safeSteps).map { step ->
      val progress = step.toFloat() / safeSteps.toFloat()
      val remainingFraction = (1f - progress).coerceIn(0f, 1f)
      // Quadratic ease-out feels more natural to human hearing than a linear drop
      val curved = remainingFraction * remainingFraction
      (safeStart * curved).coerceIn(0f, 1f)
    }
  }

  /**
   * Formats remaining countdown time as `MM:SS` or `H:MM:SS` (rounding up partial seconds
   * so `00:01` stays visible until expiry).
   */
  fun formatCountdown(remainingMs: Long): String {
    if (remainingMs <= 0L) return "00:00"
    val totalSeconds = (remainingMs + 999L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
      String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
      String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
  }

  fun formatChipLabel(state: SleepTimerState): String = when (state.mode) {
    SleepTimerMode.OFF -> "Hẹn giờ"
    SleepTimerMode.COUNTDOWN -> if (state.isFadingOut) "Đang tắt..." else formatCountdown(state.remainingMs)
    SleepTimerMode.END_OF_TRACK -> if (state.isFadingOut) "Đang tắt..." else "Hết bài"
  }
}
