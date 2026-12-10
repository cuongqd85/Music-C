package com.cloudpulse.music.ui.tv

import android.accounts.AccountManager
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.audio.AudioProSettings
import com.cloudpulse.music.cloud.NativeDriveAuthOutcome
import com.cloudpulse.music.data.repository.AutoLyricsResult
import com.cloudpulse.music.data.repository.PlaylistRepository
import com.cloudpulse.music.di.AppContainer
import com.cloudpulse.music.domain.lyrics.ParsedLyrics
import com.cloudpulse.music.domain.model.AlbumGrouper
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.ListeningStatsCalculator
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.playback.PlaybackHandoffSelector
import com.cloudpulse.music.playback.PlaybackUiState
import com.cloudpulse.music.sync.TvRemoteCastCodec
import com.cloudpulse.music.sync.TvRemoteCastManager
import com.cloudpulse.music.sync.TvRemoteCommandType
import com.cloudpulse.music.ui.player.TrackArtworkBox
import com.cloudpulse.music.ui.settings.CloudAuthDialog
import com.cloudpulse.music.ui.update.AppUpdateDialog
import com.cloudpulse.music.update.AppUpdateState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class TvNavTab(val label: String, val icon: ImageVector) {
  HOME("Trang chủ", Icons.Rounded.Home),
  ALBUMS("Album", Icons.Rounded.Album),
  PLAYLISTS("Playlist", Icons.AutoMirrored.Rounded.QueueMusic),
  NOW_PLAYING("Đang phát", Icons.Rounded.GraphicEq),
  SETTINGS("Cài đặt", Icons.Rounded.Settings)
}

/**
 * Root 16:9 Android TV / Google TV experience for Music-C (`960×540 dp` + Overscan safe):
 * - Collapsible Navigation Rail (smoothly shrinks to `72.dp` icons while browsing/playing,
 *   expands to `208.dp` with large labels whenever D-Pad focus enters the sidebar).
 * - Top-right dark Toast notifications that never obscure playback buttons.
 * - Full Google Drive Native Sign-In & AI/Fingerprint lyrics recognition right on TV.
 */
@Composable
fun MusicCTvApp(
  appContainer: AppContainer,
  isPreviewMode: Boolean = false,
  onExitPreviewMode: () -> Unit = {}
) {
  val context = LocalContext.current
  val libraryRepo = appContainer.libraryRepository
  val playlistRepo = appContainer.playlistRepository
  val lyricsRepo = appContainer.lyricsRepository
  val aiLyricsService = appContainer.aiLyricsService
  val audioFingerprintService = appContainer.audioFingerprintService
  val audioSnippetExtractor = appContainer.audioSnippetExtractor
  val audioEqController = appContainer.audioEqController
  val cloudSyncManager = appContainer.cloudSyncManager
  val tvPairingManager = appContainer.tvPairingManager
  val tvRemoteCastManager = appContainer.tvRemoteCastManager
  val playbackPreferences = appContainer.playbackPreferences
  val playbackController = appContainer.playbackController
  val googleDriveProvider = appContainer.googleDriveProvider
  val multiHostCloudProvider = appContainer.multiHostCloudProvider
  val megaPublicProvider = appContainer.megaPublicProvider
  val appUpdateManager = appContainer.appUpdateManager
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  var selectedTab by rememberSaveable { mutableStateOf(TvNavTab.HOME) }
  var selectedAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
  var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
  var showPairingDialog by rememberSaveable { mutableStateOf(false) }
  var showEmailAuthDialog by rememberSaveable { mutableStateOf(false) }
  var isRescanning by remember { mutableStateOf(false) }
  var isConnectingDrive by remember { mutableStateOf(false) }
  var hasRunLaunchAutoSync by rememberSaveable { mutableStateOf(false) }
  var isSidebarFocused by remember { mutableStateOf(false) }

  val playbackState by playbackController.uiState.collectAsStateWithLifecycle()
  val eqState by audioEqController.state.collectAsStateWithLifecycle()
  val eqPresets by audioEqController.presets.collectAsStateWithLifecycle(initialValue = emptyList())
  val syncState by cloudSyncManager.state.collectAsStateWithLifecycle()
  val themeMode by playbackPreferences.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.DARK)
  val audioProSettings by playbackPreferences.audioProSettingsFlow.collectAsStateWithLifecycle(initialValue = AudioProSettings())
  val updateState by appUpdateManager.state.collectAsStateWithLifecycle()

  val allTracks by libraryRepo.observeAllTracks().collectAsStateWithLifecycle(initialValue = emptyList())
  val recentTracks by libraryRepo.observeRecentlyPlayed().collectAsStateWithLifecycle(initialValue = emptyList())
  val favoriteTracks by playlistRepo.observeFavoriteTracks().collectAsStateWithLifecycle(initialValue = emptyList())
  val playlistSummaries by playlistRepo.observePlaylistSummaries().collectAsStateWithLifecycle(initialValue = emptyList())
  val savedSources by libraryRepo.observeSavedSources().collectAsStateWithLifecycle(initialValue = emptyList())
  val cloudAccounts by libraryRepo.observeCloudAccounts().collectAsStateWithLifecycle(initialValue = emptyList())

  val connectedDriveAccounts = remember(cloudAccounts) {
    cloudAccounts.filter {
      it.provider == CloudProviderType.GOOGLE_DRIVE.dbValue && googleDriveProvider.hasValidStoredSession(it.id)
    }
  }
  val hasLongLivedDriveToken = remember(connectedDriveAccounts) {
    googleDriveProvider.hasLongLivedRefreshToken(connectedDriveAccounts.map { it.id })
  }
  val isPlayServicesAvailable = remember { googleDriveProvider.isPlayServicesAvailable() }
  val albums = remember(allTracks) { AlbumGrouper.groupTracks(allTracks) }
  val listeningStats = remember(allTracks) { ListeningStatsCalculator.compute(allTracks) }
  val handoffCandidate = remember(allTracks) { PlaybackHandoffSelector.selectMostRecent(allTracks) }

  val activeAlbum = remember(albums, selectedAlbumKey) {
    selectedAlbumKey?.let { key -> albums.firstOrNull { it.key == key } }
  }
  val selectedPlaylistTracks by remember(selectedPlaylistId) {
    when (selectedPlaylistId) {
      null -> flowOf(emptyList())
      PlaylistRepository.SMART_FAVORITES_ID -> playlistRepo.observeFavoriteTracks()
      else -> playlistRepo.observeTracksForPlaylist(selectedPlaylistId!!)
    }
  }.collectAsStateWithLifecycle(initialValue = emptyList())

  // Native Google Drive Sign-In launchers on Android TV (TCL / Sony / Google TV)
  val driveConsentLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartIntentSenderForResult()
  ) { result ->
    scope.launch {
      if (result.resultCode == Activity.RESULT_OK) {
        googleDriveProvider.completeNativeAuthorizationResult(result.data)
          .onSuccess { account ->
            snackbarHostState.showSnackbar("Đã kết nối Google Drive trên TV: ${account.accountLabel}")
          }
          .onFailure { err ->
            snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể hoàn tất kết nối Google Drive.")
          }
      } else {
        snackbarHostState.showSnackbar("Đã hủy cấp quyền Google Drive.")
      }
      isConnectingDrive = false
    }
  }

  val googleAccountPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult()
  ) { result ->
    val chosenEmail = if (result.resultCode == Activity.RESULT_OK) {
      result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
    } else null
    if (chosenEmail.isNullOrBlank()) {
      isConnectingDrive = false
      return@rememberLauncherForActivityResult
    }
    scope.launch {
      googleDriveProvider.requestNativeGoogleSignIn(accountEmail = chosenEmail)
        .onSuccess { outcome ->
          when (outcome) {
            is NativeDriveAuthOutcome.Authorized -> {
              isConnectingDrive = false
              snackbarHostState.showSnackbar("Đã kết nối Google Drive: ${outcome.account.accountLabel}")
            }
            is NativeDriveAuthOutcome.NeedsConsent -> {
              driveConsentLauncher.launch(IntentSenderRequest.Builder(outcome.intentSender).build())
            }
          }
        }
        .onFailure { err ->
          isConnectingDrive = false
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Kết nối Google Drive thất bại.")
        }
    }
  }

  fun launchGoogleDriveConnectOnTv() {
    isConnectingDrive = true
    runCatching {
      googleAccountPickerLauncher.launch(googleDriveProvider.buildGoogleAccountPickerIntent())
    }.onFailure {
      // Fallback straight to default GMS account authorization when picker isn't available on some TVs
      scope.launch {
        googleDriveProvider.requestNativeGoogleSignIn(accountEmail = null)
          .onSuccess { outcome ->
            when (outcome) {
              is NativeDriveAuthOutcome.Authorized -> {
                isConnectingDrive = false
                snackbarHostState.showSnackbar("Đã kết nối Google Drive: ${outcome.account.accountLabel}")
              }
              is NativeDriveAuthOutcome.NeedsConsent -> {
                driveConsentLauncher.launch(IntentSenderRequest.Builder(outcome.intentSender).build())
              }
            }
          }
          .onFailure { err ->
            isConnectingDrive = false
            snackbarHostState.showSnackbar(err.localizedMessage ?: "Không mở được đăng nhập Google trên TV.")
          }
      }
    }
  }

  // Active track lyrics observation & AI/Fingerprint state
  val currentTrackId = playbackState.currentTrack?.trackId
  val currentTrackEntity = remember(allTracks, currentTrackId) {
    currentTrackId?.let { id -> allTracks.firstOrNull { it.id == id } }
  }
  val currentLyricsEntity by remember(currentTrackId) {
    if (currentTrackId != null) lyricsRepo.observeLyrics(currentTrackId) else flowOf(null)
  }.collectAsStateWithLifecycle(initialValue = null)
  val parsedLyrics = remember(currentLyricsEntity) {
    if (currentLyricsEntity != null) lyricsRepo.parseEntity(currentLyricsEntity)
    else ParsedLyrics(emptyList(), "", isSynced = false)
  }
  var isLoadingLyrics by remember(currentTrackId) { mutableStateOf(false) }
  var lyricsLoadingMsg by remember(currentTrackId) { mutableStateOf<String?>(null) }
  var lyricsStatusMsg by remember(currentTrackId) { mutableStateOf<String?>(null) }
  val hasAiOrFingerprint = remember(syncState.lastSyncedAtEpochMs) {
    aiLyricsService.isConfigured() || audioFingerprintService.isConfigured()
  }

  fun triggerSyncAndAutoScan(prefix: String? = null) {
    scope.launch {
      cloudSyncManager.syncNow()
        .onSuccess { summary ->
          var scanText = ""
          if (summary.unscannedSourcesCount > 0) {
            val pending = cloudSyncManager.findUnscannedSyncedSources()
            if (pending.isNotEmpty()) {
              val (scannedCount, addedTracks) = libraryRepo.materializeUnscannedSyncedSources(
                sources = pending,
                googleDriveProvider = googleDriveProvider,
                multiHostCloudProvider = multiHostCloudProvider,
                megaPublicProvider = megaPublicProvider
              )
              if (scannedCount > 0) {
                scanText = " • Quét $scannedCount nguồn ($addedTracks bài)"
              }
            }
          }
          val msg = "Đồng bộ xong: đẩy ${summary.pushedCount} • kéo ${summary.pulledCount}$scanText"
          snackbarHostState.showSnackbar(if (!prefix.isNullOrBlank()) "$prefix — $msg" else msg)
        }
        .onFailure { err ->
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Đồng bộ thất bại")
        }
    }
  }

  fun fetchAutoLyricsForCurrentTrack(forceRefresh: Boolean = false) {
    val active = playbackState.currentTrack ?: return
    val entity = currentTrackEntity
    scope.launch {
      isLoadingLyrics = true
      lyricsLoadingMsg = "Đang tìm lời đồng bộ (.lrc) trên LRCLIB..."
      lyricsStatusMsg = null
      lyricsRepo.fetchLyrics(
        trackId = active.trackId,
        title = active.title,
        artist = active.artist,
        album = active.album,
        durationMs = playbackState.durationMs.takeIf { it > 0L } ?: active.durationMs,
        forceRemoteRefresh = forceRefresh,
        localFilePath = entity?.localFilePath
      ).onSuccess { result ->
        when (result) {
          is AutoLyricsResult.Found -> lyricsStatusMsg = null
          is AutoLyricsResult.GenericTitleSkipped -> {
            lyricsStatusMsg = "Tên file \"${result.currentTitle}\" chưa rõ — hãy bấm Nhận diện AI / Sóng âm."
          }
          AutoLyricsResult.NotFound -> {
            lyricsStatusMsg = "Chưa tìm thấy lời .lrc khớp trên LRCLIB cho bài này."
          }
        }
      }.onFailure { err ->
        lyricsStatusMsg = err.localizedMessage ?: "Lỗi khi tải lời bài hát."
      }
      isLoadingLyrics = false
      lyricsLoadingMsg = null
    }
  }

  fun recognizeLyricsWithAiOrFingerprint() {
    val active = playbackState.currentTrack ?: return
    val entity = currentTrackEntity ?: return
    scope.launch {
      isLoadingLyrics = true
      lyricsStatusMsg = null
      try {
        var identifiedTitle: String? = null
        var identifiedArtist: String? = null

        // Stage 1: Try Acoustic Fingerprint (AudD / ACRCloud) if configured
        if (audioFingerprintService.isConfigured()) {
          lyricsLoadingMsg = "Đang trích đoạn âm thanh nhận diện sóng âm (AudD/ACRCloud)..."
          val clip = audioSnippetExtractor.extractContinuousFingerprintClip(
            track = entity,
            currentPositionMs = playbackState.currentPositionMs,
            durationMs = playbackState.durationMs
          ).getOrNull()
          if (clip != null) {
            val fpRes = audioFingerprintService.identify(clip.bytes, clip.mimeType).getOrNull()
            if (fpRes != null && fpRes.isUsable) {
              identifiedTitle = fpRes.title
              identifiedArtist = fpRes.artist
            }
          }
        }

        // Stage 2: Fallback to AI title cleanup / audio recognition (Gemini / Groq / OpenRouter)
        if (identifiedTitle.isNullOrBlank() && aiLyricsService.isConfigured()) {
          lyricsLoadingMsg = "Đang nhờ AI nhận diện đúng tên bài hát & ca sĩ..."
          val aiTitleRes = aiLyricsService.identifySongFromTitle(
            rawTitle = active.title,
            rawArtist = active.artist,
            rawAlbum = active.album
          ).getOrNull()
          if (aiTitleRes != null && aiTitleRes.isUsable) {
            identifiedTitle = aiTitleRes.title
            identifiedArtist = aiTitleRes.artist
          }
        }

        if (identifiedTitle.isNullOrBlank()) {
          lyricsStatusMsg = "AI / Sóng âm chưa nhận diện được bài này."
        } else {
          lyricsLoadingMsg = "Đã nhận ra \"$identifiedTitle\" — đang tải lời .lrc..."
          val found = lyricsRepo.fetchLyrics(
            trackId = active.trackId,
            title = identifiedTitle,
            artist = identifiedArtist.orEmpty(),
            album = active.album,
            durationMs = playbackState.durationMs.takeIf { it > 0L } ?: active.durationMs,
            forceRemoteRefresh = true
          ).getOrNull()
          if (found is AutoLyricsResult.Found) {
            lyricsStatusMsg = null
            snackbarHostState.showSnackbar("Đã tìm thấy lời cho \"$identifiedTitle\"")
          } else {
            lyricsStatusMsg = "Nhận diện được \"$identifiedTitle\" nhưng LRCLIB chưa có lời."
          }
        }
      } catch (e: Exception) {
        lyricsStatusMsg = e.localizedMessage ?: "Lỗi khi nhận diện lời bài hát bằng AI."
      } finally {
        isLoadingLyrics = false
        lyricsLoadingMsg = null
      }
    }
  }

  LaunchedEffect(Unit) {
    playbackController.connect()
    appUpdateManager.checkForUpdates(silent = true)
  }

  LaunchedEffect(syncState.isSignedIn) {
    if (syncState.isSignedIn && !hasRunLaunchAutoSync) {
      hasRunLaunchAutoSync = true
      triggerSyncAndAutoScan()
    }
  }

  // Real-time Phone -> Android TV Cast / Remote Control receiver (polls every 2s while signed in)
  LaunchedEffect(syncState.isSignedIn) {
    if (!syncState.isSignedIn || !tvRemoteCastManager.isConfigured) return@LaunchedEffect
    while (isActive) {
      val cmd = tvRemoteCastManager.pollAndConsumeLatestPendingCommand()
      if (cmd != null) {
        when (TvRemoteCommandType.fromDb(cmd.commandType)) {
          TvRemoteCommandType.PLAY_TRACK -> {
            val localById = allTracks.associateBy { it.id }
            val playable = TvRemoteCastCodec.toPlayableTrackEntities(cmd.payload, localById)
            if (playable.isNotEmpty()) {
              val startIdx = cmd.payload.startIndex.coerceIn(0, playable.lastIndex)
              playbackController.playTracksAtPosition(
                tracks = playable,
                startIndex = startIdx,
                startPositionMs = cmd.payload.positionMs
              )
              selectedTab = TvNavTab.NOW_PLAYING
              val title = playable[startIdx].title
              snackbarHostState.showSnackbar("📺 Đang phát từ ${cmd.payload.senderName}: $title")
            }
          }
          TvRemoteCommandType.PLAY_PAUSE -> playbackController.togglePlayPause()
          TvRemoteCommandType.PAUSE -> playbackController.pauseIfPlaying()
          TvRemoteCommandType.NEXT -> playbackController.skipToNext()
          TvRemoteCommandType.PREVIOUS -> playbackController.skipToPrevious()
          TvRemoteCommandType.SEEK_BY -> playbackController.seekBy(cmd.payload.seekDeltaMs)
          null -> Unit
        }
      }
      delay(TvRemoteCastManager.TV_POLL_INTERVAL_MS)
    }
  }

  LaunchedEffect(selectedTab, currentTrackId) {
    if (selectedTab == TvNavTab.NOW_PLAYING && currentTrackId != null) {
      val cached = lyricsRepo.getCachedLyrics(currentTrackId)
      if (cached == null) {
        fetchAutoLyricsForCurrentTrack(forceRefresh = false)
      }
    }
  }

  LaunchedEffect(updateState) {
    when (val current = updateState) {
      is AppUpdateState.ReadyToInstall -> {
        appUpdateManager.launchInstaller(context, current.release, current.apkFile)
      }
      is AppUpdateState.UpToDate -> {
        snackbarHostState.showSnackbar("Bạn đang dùng phiên bản mới nhất (v${current.currentVersionName})")
      }
      else -> Unit
    }
  }

  LaunchedEffect(playbackState.errorMessage) {
    playbackState.errorMessage?.let { msg ->
      snackbarHostState.showSnackbar(msg)
      playbackController.clearError()
    }
  }

  BackHandler(enabled = selectedAlbumKey != null || selectedPlaylistId != null || selectedTab != TvNavTab.HOME) {
    when {
      selectedAlbumKey != null -> selectedAlbumKey = null
      selectedPlaylistId != null -> selectedPlaylistId = null
      selectedTab != TvNavTab.HOME -> selectedTab = TvNavTab.HOME
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .onPreviewKeyEvent { keyEvent ->
        val nativeEvent = keyEvent.nativeKeyEvent
        val mapped = TvMediaKeyMapper.mapKeyEvent(nativeEvent.keyCode, nativeEvent.action)
          ?: return@onPreviewKeyEvent false
        when (mapped) {
          TvMediaAction.PLAY_PAUSE -> playbackController.togglePlayPause()
          TvMediaAction.PLAY -> if (!playbackState.isPlaying) playbackController.togglePlayPause()
          TvMediaAction.PAUSE -> if (playbackState.isPlaying) playbackController.togglePlayPause()
          TvMediaAction.NEXT -> playbackController.skipToNext()
          TvMediaAction.PREVIOUS -> playbackController.skipToPrevious()
          TvMediaAction.FAST_FORWARD -> playbackController.seekBy(10_000L)
          TvMediaAction.REWIND -> playbackController.seekBy(-10_000L)
        }
        true
      }
  ) {
    Row(modifier = Modifier.fillMaxSize()) {
      // ================= COLLAPSIBLE TV NAVIGATION RAIL =================
      TvCollapsibleNavigationRail(
        selectedTab = selectedTab,
        expanded = isSidebarFocused,
        hasActiveTrack = playbackState.hasActiveTrack,
        isPlaying = playbackState.isPlaying,
        hasUpdate = updateState is AppUpdateState.UpdateAvailable,
        isPreviewMode = isPreviewMode,
        onFocusChanged = { isSidebarFocused = it },
        onSelectTab = { tab ->
          selectedTab = tab
          if (tab != TvNavTab.ALBUMS) selectedAlbumKey = null
          if (tab != TvNavTab.PLAYLISTS) selectedPlaylistId = null
        },
        onExitPreviewMode = onExitPreviewMode
      )

      // ================= MAIN CONTENT + BOTTOM MINIPLAYER =================
      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxHeight()
      ) {
        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
        ) {
          when (selectedTab) {
            TvNavTab.HOME -> {
              TvHomeScreen(
                handoffCandidate = handoffCandidate,
                albums = albums,
                recentTracks = recentTracks,
                listeningStats = listeningStats,
                allTracksCount = allTracks.size,
                syncState = syncState,
                isRescanning = isRescanning,
                onPlayHandoff = { candidate ->
                  val albumTracks = albums
                    .firstOrNull { it.tracks.any { t -> t.id == candidate.track.id } }
                    ?.tracks
                    ?: listOf(candidate.track)
                  val idx = albumTracks.indexOfFirst { it.id == candidate.track.id }.coerceAtLeast(0)
                  playbackController.playTracks(albumTracks, idx)
                  selectedTab = TvNavTab.NOW_PLAYING
                },
                onOpenAlbum = { album ->
                  selectedAlbumKey = album.key
                  selectedTab = TvNavTab.ALBUMS
                },
                onPlayTrack = { track, queue ->
                  val idx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                  playbackController.playTracks(queue, idx)
                  selectedTab = TvNavTab.NOW_PLAYING
                },
                onShuffleAll = {
                  if (allTracks.isNotEmpty()) {
                    playbackController.playTracks(allTracks.shuffled(), 0)
                    selectedTab = TvNavTab.NOW_PLAYING
                  }
                },
                onSyncNow = { triggerSyncAndAutoScan() },
                onRescanAllSources = {
                  scope.launch {
                    isRescanning = true
                    var totalAdded = 0
                    var rescanned = 0
                    for (src in savedSources) {
                      libraryRepo.rescanSavedSource(
                        source = src,
                        googleDriveProvider = googleDriveProvider,
                        multiHostCloudProvider = multiHostCloudProvider,
                        megaPublicProvider = megaPublicProvider
                      ).onSuccess { outcome ->
                        rescanned++
                        totalAdded += outcome.newTracksAdded
                      }
                    }
                    isRescanning = false
                    snackbarHostState.showSnackbar("Đã quét lại $rescanned nguồn (+$totalAdded bài mới)")
                  }
                },
                onOpenPairing = { showPairingDialog = true }
              )
            }

            TvNavTab.ALBUMS -> {
              val detail = activeAlbum
              if (detail != null) {
                TvAlbumDetailScreen(
                  album = detail,
                  currentTrackId = currentTrackId,
                  isRescanning = isRescanning,
                  onBack = { selectedAlbumKey = null },
                  onPlayAll = {
                    playbackController.playTracks(detail.tracks, 0)
                    selectedTab = TvNavTab.NOW_PLAYING
                  },
                  onShufflePlay = {
                    playbackController.playTracks(detail.tracks.shuffled(), 0)
                    selectedTab = TvNavTab.NOW_PLAYING
                  },
                  onRescanAlbum = {
                    scope.launch {
                      isRescanning = true
                      libraryRepo.rescanAlbum(
                        album = detail,
                        googleDriveProvider = googleDriveProvider,
                        multiHostCloudProvider = multiHostCloudProvider,
                        megaPublicProvider = megaPublicProvider
                      ).onSuccess { outcome ->
                        snackbarHostState.showSnackbar(
                          "Quét lại \"${outcome.sourceName}\": ${outcome.totalTracks} bài (+${outcome.newTracksAdded} mới)"
                        )
                      }.onFailure { err ->
                        snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể quét lại album")
                      }
                      isRescanning = false
                    }
                  },
                  onPlayTrackAt = { idx ->
                    playbackController.playTracks(detail.tracks, idx)
                    selectedTab = TvNavTab.NOW_PLAYING
                  }
                )
              } else {
                TvAlbumsGridScreen(
                  albums = albums,
                  onSelectAlbum = { album -> selectedAlbumKey = album.key }
                )
              }
            }

            TvNavTab.PLAYLISTS -> {
              val activePlaylistId = selectedPlaylistId
              if (activePlaylistId != null) {
                val isFavorites = activePlaylistId == PlaylistRepository.SMART_FAVORITES_ID
                val playlistTitle = if (isFavorites) {
                  "Bài hát yêu thích"
                } else {
                  playlistSummaries.firstOrNull { it.playlist.id == activePlaylistId }?.playlist?.name ?: "Playlist"
                }
                TvPlaylistDetailScreen(
                  title = playlistTitle,
                  subtitle = "${selectedPlaylistTracks.size} bài hát",
                  tracks = selectedPlaylistTracks,
                  currentTrackId = currentTrackId,
                  onBack = { selectedPlaylistId = null },
                  onPlayAll = {
                    playbackController.playTracks(selectedPlaylistTracks, 0)
                    selectedTab = TvNavTab.NOW_PLAYING
                  },
                  onShufflePlay = {
                    playbackController.playTracks(selectedPlaylistTracks.shuffled(), 0)
                    selectedTab = TvNavTab.NOW_PLAYING
                  },
                  onPlayTrackAt = { idx ->
                    playbackController.playTracks(selectedPlaylistTracks, idx)
                    selectedTab = TvNavTab.NOW_PLAYING
                  }
                )
              } else {
                TvPlaylistsScreen(
                  favoriteTracks = favoriteTracks,
                  playlists = playlistSummaries,
                  onOpenFavorites = { selectedPlaylistId = PlaylistRepository.SMART_FAVORITES_ID },
                  onOpenPlaylist = { summary -> selectedPlaylistId = summary.playlist.id }
                )
              }
            }

            TvNavTab.NOW_PLAYING -> {
              TvPlayerScreen(
                playbackState = playbackState,
                isFavorite = currentTrackEntity?.isFavorite == true,
                parsedLyrics = parsedLyrics,
                isLoadingLyrics = isLoadingLyrics,
                lyricsLoadingMessage = lyricsLoadingMsg,
                lyricsStatusMessage = lyricsStatusMsg,
                hasAiOrFingerprint = hasAiOrFingerprint,
                eqState = eqState,
                eqPresets = eqPresets,
                onTogglePlayPause = playbackController::togglePlayPause,
                onSkipNext = playbackController::skipToNext,
                onSkipPrevious = playbackController::skipToPrevious,
                onSeekTo = playbackController::seekTo,
                onSeekBy = playbackController::seekBy,
                onSkipToQueueIndex = playbackController::skipToQueueIndex,
                onToggleShuffle = playbackController::toggleShuffle,
                onCycleRepeat = playbackController::cycleRepeatMode,
                onToggleFavorite = {
                  currentTrackEntity?.let { track ->
                    scope.launch { libraryRepo.toggleFavorite(track) }
                  }
                },
                onFetchAutoLyrics = { fetchAutoLyricsForCurrentTrack(forceRefresh = true) },
                onRecognizeLyricsWithAi = { recognizeLyricsWithAiOrFingerprint() },
                onAdjustLyricsOffset = { newOffsetMs ->
                  currentTrackId?.let { id ->
                    scope.launch { lyricsRepo.updateLyricsOffset(id, newOffsetMs) }
                  }
                },
                onSelectEqPreset = audioEqController::selectPreset,
                onToggleEqEnabled = audioEqController::setEnabled,
                onStartSleepTimerMinutes = playbackController::startSleepTimerMinutes,
                onStartSleepTimerEndOfTrack = playbackController::startSleepTimerEndOfTrack,
                onCancelSleepTimer = playbackController::cancelSleepTimer
              )
            }

            TvNavTab.SETTINGS -> {
              TvSettingsScreen(
                syncState = syncState,
                connectedDriveAccounts = connectedDriveAccounts,
                hasLongLivedDriveToken = hasLongLivedDriveToken,
                isGooglePlayServicesAvailable = isPlayServicesAvailable,
                isConnectingDrive = isConnectingDrive,
                eqState = eqState,
                eqPresets = eqPresets,
                audioProSettings = audioProSettings,
                themeMode = themeMode,
                updateState = updateState,
                isRescanning = isRescanning,
                isPreviewMode = isPreviewMode,
                onOpenPairingDialog = { showPairingDialog = true },
                onOpenEmailLoginDialog = { showEmailAuthDialog = true },
                onConnectGoogleDrive = { launchGoogleDriveConnectOnTv() },
                onSyncNow = { triggerSyncAndAutoScan() },
                onRescanAllSources = {
                  scope.launch {
                    isRescanning = true
                    var rescanned = 0
                    var added = 0
                    for (src in savedSources) {
                      libraryRepo.rescanSavedSource(
                        source = src,
                        googleDriveProvider = googleDriveProvider,
                        multiHostCloudProvider = multiHostCloudProvider,
                        megaPublicProvider = megaPublicProvider
                      ).onSuccess { outcome ->
                        rescanned++
                        added += outcome.newTracksAdded
                      }
                    }
                    isRescanning = false
                    snackbarHostState.showSnackbar("Quét lại $rescanned nguồn hoàn tất (+$added bài mới)")
                  }
                },
                onSignOut = {
                  scope.launch {
                    cloudSyncManager.signOut()
                    snackbarHostState.showSnackbar("Đã đăng xuất tài khoản Music-C trên TV")
                  }
                },
                onToggleEqEnabled = audioEqController::setEnabled,
                onSelectEqPreset = audioEqController::selectPreset,
                onToggleSkipSilence = { enabled ->
                  scope.launch { playbackPreferences.saveSkipSilence(enabled) }
                },
                onSelectCrossfadeSeconds = { sec ->
                  scope.launch { playbackPreferences.saveCrossfadeSeconds(sec) }
                },
                onSelectThemeMode = { mode ->
                  scope.launch { playbackPreferences.saveThemeMode(mode) }
                },
                onCheckForUpdates = {
                  scope.launch { appUpdateManager.checkForUpdates(silent = false) }
                },
                onStartUpdateDownload = { release ->
                  scope.launch { appUpdateManager.downloadAndVerifyApk(release) }
                },
                onExitPreviewMode = onExitPreviewMode
              )
            }
          }
        }

        // Compact bottom MiniPlayer when playing outside Now Playing screen
        if (playbackState.hasActiveTrack && selectedTab != TvNavTab.NOW_PLAYING) {
          TvBottomMiniPlayer(
            state = playbackState,
            onOpenNowPlaying = { selectedTab = TvNavTab.NOW_PLAYING },
            onTogglePlayPause = playbackController::togglePlayPause,
            onSkipNext = playbackController::skipToNext
          )
        }
      }
    }

    // Sleek dark top-right Toast (never covers bottom playback controls!)
    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier
        .align(Alignment.TopEnd)
        .padding(top = 16.dp, end = 24.dp)
        .widthIn(max = 430.dp)
    ) { data ->
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
        shadowElevation = 8.dp
      ) {
        Text(
          text = data.visuals.message,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
      }
    }
  }

  // Pairing QR & 8-char code dialog
  if (showPairingDialog) {
    TvPairingDialog(
      tvPairingManager = tvPairingManager,
      onPairedSuccess = { email, importedPassphrase, importedDrive, driveLongLived ->
        showPairingDialog = false
        hasRunLaunchAutoSync = true
        val who = email?.takeIf { it.isNotBlank() } ?: "Music-C"
        val passSuffix = if (importedPassphrase) " + Khóa E2E" else ""
        val driveSuffix = when {
          importedDrive && driveLongLived -> " + Google Drive (Dài hạn)"
          importedDrive -> " + Google Drive"
          else -> ""
        }
        triggerSyncAndAutoScan(prefix = "Đã liên kết $who$driveSuffix$passSuffix")
      },
      onDismiss = { showPairingDialog = false }
    )
  }

  // Email / Password login fallback dialog
  if (showEmailAuthDialog) {
    CloudAuthDialog(
      isBusy = syncState.isAuthBusy,
      onSignIn = { email, password ->
        scope.launch {
          cloudSyncManager.signInWithEmail(email, password)
            .onSuccess {
              showEmailAuthDialog = false
              hasRunLaunchAutoSync = true
              triggerSyncAndAutoScan(prefix = "Đăng nhập thành công")
            }
            .onFailure { err ->
              snackbarHostState.showSnackbar(err.localizedMessage ?: "Đăng nhập thất bại")
            }
        }
      },
      onSignUp = { email, password ->
        scope.launch {
          cloudSyncManager.signUpWithEmail(email, password)
            .onSuccess { msg ->
              showEmailAuthDialog = false
              snackbarHostState.showSnackbar(msg)
            }
            .onFailure { err ->
              snackbarHostState.showSnackbar(err.localizedMessage ?: "Đăng ký thất bại")
            }
        }
      },
      onDismiss = { showEmailAuthDialog = false }
    )
  }

  // D-Pad focus-ready OTA Update Dialog
  AppUpdateDialog(
    state = updateState,
    onStartDownload = { release ->
      scope.launch { appUpdateManager.downloadAndVerifyApk(release) }
    },
    onInstallApk = { release, apkFile ->
      appUpdateManager.launchInstaller(context, release, apkFile)
    },
    onOpenInstallPermission = {
      runCatching { context.startActivity(appUpdateManager.buildUnknownSourcesSettingsIntent()) }
    },
    onDismiss = appUpdateManager::dismissDialog
  )
}

@Composable
private fun TvCollapsibleNavigationRail(
  selectedTab: TvNavTab,
  expanded: Boolean,
  hasActiveTrack: Boolean,
  isPlaying: Boolean,
  hasUpdate: Boolean,
  isPreviewMode: Boolean,
  onFocusChanged: (Boolean) -> Unit,
  onSelectTab: (TvNavTab) -> Unit,
  onExitPreviewMode: () -> Unit
) {
  val railWidth by animateDpAsState(
    targetValue = if (expanded) 204.dp else 72.dp,
    animationSpec = tween(durationMillis = 160),
    label = "tvRailWidth"
  )

  Surface(
    modifier = Modifier
      .width(railWidth)
      .fillMaxHeight()
      .onFocusChanged { onFocusChanged(it.hasFocus) },
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 4.dp
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(start = 12.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally
    ) {
      // Brand Logo
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = if (expanded) 6.dp else 0.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) Arrangement.spacedBy(10.dp) else Arrangement.Center
      ) {
        Box(
          modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(21.dp)
          )
        }
        if (expanded) {
          Column {
            Text(
              text = "Music-C",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1
            )
            Text(
              text = "ANDROID TV",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.Bold,
              maxLines = 1
            )
          }
        }
      }

      Spacer(Modifier.height(6.dp))

      // 5 Main TV Tabs
      TvNavTab.entries.forEach { tab ->
        val isSelected = selectedTab == tab
        TvFocusableSurface(
          onClick = { onSelectTab(tab) },
          focusedScale = 1.03f,
          containerColor = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
          } else {
            MaterialTheme.colorScheme.surface
          },
          unfocusedBorderColor = if (isSelected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
          } else {
            MaterialTheme.colorScheme.surface
          },
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(
                horizontal = if (expanded) 12.dp else 0.dp,
                vertical = 12.dp
              ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.spacedBy(10.dp) else Arrangement.Center
          ) {
            Box {
              Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
              )
              if (!expanded && ((tab == TvNavTab.NOW_PLAYING && hasActiveTrack && isPlaying) || (tab == TvNavTab.SETTINGS && hasUpdate))) {
                Box(
                  modifier = Modifier
                    .size(7.dp)
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                      if (tab == TvNavTab.SETTINGS) MaterialTheme.colorScheme.tertiary
                      else MaterialTheme.colorScheme.primary
                    )
                )
              }
            }
            if (expanded) {
              Text(
                text = tab.label,
                fontSize = 15.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
              )
              if (tab == TvNavTab.NOW_PLAYING && hasActiveTrack && isPlaying) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary)
                )
              } else if (tab == TvNavTab.SETTINGS && hasUpdate) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.tertiary)
                )
              }
            }
          }
        }
      }

      Spacer(Modifier.weight(1f))

      if (isPreviewMode) {
        TvActionButton(
          onClick = onExitPreviewMode,
          modifier = Modifier.fillMaxWidth(),
          contentPadding = PaddingValues(horizontal = if (expanded) 10.dp else 6.dp, vertical = 9.dp)
        ) {
          Icon(Icons.Rounded.PhoneAndroid, contentDescription = "Thoát chế độ TV", modifier = Modifier.size(18.dp))
          if (expanded) {
            Text("Thoát TV", fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
          }
        }
      }
    }
  }
}

@Composable
private fun TvBottomMiniPlayer(
  state: PlaybackUiState,
  onOpenNowPlaying: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSkipNext: () -> Unit
) {
  val track = state.currentTrack ?: return
  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .padding(start = 18.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
    tonalElevation = 6.dp
  ) {
    Column {
      LinearProgressIndicator(
        progress = { state.progressFraction },
        modifier = Modifier
          .fillMaxWidth()
          .height(2.5.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
      )
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        TvFocusableSurface(
          onClick = onOpenNowPlaying,
          focusedScale = 1.012f,
          containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.01f),
          unfocusedBorderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0f),
          modifier = Modifier.weight(1f)
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            TrackArtworkBox(
              artworkUrl = track.artworkUrl,
              modifier = Modifier.size(40.dp),
              cornerRadiusDp = 9
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = "${track.artist} • ${track.album}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }
        }

        TvActionButton(
          onClick = onTogglePlayPause,
          primary = true,
          contentPadding = PaddingValues(10.dp)
        ) {
          if (state.isBuffering) {
            CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              strokeWidth = 2.dp,
              color = MaterialTheme.colorScheme.onPrimary
            )
          } else {
            Icon(
              imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
              tint = MaterialTheme.colorScheme.onPrimary,
              modifier = Modifier.size(20.dp)
            )
          }
        }

        TvActionButton(
          onClick = onSkipNext,
          contentPadding = PaddingValues(10.dp)
        ) {
          Icon(Icons.Rounded.SkipNext, contentDescription = "Bài tiếp theo", modifier = Modifier.size(20.dp))
        }
      }
    }
  }
}
