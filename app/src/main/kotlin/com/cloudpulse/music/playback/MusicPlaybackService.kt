package com.cloudpulse.music.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.cloudpulse.music.CloudPulseApplication
import com.cloudpulse.music.MainActivity
import com.cloudpulse.music.audio.AudioProHelper
import com.cloudpulse.music.audio.AudioProSettings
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
 * Foreground Media3 MediaLibraryService powering background audio playback,
 * lock-screen controls, Android Auto / car browsing, Bluetooth AVRCP metadata, 10-band DynamicsProcessing EQ,
 * Skip Silence & Crossfade/Gapless envelopes, Home Screen Widget updates,
 * and authenticated Google Drive streaming with HTTP Range (206) support.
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
    val httpDataSourceFactory = OkHttpDataSource.Factory(appContainer.okHttpClient)
      .setUserAgent("Music-C/1.0 (Android)")
    val cloudDataSourceFactory = CloudAuthDataSource.Factory(
      context = this,
      httpDataSourceFactory = httpDataSourceFactory,
      googleDriveProvider = appContainer.googleDriveProvider,
      multiHostCloudProvider = appContainer.multiHostCloudProvider,
      megaPublicProvider = appContainer.megaPublicProvider
    )
    val mediaSourceFactory = DefaultMediaSourceFactory(this)
      .setDataSourceFactory(cloudDataSourceFactory)

    val audioAttributes = AudioAttributes.Builder()
      .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
      .setUsage(C.USAGE_MEDIA)
      .build()

    val serviceContext: Context = this
    val renderersFactory = object : NextRenderersFactory(serviceContext) {
      override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
      ): AudioSink {
        return DefaultAudioSink.Builder(context)
          .setEnableFloatOutput(true)
          .build()
      }
    }
      .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
      .setEnableDecoderFallback(true)

    val player = ExoPlayer.Builder(this, renderersFactory)
      .setMediaSourceFactory(mediaSourceFactory)
      .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
      .setHandleAudioBecomingNoisy(true)
      .build()

    // Attach 10-band DynamicsProcessing EQ + Limiter to ExoPlayer's audio session
    val audioEqController = appContainer.audioEqController
    if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
      audioEqController.attachAudioSession(player.audioSessionId)
    }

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
