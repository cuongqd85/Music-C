package com.cloudpulse.music.di

import android.content.Context
import com.cloudpulse.music.audio.AudioEqController
import com.cloudpulse.music.audio.AudioSnippetExtractor
import com.cloudpulse.music.cloud.GoogleDriveProvider
import com.cloudpulse.music.cloud.MegaPublicProvider
import com.cloudpulse.music.cloud.MultiHostCloudProvider
import com.cloudpulse.music.cloud.SecureTokenStore
import com.cloudpulse.music.cloud.YouTubeProvider
import com.cloudpulse.music.cloud.YouTubeUriCodec
import com.cloudpulse.music.data.backup.LibraryBackupManager
import com.cloudpulse.music.data.local.CloudPulseDatabase
import com.cloudpulse.music.data.preferences.PlaybackPreferences
import com.cloudpulse.music.data.remote.SupabaseClientProvider
import com.cloudpulse.music.data.repository.LibraryRepository
import com.cloudpulse.music.data.repository.LyricsRepository
import com.cloudpulse.music.data.repository.PlaylistRepository
import com.cloudpulse.music.domain.lyrics.AiLyricsService
import com.cloudpulse.music.domain.lyrics.AudioFingerprintService
import com.cloudpulse.music.download.OfflineDownloadManager
import com.cloudpulse.music.playback.PlaybackController
import com.cloudpulse.music.sync.CloudSyncManager
import com.cloudpulse.music.sync.TvPairingManager
import com.cloudpulse.music.sync.TvRemoteCastManager
import com.cloudpulse.music.update.AppUpdateManager
import io.github.jan.supabase.SupabaseClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Clean constructor-based DI container for CloudPulse Music.
 */
class AppContainer(context: Context) {
  private val appContext = context.applicationContext

  private val _pendingSharedUrl = MutableStateFlow<String?>(null)
  val pendingSharedUrl: StateFlow<String?> = _pendingSharedUrl.asStateFlow()

  fun offerSharedUrl(url: String) {
    val clean = url.trim()
    if (clean.isNotBlank()) {
      _pendingSharedUrl.value = clean
    }
  }

  fun consumePendingSharedUrl(): String? {
    val current = _pendingSharedUrl.value
    _pendingSharedUrl.value = null
    return current
  }

  val database: CloudPulseDatabase by lazy { CloudPulseDatabase.create(appContext) }

  val okHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .retryOnConnectionFailure(true)
      .build()
  }

  val supabaseClient: SupabaseClient? by lazy { SupabaseClientProvider.createOrNull() }

  val playbackPreferences: PlaybackPreferences by lazy {
    PlaybackPreferences(appContext)
  }

  val libraryRepository: LibraryRepository by lazy {
    LibraryRepository(appContext, database)
  }

  val playlistRepository: PlaylistRepository by lazy {
    PlaylistRepository(database)
  }

  val cloudSyncManager: CloudSyncManager by lazy {
    CloudSyncManager(
      context = appContext,
      supabaseClient = supabaseClient,
      database = database,
      playbackPreferences = playbackPreferences,
      secureTokenStore = secureTokenStore,
      aiLyricsService = aiLyricsService,
      audioFingerprintService = audioFingerprintService,
      multiHostCloudProvider = multiHostCloudProvider
    ).also { manager ->
      manager.onRouteProfilesSynced = { mergedProfiles ->
        audioEqController.applySyncedRouteProfiles(mergedProfiles)
      }
      manager.onAudiophileSettingsSynced = { syncedAudiophile ->
        audioEqController.applySyncedAudiophileSettings(syncedAudiophile)
      }
    }
  }

  val tvPairingManager: TvPairingManager by lazy {
    TvPairingManager(
      supabaseClient = supabaseClient,
      okHttpClient = okHttpClient,
      cloudSyncManager = cloudSyncManager,
      googleDriveProvider = googleDriveProvider
    )
  }

  val tvRemoteCastManager: TvRemoteCastManager by lazy {
    TvRemoteCastManager(supabaseClient = supabaseClient)
  }

  val libraryBackupManager: LibraryBackupManager by lazy {
    LibraryBackupManager(appContext, database)
  }

  val lyricsRepository: LyricsRepository by lazy {
    LyricsRepository(
      trackLyricsDao = database.trackLyricsDao(),
      okHttpClient = okHttpClient,
      cloudLyricsLookup = { trackId ->
        cloudSyncManager.fetchSingleTrackLyricsFromCloud(trackId)
      },
      youTubeCaptionsLookup = { trackId ->
        val track = database.trackDao().getById(trackId)
        val videoId = track?.let { YouTubeUriCodec.parseVideoId(it.remoteFileId) }
        if (videoId != null) {
          youTubeProvider.fetchBestSyncedLyrics(videoId).getOrNull()
        } else {
          null
        }
      }
    )
  }

  val offlineDownloadManager: OfflineDownloadManager by lazy {
    OfflineDownloadManager(appContext, database.trackDao())
  }

  val secureTokenStore: SecureTokenStore by lazy {
    SecureTokenStore(appContext)
  }

  val aiLyricsService: AiLyricsService by lazy {
    AiLyricsService(secureTokenStore, okHttpClient)
  }

  val audioFingerprintService: AudioFingerprintService by lazy {
    AudioFingerprintService(secureTokenStore, okHttpClient)
  }

  val googleDriveProvider: GoogleDriveProvider by lazy {
    GoogleDriveProvider(
      context = appContext,
      okHttpClient = okHttpClient,
      tokenStore = secureTokenStore,
      libraryRepository = libraryRepository
    )
  }

  val megaPublicProvider: MegaPublicProvider by lazy {
    MegaPublicProvider(okHttpClient = okHttpClient)
  }

  val multiHostCloudProvider: MultiHostCloudProvider by lazy {
    MultiHostCloudProvider(
      okHttpClient = okHttpClient,
      tokenStore = secureTokenStore
    )
  }

  val youTubeProvider: YouTubeProvider by lazy {
    YouTubeProvider(okHttpClient = okHttpClient)
  }

  val appUpdateManager: AppUpdateManager by lazy {
    AppUpdateManager(
      context = appContext,
      supabaseClient = supabaseClient,
      okHttpClient = okHttpClient
    )
  }

  val audioEqController: AudioEqController by lazy {
    AudioEqController(appContext, database.eqPresetDao(), playbackPreferences)
  }

  val audioSnippetExtractor: AudioSnippetExtractor by lazy {
    AudioSnippetExtractor(
      appContext = appContext,
      googleDriveProvider = googleDriveProvider,
      multiHostCloudProvider = multiHostCloudProvider,
      youTubeProvider = youTubeProvider
    )
  }

  val playbackController: PlaybackController by lazy {
    PlaybackController(appContext, database.trackDao(), playbackPreferences, okHttpClient)
  }
}
