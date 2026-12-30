package com.cloudpulse.music.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.cloudpulse.music.CloudPulseApplication
import com.cloudpulse.music.MainActivity
import com.cloudpulse.music.audio.AudioDecoderMode
import com.cloudpulse.music.audio.AudioProHelper
import com.cloudpulse.music.audio.AudioProSettings
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.widget.MusicWidgetProvider
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground Media3 MediaLibraryService powering background audio playback across Android TV & Phone:
 * - FFmpeg Hi-Res (`EXTENSION_RENDERER_MODE_PREFER`) via NextRenderersFactory
 * - Unified 64-bit Double Software Biquad EQ + Route-Aware True-Peak Limiter + TPDF Dither
 * - HAL-matched PCM output (`Int16 + TPDF` vs `32-bit Float`) via AdaptiveAudioProfileResolver
 * - Real-time Audio Signal Path telemetry (`AnalyticsListener`)
 * - Tuned FLAC Cloud streaming `DefaultLoadControl`
 * - Skip Silence, Crossfade/Gapless, Lock-screen/AVRCP/Android Auto, Home Screen Widget
 */
class MusicPlaybackService : MediaLibraryService() {

  private var mediaSession: MediaLibrarySession? = null
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var audioProSettings: AudioProSettings = AudioProSettings()
  private var crossfadeJob: Job? = null
  private var crossfadeActiveOnVolume: Boolean = false

  @OptIn(UnstableApi::class)
  override fun onCreate() {
    super.onCreate()

    val appContainer = (application as CloudPulseApplication).appContainer
    val audioEqController = appContainer.audioEqController
    val (useFloatOutput, decoderMode) = audioEqController.resolveInitialSinkConfig()

    val httpDataSourceFactory = OkHttpDataSource.Factory(appContainer.okHttpClient)
      .setUserAgent("Music-C/1.8 (Android)")
    val cloudDataSourceFactory = CloudAuthDataSource.Factory(
      context = this,
      httpDataSourceFactory = httpDataSourceFactory,
      googleDriveProvider = appContainer.googleDriveProvider,
      multiHostCloudProvider = appContainer.multiHostCloudProvider,
      megaPublicProvider = appContainer.megaPublicProvider,
      youTubeProvider = appContainer.youTubeProvider
    )
    val mediaSourceFactory = DefaultMediaSourceFactory(this)
      .setDataSourceFactory(cloudDataSourceFactory)

    val audioAttributes = AudioAttributes.Builder()
      .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
      .setUsage(C.USAGE_MEDIA)
      .build()

    // Generous, stutter-free buffer tuned for high-bitrate FLAC/WAV streaming over Wi-Fi
    val loadControl = DefaultLoadControl.Builder()
      .setBufferDurationsMs(
        /* minBufferMs = */ 20_000,
        /* maxBufferMs = */ 60_000,
        /* bufferForPlaybackMs = */ 1_500,
        /* bufferForPlaybackAfterRebufferMs = */ 3_000
      )
      .setBackBuffer(/* backBufferDurationMs = */ 10_000, /* retainBackBufferFromKeyframe = */ true)
      .build()

    val serviceContext: Context = this
    val extensionMode = when (decoderMode) {
      AudioDecoderMode.FFMPEG_PREFER -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
      AudioDecoderMode.SYSTEM_DEFAULT -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    }

    val renderersFactory = object : NextRenderersFactory(serviceContext) {
      override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
      ): AudioSink {
        return DefaultAudioSink.Builder(context)
          .setAudioProcessors(arrayOf(audioEqController.softwareDspProcessor))
          .setEnableFloatOutput(useFloatOutput)
          .build()
      }
    }
      .setExtensionRendererMode(extensionMode)
      .setEnableDecoderFallback(true)

    val player = ExoPlayer.Builder(this, renderersFactory)
      .setMediaSourceFactory(mediaSourceFactory)
      .setLoadControl(loadControl)
      .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
      .setHandleAudioBecomingNoisy(true)
      .build()

    if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
      audioEqController.attachAudioSession(player.audioSessionId)
    }

    // Real-time Audio Signal Path telemetry (actual decoder, source format, AudioTrack encoding/rate)
    player.addAnalyticsListener(object : AnalyticsListener {
      override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long
      ) {
        audioEqController.reportRuntimePlaybackTelemetry(decoderName = decoderName)
      }

      override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?
      ) {
        val spec = AudioFormatHelper.formatSpecLine(
          mimeType = format.sampleMimeType,
          fileSizeBytes = 0L,
          bitrateKbps = format.bitrate.takeIf { it > 0 }?.div(1000),
          sampleRateHz = format.sampleRate.takeIf { it > 0 },
          includeLosslessTag = false
        ) ?: format.sampleMimeType ?: "PCM"
        audioEqController.reportRuntimePlaybackTelemetry(
          sourceSpec = spec,
          sourceMimeType = format.sampleMimeType ?: format.containerMimeType ?: "audio/raw",
          sourceSampleRateHz = format.sampleRate.takeIf { it > 0 },
          sourceBitrateKbps = format.bitrate.takeIf { it > 0 }?.div(1000),
          sourceChannelCount = format.channelCount.takeIf { it > 0 }
        )
        // ReplayGain: parse REPLAYGAIN_* / R128_* tags as soon as the renderer sees the new
        // track's format (ahead of the AudioSink), so gain switches in sync with gapless playback.
        audioEqController.reportReplayGainTags(ReplayGainMetadataReader.read(format.metadata))
      }

      override fun onAudioTrackInitialized(
        eventTime: AnalyticsListener.EventTime,
        audioTrackConfig: AudioSink.AudioTrackConfig
      ) {
        audioEqController.refreshActiveRoute()
        audioEqController.reportRuntimePlaybackTelemetry(
          outputEncoding = audioTrackConfig.encoding,
          outputSampleRateHz = audioTrackConfig.sampleRate
        )
      }

      override fun onMetadata(
        eventTime: AnalyticsListener.EventTime,
        metadata: Metadata
      ) {
        val tags = ReplayGainMetadataReader.read(metadata)
        if (!tags.isEmpty) {
          audioEqController.reportReplayGainTags(tags)
        }
      }
    })

    // Observe Audio Pro settings (Skip Silence + Crossfade / Gapless)
    serviceScope.launch {
      appContainer.playbackPreferences.audioProSettingsFlow.collectLatest { settings ->
        audioProSettings = settings
        player.skipSilenceEnabled = settings.skipSilenceEnabled
        if (!settings.isCrossfadeEnabled && crossfadeActiveOnVolume) {
          player.volume = 1f
          crossfadeActiveOnVolume = false
        }
        updateCrossfadeLoop(player)
      }
    }

    player.addListener(object : Player.Listener {
      override fun onAudioSessionIdChanged(audioSessionId: Int) {
        if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
          audioEqController.attachAudioSession(audioSessionId)
        }
      }

      override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        pushWidgetUpdate(player)
      }

      override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
        pushWidgetUpdate(player)
      }

      override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
          audioEqController.refreshActiveRoute()
        }
        pushWidgetUpdate(player)
        updateCrossfadeLoop(player)
      }
    })

    val sessionActivityIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    mediaSession = MediaLibrarySession.Builder(
      this,
      player,
      MusicLibraryCallback(appContainer.database, serviceScope)
    )
      .setSessionActivity(sessionActivityIntent)
      .build()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val player = mediaSession?.player
    if (player != null) {
      when (intent?.action) {
        MusicWidgetProvider.ACTION_PREV -> {
          if (player.currentPosition > 3_000L) player.seekTo(0L)
          else if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
          else player.seekTo(0L)
          pushWidgetUpdate(player)
        }
        MusicWidgetProvider.ACTION_PLAY_PAUSE -> {
          if (player.isPlaying) {
            player.pause()
          } else if (player.mediaItemCount > 0) {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
            player.prepare()
            player.play()
          }
          pushWidgetUpdate(player)
        }
        MusicWidgetProvider.ACTION_NEXT -> {
          if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
          }
          pushWidgetUpdate(player)
        }
      }
    }
    return super.onStartCommand(intent, flags, startId)
  }

  private fun updateCrossfadeLoop(player: ExoPlayer) {
    crossfadeJob?.cancel()
    crossfadeJob = null
    if (!audioProSettings.isCrossfadeEnabled || !player.isPlaying) {
      if (crossfadeActiveOnVolume) {
        player.volume = 1f
        crossfadeActiveOnVolume = false
      }
      return
    }

    crossfadeJob = serviceScope.launch {
      val appContainer = (application as CloudPulseApplication).appContainer
      while (isActive && player.isPlaying && audioProSettings.isCrossfadeEnabled) {
        val sleepFading = appContainer.playbackController.uiState.value.sleepTimer.isFadingOut
        if (!sleepFading) {
          val cfMs = audioProSettings.crossfadeMs
          val duration = player.duration
          val position = player.currentPosition.coerceAtLeast(0L)
          val remaining = if (duration > 0L) (duration - position).coerceAtLeast(0L) else Long.MAX_VALUE

          val targetGain = when {
            duration > cfMs * 2 && player.hasNextMediaItem() && remaining < cfMs -> {
              AudioProHelper.computeOutgoingFadeGain(remaining, cfMs)
            }
            duration > cfMs * 2 && position < cfMs && player.currentMediaItemIndex > 0 -> {
              AudioProHelper.computeIncomingFadeGain(position, cfMs)
            }
            else -> 1f
          }

          if (targetGain < 0.999f) {
            player.volume = targetGain
            crossfadeActiveOnVolume = true
          } else if (crossfadeActiveOnVolume) {
            player.volume = 1f
            crossfadeActiveOnVolume = false
          }
        }
        delay(120L)
      }
    }
  }

  private fun pushWidgetUpdate(player: Player) {
    val item = player.currentMediaItem
    val meta = item?.mediaMetadata
    val extras = meta?.extras
    val title = meta?.title?.toString()?.takeIf { it.isNotBlank() }
    val artist = meta?.artist?.toString()?.takeIf { it.isNotBlank() }
    val artworkUri = extras?.getString("cloudpulse.artwork_url")
      ?: meta?.artworkUri?.toString()

    MusicWidgetProvider.updateAllWidgets(
      context = this,
      title = title,
      artist = artist,
      artworkUri = artworkUri,
      isPlaying = player.isPlaying
    )
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
    mediaSession

  override fun onTaskRemoved(rootIntent: Intent?) {
    val player = mediaSession?.player
    if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
      stopSelf()
    }
  }

  override fun onDestroy() {
    crossfadeJob?.cancel()
    serviceScope.cancel()
    runCatching {
      (application as CloudPulseApplication).appContainer.audioEqController.releaseAudioSession()
    }
    mediaSession?.run {
      player.release()
      release()
      mediaSession = null
    }
    super.onDestroy()
  }
}
