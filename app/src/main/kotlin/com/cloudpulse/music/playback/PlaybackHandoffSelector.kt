package com.cloudpulse.music.playback

import com.cloudpulse.music.data.local.TrackEntity

/**
 * Result of selecting the most recent listening session across devices (Phone <-> Android TV)
 * for the "Tiếp tục nghe (Handoff)" card.
 */
data class HandoffCandidate(
  val track: TrackEntity,
  val resumePositionMs: Long,
  val lastPlayedAtEpochMs: Long
) {
  val hasResumePosition: Boolean
    get() = resumePositionMs > 0L
}

/**
 * Pure-Kotlin selector that picks the most recently played active track and calculates
 * a clean resume position (ignoring tiny <5s starts or near-end completions).
 */
object PlaybackHandoffSelector {
  const val MIN_RESUME_POSITION_MS: Long = 5_000L
  const val END_COMPLETION_MARGIN_MS: Long = 10_000L

  fun selectMostRecent(tracks: List<TrackEntity>): HandoffCandidate? {
    val best = tracks
      .asSequence()
      .filter { it.deletedAtEpochMs == null && (it.lastPlayedAtEpochMs ?: 0L) > 0L }
      .maxWithOrNull(
        compareBy<TrackEntity> { it.lastPlayedAtEpochMs ?: 0L }
          .thenBy { it.updatedAtEpochMs }
          .thenBy { it.lastPositionMs }
      )
      ?: return null

    val resumeMs = sanitizeResumePosition(
      lastPositionMs = best.lastPositionMs,
      durationMs = best.durationMs
    )
    return HandoffCandidate(
      track = best,
      resumePositionMs = resumeMs,
      lastPlayedAtEpochMs = best.lastPlayedAtEpochMs ?: 0L
    )
  }

  fun sanitizeResumePosition(lastPositionMs: Long, durationMs: Long): Long {
    if (lastPositionMs <= MIN_RESUME_POSITION_MS) return 0L
    if (durationMs > 0L && lastPositionMs >= (durationMs - END_COMPLETION_MARGIN_MS).coerceAtLeast(MIN_RESUME_POSITION_MS)) {
      return 0L
    }
    return lastPositionMs
  }
}
