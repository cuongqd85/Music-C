package com.cloudpulse.music.playback

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.cloudpulse.music.cloud.GoogleDriveStreamHelper
import com.cloudpulse.music.data.artwork.ArtworkExtractor
import com.cloudpulse.music.data.local.TrackDao
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.preferences.PlaybackPreferences
import com.cloudpulse.music.domain.lyrics.LyricsMatcher
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

private data class EnrichedTrackOverride(
  val title: String? = null,
  val artist: String? = null,
  val artworkUrl: String? = null,
  val mimeType: String? = null,
  val bitrateKbps: Int? = null,
  val sampleRateHz: Int? = null
)

/**
 * Singleton controller bridging Compose UI with Media3 [MusicPlaybackService].
 * Buffers actions until MediaController connects, tracks playback progress smoothly,
 * extracts embedded ID3 artwork/tags & fetches online album covers, persists resume position
 * & preferred playback speed, and manages the Sleep Timer with fade-out.
 */
class PlaybackController(
  private val appContext: Context,
  private val trackDao: TrackDao,
  private val playbackPreferences: PlaybackPreferences,
  private val okHttpClient: OkHttpClient
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private val _uiState = MutableStateFlow(PlaybackUiState())
  val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

  private val _positionMs = MutableStateFlow(0L)
  val positionMsFlow: StateFlow<Long> = _positionMs.asStateFlow()

  private val _bufferedPositionMs = MutableStateFlow(0L)
  val bufferedPositionMsFlow: StateFlow<Long> = _bufferedPositionMs.asStateFlow()

  val currentPositionMsSnapshot: Long
    get() = _positionMs.value

  private var lastQueueMediaIds: List<String> = emptyList()
  private var cachedQueueItems: List<QueueTrackItem> = emptyList()

  private var controllerFuture: ListenableFuture<MediaController>? = null
  private var mediaController: MediaController? = null
  private val pendingActions = mutableListOf<(MediaController) -> Unit>()
  private var progressTickerJob: Job? = null

  private var preferredSpeed: Float = PlaybackSpeedHelper.DEFAULT_SPEED
  private var sleepTimerJob: Job? = null
  private var fadeOutJob: Job? = null
  private var volumeBeforeFade: Float? = null

  private val enrichedOverrides = ConcurrentHashMap<String, EnrichedTrackOverride>()
  private var onlineArtworkLookupJob: Job? = null

  init {
    scope.launch {
      val savedSpeed = runCatching { playbackPreferences.playbackSpeedFlow.first() }
        .getOrDefault(PlaybackSpeedHelper.DEFAULT_SPEED)
      preferredSpeed = PlaybackSpeedHelper.snapToStep(savedSpeed)
      _uiState.update { it.copy(playbackSpeed = preferredSpeed) }
      mediaController?.setPlaybackSpeed(preferredSpeed)
    }
  }

  private val playerListener = object : Player.Listener {
    override fun onEvents(player: Player, events: Player.Events) {
      syncStateFromPlayer(player)
    }

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
      val player = mediaController ?: return
      val trackId = player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
      val currentQueueItem = _uiState.value.currentTrack?.takeIf { it.trackId == trackId }

      val embeddedBytes = mediaMetadata.artworkData
      val embeddedTitle = mediaMetadata.title?.toString()?.trim()?.takeIf { it.isNotBlank() }
      val embeddedArtist = mediaMetadata.artist?.toString()?.trim()?.takeIf { it.isNotBlank() }

      if (embeddedBytes == null && embeddedTitle == null && embeddedArtist == null) return

      scope.launch(Dispatchers.IO) {
        val savedArtUri = if (embeddedBytes != null) {
          ArtworkExtractor.saveEmbeddedArtwork(appContext, trackId, embeddedBytes)
        } else {
          null
        }

        val dbTrack = trackDao.getById(trackId)
        val isCueTrack = dbTrack?.isCueTrack == true || currentQueueItem?.isCueTrack == true
        val existingTitle = dbTrack?.title ?: currentQueueItem?.title.orEmpty()
        val existingArtist = dbTrack?.artist ?: currentQueueItem?.artist.orEmpty()

        // For CUE virtual tracks, never overwrite per-track CUE title/artist with full-disc container tags
        val upgradedTitle = if (
          !isCueTrack &&
          LyricsMatcher.isGenericTrackTitle(existingTitle) &&
          !embeddedTitle.isNullOrBlank() &&
          !LyricsMatcher.isGenericTrackTitle(embeddedTitle)
        ) {
          embeddedTitle
        } else {
          null
        }

        val upgradedArtist = if (isCueTrack) {
          null
        } else if (upgradedTitle != null && !embeddedArtist.isNullOrBlank()) {
          embeddedArtist
        } else if (
          !embeddedArtist.isNullOrBlank() &&
          existingArtist.lowercase() in setOf(
            "unknown artist", "nghệ sĩ chưa rõ", "google drive (chia sẻ)", "nguồn trực tuyến"
          )
        ) {
          embeddedArtist
        } else {
          null
        }

        if (!savedArtUri.isNullOrBlank()) {
          trackDao.updateArtworkUrl(trackId, savedArtUri)
        }
        if (upgradedTitle != null || upgradedArtist != null) {
          trackDao.updateTitleAndArtist(
            trackId = trackId,
            title = upgradedTitle ?: existingTitle,
            artist = upgradedArtist ?: existingArtist
          )
        }

        if (savedArtUri != null || upgradedTitle != null || upgradedArtist != null) {
          applyTrackMetadataOverride(
            trackId = trackId,
            title = upgradedTitle,
            artist = upgradedArtist,
            artworkUrl = savedArtUri
          )
        }
      }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
      if (
        _uiState.value.sleepTimer.mode == SleepTimerMode.END_OF_TRACK &&
        reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
      ) {
        completeEndOfTrackSleepImmediately()
      }

      val trackId = mediaItem?.mediaId ?: return
      if (trackId.isNotBlank()) {
        scope.launch(Dispatchers.IO) {
          trackDao.incrementPlayCount(trackId, System.currentTimeMillis())
        }
        scheduleOnlineArtworkFallback(trackId)
      }
      mediaController?.let { syncStateFromPlayer(it) }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
      if (
        playbackState == Player.STATE_ENDED &&
        _uiState.value.sleepTimer.mode == SleepTimerMode.END_OF_TRACK
      ) {
        completeEndOfTrackSleepImmediately()
      }
      mediaController?.let { syncStateFromPlayer(it) }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
      if (isPlaying) {
        startProgressTicker()
      } else {
        stopProgressTicker()
        persistCurrentPosition()
      }
      mediaController?.let { syncStateFromPlayer(it) }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
      mediaController?.let { syncStateFromPlayer(it) }
    }

    override fun onTracksChanged(tracks: Tracks) {
      val player = mediaController ?: return
      val trackId = player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
      val audioGroup = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        ?: tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
        ?: return
      if (audioGroup.length <= 0) return
      val format = audioGroup.getTrackFormat(0)
      val detectedMime = format.sampleMimeType?.takeIf { it.isNotBlank() }
      val detectedBitrateKbps = format.bitrate.takeIf { it > 0 }?.div(1000)
      val detectedSampleRate = format.sampleRate.takeIf { it > 0 }
      if (detectedMime == null && detectedBitrateKbps == null && detectedSampleRate == null) return

      val prev = enrichedOverrides[trackId]
      enrichedOverrides[trackId] = EnrichedTrackOverride(
        title = prev?.title,
        artist = prev?.artist,
        artworkUrl = prev?.artworkUrl,
        mimeType = detectedMime ?: prev?.mimeType,
        bitrateKbps = detectedBitrateKbps ?: prev?.bitrateKbps,
        sampleRateHz = detectedSampleRate ?: prev?.sampleRateHz
      )
      syncStateFromPlayer(player)
      scope.launch(Dispatchers.IO) {
        trackDao.updateAudioTechInfo(
          trackId = trackId,
          mimeType = detectedMime,
          bitrateKbps = detectedBitrateKbps,
          sampleRateHz = detectedSampleRate
        )
      }
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
      mediaController?.let { syncStateFromPlayer(it) }
    }

    override fun onPlayerError(error: PlaybackException) {
      val detailedMessage = extractReadablePlayerError(error)
      _uiState.update {
        it.copy(
          isPlaying = false,
          isBuffering = false,
          errorMessage = detailedMessage
        )
      }
    }

    private fun extractReadablePlayerError(error: PlaybackException): String {
      var cursor: Throwable? = error.cause
      var depth = 0
      var bestDetail: String? = null
      while (cursor != null && depth < 6) {
        val msg = cursor.localizedMessage?.trim().orEmpty()
        if (
          msg.isNotBlank() &&
          !msg.equals("Source error", ignoreCase = true) &&
          !msg.equals("Unexpected runtime error", ignoreCase = true)
        ) {
          bestDetail = msg
          if (msg.any { it.code > 127 }) break // Prefer our clear Vietnamese messages immediately
        }
        cursor = cursor.cause
        depth++
      }
      return GoogleDriveStreamHelper.translatePlaybackError(
        rawMessage = bestDetail ?: error.localizedMessage,
        errorCodeName = error.errorCodeName
      )
    }
  }

  /**
   * Immediately reflects updated track title, artist, or artwork URL in the active
   * MiniPlayer / FullPlayer state without interrupting audio playback.
   */
  fun applyTrackMetadataOverride(
    trackId: String,
    title: String? = null,
    artist: String? = null,
    artworkUrl: String? = null
  ) {
    if (trackId.isBlank()) return
    val prev = enrichedOverrides[trackId]
    enrichedOverrides[trackId] = EnrichedTrackOverride(
      title = title?.takeIf { it.isNotBlank() } ?: prev?.title,
      artist = artist?.takeIf { it.isNotBlank() } ?: prev?.artist,
      artworkUrl = artworkUrl?.takeIf { it.isNotBlank() } ?: prev?.artworkUrl,
      mimeType = prev?.mimeType,
      bitrateKbps = prev?.bitrateKbps,
      sampleRateHz = prev?.sampleRateHz
    )
    scope.launch(Dispatchers.Main.immediate) {
      mediaController?.let { syncStateFromPlayer(it) } ?: run {
        _uiState.update { state ->
          state.copy(
            currentTrack = state.currentTrack?.let(::applyOverride),
            queue = state.queue.map(::applyOverride)
          )
        }
      }
    }
  }

  private fun scheduleOnlineArtworkFallback(trackId: String) {
    onlineArtworkLookupJob?.cancel()
    onlineArtworkLookupJob = scope.launch(Dispatchers.IO) {
      // Give ExoPlayer a moment to deliver embedded ID3/Vorbis artwork first
      delay(1_200L)
      val dbTrack = trackDao.getById(trackId) ?: return@launch
      val currentArt = enrichedOverrides[trackId]?.artworkUrl ?: dbTrack.artworkUrl
      if (!currentArt.isNullOrBlank()) return@launch

      val effectiveTitle = enrichedOverrides[trackId]?.title ?: dbTrack.title
      val effectiveArtist = enrichedOverrides[trackId]?.artist ?: dbTrack.artist
      val onlineArt = ArtworkExtractor.fetchOnlineArtworkUrl(
        okHttpClient = okHttpClient,
        title = effectiveTitle,
        artist = effectiveArtist,
        durationMs = dbTrack.durationMs
      ) ?: return@launch

      trackDao.updateArtworkUrl(trackId, onlineArt)
      applyTrackMetadataOverride(trackId = trackId, artworkUrl = onlineArt)
    }
  }

  fun connect() {
    if (controllerFuture != null) return
    val sessionToken = SessionToken(
      appContext,
      ComponentName(appContext, MusicPlaybackService::class.java)
    )
    val future = MediaController.Builder(appContext, sessionToken).buildAsync()
    controllerFuture = future
    future.addListener(
      {
        runCatching { future.get() }.onSuccess { controller ->
          mediaController = controller
          controller.addListener(playerListener)
          if (kotlin.math.abs(controller.playbackParameters.speed - preferredSpeed) > 0.005f) {
            controller.setPlaybackSpeed(preferredSpeed)
          }
          syncStateFromPlayer(controller)
          if (controller.isPlaying) startProgressTicker()

          val queued = pendingActions.toList()
          pendingActions.clear()
          queued.forEach { action -> action(controller) }
        }.onFailure { throwable ->
          _uiState.update {
            it.copy(errorMessage = throwable.localizedMessage ?: "Không kết nối được dịch vụ phát nhạc")
          }
        }
      },
      ContextCompat.getMainExecutor(appContext)
    )
  }

  private fun withController(action: (MediaController) -> Unit) {
    connect()
    val controller = mediaController
    if (controller != null) {
      action(controller)
    } else {
      pendingActions.add(action)
    }
  }

  fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0) {
    if (tracks.isEmpty()) return
    val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
    val resumeMs = tracks[safeIndex].lastPositionMs.takeIf { it > 3_000L } ?: 0L
    playTracksAtPosition(tracks, safeIndex, resumeMs)
  }

  fun playTracksAtPosition(
    tracks: List<TrackEntity>,
    startIndex: Int = 0,
    startPositionMs: Long = 0L
  ) {
    if (tracks.isEmpty()) return
    val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
    val items = tracks.map(MediaItemMapper::toMediaItem)
    val safePosMs = startPositionMs.coerceAtLeast(0L)

    withController { controller ->
      _uiState.update { it.copy(errorMessage = null) }
      controller.setPlaybackSpeed(preferredSpeed)
      controller.setMediaItems(items, safeIndex, safePosMs)
      controller.prepare()
      controller.play()
      scheduleOnlineArtworkFallback(tracks[safeIndex].id)
    }
  }

  fun pauseIfPlaying() {
    withController { controller ->
      if (controller.isPlaying) {
        controller.pause()
      }
    }
  }

  fun playNext(track: TrackEntity) {
    val item = MediaItemMapper.toMediaItem(track)
    withController { controller ->
      if (controller.mediaItemCount == 0) {
        controller.setPlaybackSpeed(preferredSpeed)
        controller.setMediaItem(item)
        controller.prepare()
        controller.play()
        scheduleOnlineArtworkFallback(track.id)
      } else {
        val insertIndex = QueueManagerHelper.playNextInsertIndex(
          size = controller.mediaItemCount,
          currentIndex = controller.currentMediaItemIndex
        )
        controller.addMediaItem(insertIndex, item)
        syncStateFromPlayer(controller)
      }
    }
  }

  fun addToQueue(track: TrackEntity) {
    val item = MediaItemMapper.toMediaItem(track)
    withController { controller ->
      controller.addMediaItem(item)
      if (controller.mediaItemCount == 1) {
        controller.prepare()
      }
      syncStateFromPlayer(controller)
    }
  }

  fun skipToQueueIndex(index: Int) {
    withController { controller ->
      if (index in 0 until controller.mediaItemCount) {
        controller.seekToDefaultPosition(index)
        controller.prepare()
        controller.play()
      }
    }
  }

  fun moveQueueItem(fromIndex: Int, toIndex: Int) {
    withController { controller ->
      if (QueueManagerHelper.isValidMove(controller.mediaItemCount, fromIndex, toIndex)) {
        controller.moveMediaItem(fromIndex, toIndex)
        syncStateFromPlayer(controller)
      }
    }
  }

  fun removeQueueItem(index: Int) {
    withController { controller ->
      if (index in 0 until controller.mediaItemCount) {
        controller.removeMediaItem(index)
        syncStateFromPlayer(controller)
      }
    }
  }

  /**
   * "Xóa hàng đợi": removes every queued item except the one currently playing.
   */
  fun clearQueue() {
    withController { controller ->
      val count = controller.mediaItemCount
      if (count == 0) return@withController
      val current = QueueManagerHelper.normalizeCurrentIndex(count, controller.currentMediaItemIndex)
      if (current < count - 1) controller.removeMediaItems(current + 1, count)
      if (current > 0) controller.removeMediaItems(0, current)
      syncStateFromPlayer(controller)
    }
  }

  /**
   * Pushes edited metadata (title / artist / album / artwork) into every matching queue item so
   * the Player, media Notification, lock screen, Android Auto and Home Widget refresh instantly
   * without interrupting playback (same playback URI -> ExoPlayer updates in place).
   */
  fun updateTrackMetadataInQueue(track: TrackEntity) {
    enrichedOverrides.remove(track.id)
    val controller = mediaController ?: return
    val replacement = MediaItemMapper.toMediaItem(track)
    for (idx in 0 until controller.mediaItemCount) {
      if (controller.getMediaItemAt(idx).mediaId == track.id) {
        controller.replaceMediaItem(idx, replacement)
      }
    }
    applyTrackMetadataOverride(
      trackId = track.id,
      title = track.title,
      artist = track.artist,
      artworkUrl = track.artworkUrl
    )
  }

  /**
   * Removes any deleted tracks from the live playback queue so deleted albums/sources
   * never linger in the player bar.
   */
  fun removeTracksFromQueue(trackIds: Set<String>) {
    if (trackIds.isEmpty()) return
    val controller = mediaController ?: return
    for (idx in (controller.mediaItemCount - 1) downTo 0) {
      val mediaId = controller.getMediaItemAt(idx).mediaId
      if (mediaId in trackIds) {
        controller.removeMediaItem(idx)
      }
    }
    syncStateFromPlayer(controller)
  }

  fun togglePlayPause() {
    withController { controller ->
      if (controller.isPlaying) {
        controller.pause()
      } else {
        restoreVolumeIfFaded()
        if (controller.playbackState == Player.STATE_ENDED) {
          controller.seekTo(0L)
        }
        controller.prepare()
        controller.play()
      }
    }
  }

  fun skipToNext() {
    withController { controller ->
      if (controller.hasNextMediaItem()) {
        controller.seekToNextMediaItem()
        controller.play()
      }
    }
  }

  fun skipToPrevious() {
    withController { controller ->
      if (controller.currentPosition > 3_000L) {
        controller.seekTo(0L)
      } else if (controller.hasPreviousMediaItem()) {
        controller.seekToPreviousMediaItem()
        controller.play()
      } else {
        controller.seekTo(0L)
      }
    }
  }

  fun seekTo(positionMs: Long) {
    withController { controller ->
      val duration = controller.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
      val target = positionMs.coerceIn(0L, duration)
      controller.seekTo(target)
      _positionMs.value = target
      _uiState.update { it.copy(currentPositionMs = target) }
    }
  }

  fun seekBy(deltaMs: Long) {
    withController { controller ->
      val target = (controller.currentPosition + deltaMs).coerceAtLeast(0L)
      seekTo(target)
    }
  }

  fun cycleRepeatMode() {
    withController { controller ->
      val current = MediaItemMapper.toDomainRepeatMode(controller.repeatMode)
      val next = MediaItemMapper.nextRepeatMode(current)
      controller.repeatMode = MediaItemMapper.toPlayerRepeatMode(next)
      syncStateFromPlayer(controller)
    }
  }

  fun toggleShuffle() {
    withController { controller ->
      controller.shuffleModeEnabled = !controller.shuffleModeEnabled
      syncStateFromPlayer(controller)
    }
  }

  fun setPlaybackSpeed(speed: Float) {
    val snapped = PlaybackSpeedHelper.snapToStep(speed)
    preferredSpeed = snapped
    _uiState.update { it.copy(playbackSpeed = snapped) }
    scope.launch(Dispatchers.IO) {
      runCatching { playbackPreferences.savePlaybackSpeed(snapped) }
    }
    withController { controller ->
      controller.setPlaybackSpeed(snapped)
      syncStateFromPlayer(controller)
    }
  }

  fun startSleepTimerMinutes(minutes: Int) {
    val safeMinutes = minutes.coerceIn(1, 720)
    cancelSleepTimer()

    val durationMs = SleepTimerLogic.minutesToMs(safeMinutes)
    val targetEndMs = SystemClock.elapsedRealtime() + durationMs

    _uiState.update {
      it.copy(
        sleepTimer = SleepTimerState(
          mode = SleepTimerMode.COUNTDOWN,
          remainingMs = durationMs,
          isFadingOut = false
        )
      )
    }

    sleepTimerJob = scope.launch {
      while (isActive) {
        val remaining = SleepTimerLogic.calculateRemainingMs(targetEndMs, SystemClock.elapsedRealtime())
        if (remaining <= 0L) {
          triggerFadeOutAndPause(SleepTimerLogic.FADE_OUT_DURATION_MS)
          break
        }
        _uiState.update { state ->
          if (state.sleepTimer.mode == SleepTimerMode.COUNTDOWN && !state.sleepTimer.isFadingOut) {
            state.copy(sleepTimer = state.sleepTimer.copy(remainingMs = remaining))
          } else {
            state
          }
        }
        delay(500L)
      }
    }
  }

  fun startSleepTimerEndOfTrack() {
    cancelSleepTimer()
    val player = mediaController
    val remaining = if (player != null && player.duration > 0L) {
      (player.duration - player.currentPosition).coerceAtLeast(0L)
    } else {
      0L
    }
    _uiState.update {
      it.copy(
        sleepTimer = SleepTimerState(
          mode = SleepTimerMode.END_OF_TRACK,
          remainingMs = remaining,
          isFadingOut = false
        )
      )
    }
  }

  fun cancelSleepTimer() {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    fadeOutJob?.cancel()
    fadeOutJob = null
    restoreVolumeIfFaded()
    _uiState.update { it.copy(sleepTimer = SleepTimerState()) }
  }

  fun clearError() {
    _uiState.update { it.copy(errorMessage = null) }
  }

  private fun triggerFadeOutAndPause(fadeDurationMs: Long) {
    if (fadeOutJob?.isActive == true) return
    val controller = mediaController
    if (controller == null || !controller.isPlaying) {
      cancelSleepTimer()
      return
    }

    val originalVolume = controller.volume.coerceIn(0f, 1f)
    volumeBeforeFade = originalVolume
    _uiState.update {
      it.copy(sleepTimer = it.sleepTimer.copy(remainingMs = 0L, isFadingOut = true))
    }

    fadeOutJob = scope.launch {
      try {
        val curve = SleepTimerLogic.computeFadeOutVolumes(originalVolume)
        val stepDelayMs = (fadeDurationMs / curve.size.coerceAtLeast(1)).coerceAtLeast(40L)
        for (level in curve) {
          if (!isActive || !controller.isPlaying) break
          controller.volume = level
          delay(stepDelayMs)
        }
        if (controller.isPlaying) {
          controller.pause()
        }
      } finally {
        restoreVolumeIfFaded()
        sleepTimerJob = null
        fadeOutJob = null
        _uiState.update { it.copy(sleepTimer = SleepTimerState()) }
      }
    }
  }

  private fun completeEndOfTrackSleepImmediately() {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    fadeOutJob?.cancel()
    fadeOutJob = null
    mediaController?.let { controller ->
      if (controller.isPlaying) {
        controller.pause()
      }
    }
    restoreVolumeIfFaded()
    _uiState.update { it.copy(sleepTimer = SleepTimerState()) }
  }

  private fun restoreVolumeIfFaded() {
    val saved = volumeBeforeFade ?: return
    mediaController?.volume = saved.coerceIn(0f, 1f)
    volumeBeforeFade = null
  }

  private fun applyOverride(item: QueueTrackItem): QueueTrackItem {
    val override = enrichedOverrides[item.trackId] ?: return item
    return item.copy(
      title = override.title ?: item.title,
      artist = override.artist ?: item.artist,
      artworkUrl = override.artworkUrl ?: item.artworkUrl,
      mimeType = override.mimeType ?: item.mimeType,
      bitrateKbps = override.bitrateKbps ?: item.bitrateKbps,
      sampleRateHz = override.sampleRateHz ?: item.sampleRateHz
    )
  }

  private fun syncStateFromPlayer(player: Player) {
    val count = player.mediaItemCount
    val currentIds = List(count) { idx -> player.getMediaItemAt(idx).mediaId }
    val queueItems = if (currentIds == lastQueueMediaIds && cachedQueueItems.size == count) {
      cachedQueueItems.map(::applyOverride)
    } else {
      List(count) { index ->
        applyOverride(MediaItemMapper.toQueueTrackItem(player.getMediaItemAt(index)))
      }.also {
        lastQueueMediaIds = currentIds
        cachedQueueItems = it
      }
    }
    val currentIdx = player.currentMediaItemIndex.takeIf { it in queueItems.indices } ?: -1
    val currentTrack = queueItems.getOrNull(currentIdx)
    val duration = player.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L
    val currentPos = player.currentPosition.coerceAtLeast(0L)
    val bufferedPos = player.bufferedPosition.coerceAtLeast(0L)
    _positionMs.value = currentPos
    _bufferedPositionMs.value = bufferedPos

    _uiState.update { prev ->
      prev.copy(
        isConnected = true,
        currentTrack = currentTrack,
        queue = queueItems,
        currentIndex = currentIdx,
        isPlaying = player.isPlaying,
        isBuffering = player.playbackState == Player.STATE_BUFFERING,
        currentPositionMs = currentPos,
        bufferedPositionMs = bufferedPos,
        durationMs = duration.coerceAtLeast(0L),
        repeatMode = MediaItemMapper.toDomainRepeatMode(player.repeatMode),
        shuffleEnabled = player.shuffleModeEnabled,
        playbackSpeed = PlaybackSpeedHelper.snapToStep(player.playbackParameters.speed)
      )
    }
  }

  private fun startProgressTicker() {
    if (progressTickerJob?.isActive == true) return
    progressTickerJob = scope.launch {
      while (isActive) {
        val player = mediaController ?: break
        val currentPos = player.currentPosition.coerceAtLeast(0L)
        val bufferedPos = player.bufferedPosition.coerceAtLeast(0L)
        val duration = player.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
        val currentSleep = _uiState.value.sleepTimer

        // Publish high-frequency position strictly on leaf flows — zero root UI recomposition!
        _positionMs.value = currentPos
        _bufferedPositionMs.value = bufferedPos

        val updatedSleep = if (currentSleep.mode == SleepTimerMode.END_OF_TRACK && !currentSleep.isFadingOut) {
          val remaining = if (duration > 0L) (duration - currentPos).coerceAtLeast(0L) else 0L
          if (duration > 4_000L && remaining in 1L..SleepTimerLogic.FADE_OUT_DURATION_MS) {
            triggerFadeOutAndPause(remaining.coerceAtLeast(500L))
          }
          currentSleep.copy(remainingMs = remaining)
        } else {
          currentSleep
        }

        val prev = _uiState.value
        val durationChanged = duration.coerceAtLeast(0L) != prev.durationMs
        val sleepChanged = !prev.sleepTimer.isFadingOut && updatedSleep != prev.sleepTimer
        if (durationChanged || sleepChanged) {
          _uiState.update { state ->
            state.copy(
              durationMs = duration.coerceAtLeast(0L),
              sleepTimer = if (state.sleepTimer.isFadingOut) state.sleepTimer else updatedSleep
            )
          }
        }
        delay(300L)
      }
    }
  }

  private fun stopProgressTicker() {
    progressTickerJob?.cancel()
    progressTickerJob = null
  }

  private fun persistCurrentPosition() {
    val player = mediaController ?: return
    val trackId = player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
    val pos = player.currentPosition.coerceAtLeast(0L)
    val duration = player.duration.takeIf { it > 0L } ?: 0L
    val savedPos = if (duration > 0L && pos >= duration - 5_000L) 0L else pos
    scope.launch(Dispatchers.IO) {
      trackDao.updatePlaybackProgress(trackId, savedPos, System.currentTimeMillis())
    }
  }
}
