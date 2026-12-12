package com.cloudpulse.music.playback

import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.RepeatMode

data class QueueTrackItem(
  val trackId: String,
  val title: String,
  val artist: String,
  val album: String,
  val artworkUrl: String?,
  val provider: CloudProviderType,
  val durationMs: Long,
  val isOfflineAvailable: Boolean,
  val fileSizeBytes: Long = 0L,
  val mimeType: String? = null,
  val bitrateKbps: Int? = null,
  val sampleRateHz: Int? = null,
  val cueStartMs: Long? = null,
  val cueEndMs: Long? = null,
  val cueTrackNumber: Int = 0
) {
  val isCueTrack: Boolean
    get() = cueStartMs != null || cueTrackNumber > 0
}

data class PlaybackUiState(
  val isConnected: Boolean = false,
  val currentTrack: QueueTrackItem? = null,
  val queue: List<QueueTrackItem> = emptyList(),
  val currentIndex: Int = -1,
  val isPlaying: Boolean = false,
  val isBuffering: Boolean = false,
  val currentPositionMs: Long = 0L,
  val bufferedPositionMs: Long = 0L,
  val durationMs: Long = 0L,
  val repeatMode: RepeatMode = RepeatMode.OFF,
  val shuffleEnabled: Boolean = false,
  val playbackSpeed: Float = 1.0f,
  val sleepTimer: SleepTimerState = SleepTimerState(),
  val errorMessage: String? = null
) {
  val hasActiveTrack: Boolean
    get() = currentTrack != null

  val progressFraction: Float
    get() = if (durationMs > 0L) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

  val bufferedFraction: Float
    get() = if (durationMs > 0L) (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}
