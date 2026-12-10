package com.cloudpulse.music.audio

/**
 * Pure-Kotlin configuration & curve math for Audio Pro settings
 * (ExoPlayer Skip Silence + smooth 0–5s Crossfade / Gapless transition).
 */
data class AudioProSettings(
  val skipSilenceEnabled: Boolean = false,
  val crossfadeSeconds: Int = 0
) {
  val crossfadeMs: Long
    get() = AudioProHelper.clampCrossfadeSeconds(crossfadeSeconds) * 1_000L

  val isCrossfadeEnabled: Boolean
    get() = crossfadeSeconds > 0
}

object AudioProHelper {
  const val MIN_CROSSFADE_SECONDS = 0
  const val MAX_CROSSFADE_SECONDS = 5
  val CROSSFADE_OPTIONS: List<Int> = listOf(0, 1, 2, 3, 4, 5)

  fun clampCrossfadeSeconds(seconds: Int): Int =
    seconds.coerceIn(MIN_CROSSFADE_SECONDS, MAX_CROSSFADE_SECONDS)

  /**
   * Computes outgoing volume multiplier `[0.05..1.0]` during the final [crossfadeMs] of a track.
   */
  fun computeOutgoingFadeGain(remainingMs: Long, crossfadeMs: Long): Float {
    if (crossfadeMs <= 0L || remainingMs >= crossfadeMs) return 1f
    if (remainingMs <= 0L) return 0.05f
    val fraction = (remainingMs.toFloat() / crossfadeMs.toFloat()).coerceIn(0f, 1f)
    return (0.05f + 0.95f * fraction * fraction).coerceIn(0.05f, 1f)
  }

  /**
   * Computes incoming volume multiplier `[0.15..1.0]` during the first [crossfadeMs] of a new track.
   */
  fun computeIncomingFadeGain(elapsedMs: Long, crossfadeMs: Long): Float {
    if (crossfadeMs <= 0L || elapsedMs >= crossfadeMs) return 1f
    if (elapsedMs <= 0L) return 0.15f
    val fraction = (elapsedMs.toFloat() / crossfadeMs.toFloat()).coerceIn(0f, 1f)
    return (0.15f + 0.85f * fraction).coerceIn(0.15f, 1f)
  }

  fun formatCrossfadeLabel(seconds: Int): String {
    val clamped = clampCrossfadeSeconds(seconds)
    return if (clamped == 0) "Gapless (0s)" else "Crossfade ${clamped}s"
  }
}
