package com.cloudpulse.music.ui.tv

import android.accounts.AccountManager
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.audio.AudioProSettings
import com.cloudpulse.music.cloud.NativeDriveAuthOutcome
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.repository.AutoLyricsResult
import com.cloudpulse.music.data.repository.LyricsRepository
import com.cloudpulse.music.data.repository.PlaylistRepository
import com.cloudpulse.music.di.AppContainer
import com.cloudpulse.music.domain.lyrics.ParsedLyrics
import com.cloudpulse.music.domain.model.AlbumGroup
import com.cloudpulse.music.domain.model.AlbumGrouper
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.ListeningStats
import com.cloudpulse.music.domain.model.ListeningStatsCalculator
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.playback.HandoffCandidate
import com.cloudpulse.music.playback.PlaybackHandoffSelector
import com.cloudpulse.music.playback.PlaybackUiState
import com.cloudpulse.music.sync.TvRemoteCastCodec
import com.cloudpulse.music.sync.TvRemoteCastManager
import com.cloudpulse.music.sync.TvRemoteCommandType
import com.cloudpulse.music.ui.player.TrackArtworkBox
import com.cloudpulse.music.ui.settings.CloudAuthDialog
import com.cloudpulse.music.ui.update.AppUpdateDialog
import com.cloudpulse.music.update.AppUpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class TvNavTab(val label: String, val icon: ImageVector) {
  HOME("Trang chủ", Icons.Rounded.Home),
  SEARCH("Tìm kiếm", Icons.Rounded.Search),
  ALBUMS("Album", Icons.Rounded.Album),
  PLAYLISTS("Playlist", Icons.AutoMirrored.Rounded.QueueMusic),
  NOW_PLAYING("Đang phát", Icons.Rounded.GraphicEq),
  SETTINGS("Cài đặt", Icons.Rounded.Settings)
}

private const val SMART_LOSSLESS_ID = "__smart_tv_lossless__"
private const val SMART_RECENT_ID = "__smart_tv_recent__"
private const val SMART_TOP_ID = "__smart_tv_top__"

private data class TvLibrarySnapshot(
  val allTracks: List<TrackEntity> = emptyList(),
  val albums: List<AlbumGroup> = emptyList(),
  val losslessTracks: List<TrackEntity> = emptyList(),
  val listeningStats: ListeningStats = ListeningStats(),
  val handoffCandidate: HandoffCandidate? = null
)

/**
 * Root 16:9 Android TV / Google TV experience for Music-C `v1.8.0`:
 * - Floating Overlay Navigation Rail (`72dp` collapsed / `208dp` overlay when focused) — 0% content relayout!
 * - Off-Main-Thread library grouping & statistics (`Dispatchers.Default`).
 * - Leaf `positionMsFlow` prevents root recompositions during playback.
 * - Full Adaptive Audio, Cross-device Lyrics Sync, Voice Search, Smart Playlists & Fullscreen Karaoke.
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
  val youTubeProvider = appContainer.youTubeProvider
  val appUpdateManager = appContainer.appUpdateManager
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  var selectedTab by rememberSaveable { mutableStateOf(TvNavTab.HOME) }
  var selectedAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
  var lastOpenedAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
  var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
  var isFullscreenKaraoke by rememberSaveable { mutableStateOf(false) }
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
  val autoAiLyricsOnTv by playbackPreferences.autoAiLyricsOnTvFlow.collectAsStateWithLifecycle(initialValue = true)
  val updateState by appUpdateManager.state.collectAsStateWithLifecycle()

  // Compute heavy AlbumGrouper / Stats / Handoff / Lossless filtering strictly on Dispatchers.Default!
  val librarySnapshotFlow = remember(libraryRepo) {
    libraryRepo.observeAllTracks()
      .map { tracks ->
        TvLibrarySnapshot(
          allTracks = tracks,
          albums = AlbumGrouper.groupTracks(tracks),
          losslessTracks = tracks.filter {
            AudioFormatHelper.detectBadge(it.mimeType, it.remoteFileId)?.isLossless == true
          },
          listeningStats = ListeningStatsCalculator.compute(tracks),
          handoffCandidate = PlaybackHandoffSelector.selectMostRecent(tracks)
        )
      }
      .flowOn(Dispatchers.Default)
  }
  val librarySnapshot by librarySnapshotFlow.collectAsStateWithLifecycle(initialValue = TvLibrarySnapshot())
  val allTracks = librarySnapshot.allTracks
  val albums = librarySnapshot.albums
  val losslessTracks = librarySnapshot.losslessTracks
  val listeningStats = librarySnapshot.listeningStats
  val handoffCandidate = librarySnapshot.handoffCandidate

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

  val activeAlbum = remember(albums, selectedAlbumKey) {
    selectedAlbumKey?.let { key -> albums.firstOrNull { it.key == key } }
  }
  val selectedUserPlaylistTracks by remember(selectedPlaylistId) {
    when (selectedPlaylistId) {
      null, PlaylistRepository.SMART_FAVORITES_ID, SMART_LOSSLESS_ID, SMART_RECENT_ID, SMART_TOP_ID -> flowOf(emptyList())
      else -> playlistRepo.observeTracksForPlaylist(selectedPlaylistId!!)
    }
  }.collectAsStateWithLifecycle(initialValue = emptyList())

  // Native Google Drive Sign-In launchers on Android TV (fallback)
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
  var autoAiAttemptedTrackIds by remember { mutableStateOf(emptySet<String>()) }
  var isScanningQueueLyrics by remember { mutableStateOf(false) }
  val hasAiOrFingerprint = remember(syncState.lastSyncedAtEpochMs) {
    aiLyricsService.isConfigured() || audioFingerprintService.isConfigured()
  }

  fun triggerSyncAndAutoScan(prefix: String? = null) {
    scope.launch {
      cloudSyncManager.syncNow()
        .onSuccess { summary ->
          if (summary.removedTrackIds.isNotEmpty()) {
            playbackController.removeTracksFromQueue(summary.removedTrackIds)
          }
          var scanText = ""
          if (summary.unscannedSourcesCount > 0) {
            val pending = cloudSyncManager.findUnscannedSyncedSources()
            if (pending.isNotEmpty()) {
              val (scannedCount, addedTracks) = libraryRepo.materializeUnscannedSyncedSources(
                sources = pending,
                googleDriveProvider = googleDriveProvider,
                multiHostCloudProvider = multiHostCloudProvider,
                megaPublicProvider = megaPublicProvider,
                youTubeProvider = youTubeProvider
              )
              if (scannedCount > 0) {
                scanText = " • Quét $scannedCount nguồn ($addedTracks bài)"
                cloudSyncManager.pushLightweightTracksIndexIfSignedIn()
              }
            }
          }
          val lyricsPart = if (summary.syncedLyricsCount > 0) " • ${summary.syncedLyricsCount} lời" else ""
          val cleanedPart = if (summary.removedTrackIds.isNotEmpty()) " • Dọn ${summary.removedTrackIds.size} bài đã xóa" else ""
          val msg = "Đồng bộ xong: đẩy ${summary.pushedCount} • kéo ${summary.pulledCount}$lyricsPart$cleanedPart$scanText"
          snackbarHostState.showSnackbar(if (!prefix.isNullOrBlank()) "$prefix — $msg" else msg)
        }
        .onFailure { err ->
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Đồng bộ thất bại")
        }
    }
  }

  fun triggerReconcileLibrary() {
    scope.launch {
      cloudSyncManager.reconcileLibraryWithCloud()
        .onSuccess { summary ->
          if (summary.removedTrackIds.isNotEmpty()) {
            playbackController.removeTracksFromQueue(summary.removedTrackIds)
          }
          var scanText = ""
          if (summary.unscannedSourcesCount > 0) {
            val pending = cloudSyncManager.findUnscannedSyncedSources()
            if (pending.isNotEmpty()) {
              val (scannedCount, addedTracks) = libraryRepo.materializeUnscannedSyncedSources(
                sources = pending,
                googleDriveProvider = googleDriveProvider,
                multiHostCloudProvider = multiHostCloudProvider,
                megaPublicProvider = megaPublicProvider,
                youTubeProvider = youTubeProvider
              )
              if (scannedCount > 0) {
                scanText = " • Quét $scannedCount nguồn mới ($addedTracks bài)"
                cloudSyncManager.pushLightweightTracksIndexIfSignedIn()
              }
            }
          }
          snackbarHostState.showSnackbar(
            "Dọn sạch xong: ${summary.activeSourcesCount} nguồn • " +
              "Xóa ${summary.removedStaleSourcesCount} nguồn cũ, ${summary.removedOrphanTracksCount} bài mồ côi$scanText"
          )
        }
        .onFailure { err ->
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Đối chiếu & dọn sạch thư viện thất bại")
        }
    }
  }

  fun recognizeLyricsWithAiOrFingerprint(isAutoTriggered: Boolean = false) {
    val active = playbackState.currentTrack ?: return
    val entity = currentTrackEntity ?: return
    if (!aiLyricsService.isConfigured() && !audioFingerprintService.isConfigured()) {
      if (!isAutoTriggered) {
        scope.launch {
          snackbarHostState.showSnackbar("Chưa có API Key AI/Sóng âm — hãy đồng bộ Kho khóa E2E từ Điện thoại sang TV.")
        }
      }
      return
    }
    scope.launch {
      isLoadingLyrics = true
      lyricsStatusMsg = null
      try {
        var identifiedTitle: String? = null
        var identifiedArtist: String? = null

        if (audioFingerprintService.isConfigured()) {
          lyricsLoadingMsg = if (isAutoTriggered) {
            "AI đang tự nhận diện sóng âm (AudD/ACRCloud)..."
          } else {
            "Đang trích đoạn âm thanh nhận diện sóng âm (AudD/ACRCloud)..."
          }
          val clip = audioSnippetExtractor.extractContinuousFingerprintClip(
            track = entity,
            currentPositionMs = playbackController.currentPositionMsSnapshot,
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

        if (identifiedTitle.isNullOrBlank() && aiLyricsService.isConfigured()) {
          lyricsLoadingMsg = if (isAutoTriggered) {
            "AI đang tự rà tên bài hát & ca sĩ để tìm Lyric..."
          } else {
            "Đang nhờ AI nhận diện đúng tên bài hát & ca sĩ..."
          }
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
            forceRemoteRefresh = true,
            originOverride = LyricsRepository.SOURCE_AI_FINGERPRINT,
            isCueTrack = active.isCueTrack,
            cueTrackNumber = active.cueTrackNumber
          ).getOrNull()
          if (found is AutoLyricsResult.Found) {
            lyricsStatusMsg = null
            if (!isAutoTriggered) {
              snackbarHostState.showSnackbar("Đã tìm thấy lời cho \"$identifiedTitle\"")
            }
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

  fun fetchAutoLyricsForCurrentTrack(forceRefresh: Boolean = false) {
    val active = playbackState.currentTrack ?: return
    val entity = currentTrackEntity
    scope.launch {
      isLoadingLyrics = true
      lyricsLoadingMsg = if (forceRefresh) {
        "Đang tìm lời đồng bộ (.lrc) trên LRCLIB..."
      } else {
        "Đang kiểm tra lời đồng bộ từ Đám mây & LRCLIB..."
      }
      lyricsStatusMsg = null
      var handedOffToAi = false
      lyricsRepo.fetchLyrics(
        trackId = active.trackId,
        title = active.title,
        artist = active.artist,
        album = active.album,
        durationMs = playbackState.durationMs.takeIf { it > 0L } ?: active.durationMs,
        forceRemoteRefresh = forceRefresh,
        localFilePath = entity?.localFilePath,
        isCueTrack = active.isCueTrack,
        cueTrackNumber = active.cueTrackNumber
      ).onSuccess { result ->
        when (result) {
          is AutoLyricsResult.Found -> lyricsStatusMsg = null
          is AutoLyricsResult.GenericTitleSkipped,
          AutoLyricsResult.NotFound -> {
            if (!forceRefresh && autoAiLyricsOnTv && hasAiOrFingerprint && active.trackId !in autoAiAttemptedTrackIds) {
              autoAiAttemptedTrackIds = autoAiAttemptedTrackIds + active.trackId
              handedOffToAi = true
              recognizeLyricsWithAiOrFingerprint(isAutoTriggered = true)
            } else {
              lyricsStatusMsg = if (result is AutoLyricsResult.GenericTitleSkipped) {
                "Tên file \"${result.currentTitle}\" chưa rõ — bấm Nhận diện AI / Sóng âm."
              } else {
                "Chưa tìm thấy lời .lrc khớp cho bài này."
              }
            }
          }
        }
      }.onFailure { err ->
        lyricsStatusMsg = err.localizedMessage ?: "Lỗi khi tải lời bài hát."
      }
      if (!handedOffToAi) {
        isLoadingLyrics = false
        lyricsLoadingMsg = null
      }
    }
  }

  fun scanQueueLyricsWithAi() {
    if (isScanningQueueLyrics) return
    val queue = playbackState.queue
    if (queue.isEmpty()) return
    scope.launch {
      isScanningQueueLyrics = true
      var foundCount = 0
      var checkedCount = 0
      try {
        for (item in queue) {
          val cached = lyricsRepo.getCachedLyrics(item.trackId)
          if (cached != null) continue
          checkedCount++
          val lrclibRes = lyricsRepo.fetchLyrics(
            trackId = item.trackId,
            title = item.title,
            artist = item.artist,
            album = item.album,
            durationMs = item.durationMs,
            forceRemoteRefresh = false,
            isCueTrack = item.isCueTrack,
            cueTrackNumber = item.cueTrackNumber
          ).getOrNull()
          if (lrclibRes is AutoLyricsResult.Found) {
            foundCount++
            continue
          }
          if (aiLyricsService.isConfigured()) {
            val aiTitle = aiLyricsService.identifySongFromTitle(
              rawTitle = item.title,
              rawArtist = item.artist,
              rawAlbum = item.album
            ).getOrNull()
            if (aiTitle != null && aiTitle.isUsable) {
              val aiFound = lyricsRepo.fetchLyrics(
                trackId = item.trackId,
                title = aiTitle.title,
                artist = aiTitle.artist.orEmpty(),
                album = item.album,
                durationMs = item.durationMs,
                forceRemoteRefresh = true,
                originOverride = LyricsRepository.SOURCE_AI_FINGERPRINT,
                isCueTrack = item.isCueTrack,
                cueTrackNumber = item.cueTrackNumber
              ).getOrNull()
              if (aiFound is AutoLyricsResult.Found) {
                foundCount++
              }
            }
          }
        }
        val msg = if (checkedCount == 0) {
          "Tất cả bài trong hàng đợi đã có lời!"
        } else {
          "AI đã rà $checkedCount bài thiếu lời: tìm thấy $foundCount lời mới"
        }
        snackbarHostState.showSnackbar(msg)
      } finally {
        isScanningQueueLyrics = false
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

  // Real-time Phone -> Android TV Cast / Remote Control receiver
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

  BackHandler(
    enabled = isFullscreenKaraoke || selectedAlbumKey != null || selectedPlaylistId != null || selectedTab != TvNavTab.HOME
  ) {
    when {
      isFullscreenKaraoke -> isFullscreenKaraoke = false
      selectedAlbumKey != null -> {
        lastOpenedAlbumKey = selectedAlbumKey
        selectedAlbumKey = null
      }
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
    // ================= MAIN CONTENT + SINGLE-FOCUS BOTTOM MINIPLAYER =================
    // Fixed `88.dp` start offset + 5% TV overscan safe margins (`28.dp` top/bottom, `48.dp` end)
    // guarantees ZERO relayout when the Overlay Sidebar expands and protects all edges from TV clipping.
    Column(
      modifier = Modifier
        .fillMaxSize()
        .then(
          if (isFullscreenKaraoke) {
            Modifier
          } else {
            Modifier.padding(start = 88.dp, top = 28.dp, bottom = 28.dp, end = 48.dp)
          }
        )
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
                playbackController.playTracksAtPosition(
                  tracks = albumTracks,
                  startIndex = idx,
                  startPositionMs = candidate.resumePositionMs
                )
                selectedTab = TvNavTab.NOW_PLAYING
              },
              onOpenAlbum = { album ->
                lastOpenedAlbumKey = album.key
                selectedAlbumKey = album.key
                selectedTab = TvNavTab.ALBUMS
              },
              onQuickPlayAlbum = { album ->
                if (album.tracks.isNotEmpty()) {
                  playbackController.playTracks(album.tracks, 0)
                  selectedTab = TvNavTab.NOW_PLAYING
                }
              },
              onOpenAllAlbums = {
                selectedAlbumKey = null
                selectedTab = TvNavTab.ALBUMS
              },
              onOpenSearch = {
                selectedTab = TvNavTab.SEARCH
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
                      megaPublicProvider = megaPublicProvider,
                      youTubeProvider = youTubeProvider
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

          TvNavTab.SEARCH -> {
            TvSearchScreen(
              albums = albums,
              allTracks = allTracks,
              currentTrackId = currentTrackId,
              onOpenAlbum = { album ->
                lastOpenedAlbumKey = album.key
                selectedAlbumKey = album.key
                selectedTab = TvNavTab.ALBUMS
              },
              onQuickPlayAlbum = { album ->
                if (album.tracks.isNotEmpty()) {
                  playbackController.playTracks(album.tracks, 0)
                  selectedTab = TvNavTab.NOW_PLAYING
                }
              },
              onPlayTrack = { track, queue ->
                val idx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                playbackController.playTracks(queue, idx)
                selectedTab = TvNavTab.NOW_PLAYING
              },
              onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
            )
          }

          TvNavTab.ALBUMS -> {
            val detail = activeAlbum
            if (detail != null) {
              TvAlbumDetailScreen(
                album = detail,
                currentTrackId = currentTrackId,
                isRescanning = isRescanning,
                onBack = {
                  lastOpenedAlbumKey = detail.key
                  selectedAlbumKey = null
                },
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
                      megaPublicProvider = megaPublicProvider,
                      youTubeProvider = youTubeProvider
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
                lastOpenedAlbumKey = lastOpenedAlbumKey,
                onSelectAlbum = { album ->
                  lastOpenedAlbumKey = album.key
                  selectedAlbumKey = album.key
                },
                onQuickPlayAlbum = { album ->
                  if (album.tracks.isNotEmpty()) {
                    playbackController.playTracks(album.tracks, 0)
                    selectedTab = TvNavTab.NOW_PLAYING
                  }
                },
                onOpenSearch = { selectedTab = TvNavTab.SEARCH }
              )
            }
          }

          TvNavTab.PLAYLISTS -> {
            val activePlaylistId = selectedPlaylistId
            if (activePlaylistId != null) {
              val (playlistTitle, tracksToShow) = when (activePlaylistId) {
                PlaylistRepository.SMART_FAVORITES_ID -> "Bài hát yêu thích" to favoriteTracks
                SMART_LOSSLESS_ID -> "Nhạc Lossless Hi-Res" to losslessTracks
                SMART_RECENT_ID -> "Nghe gần đây" to recentTracks
                SMART_TOP_ID -> "Top nghe nhiều nhất" to listeningStats.topTracks
                else -> (playlistSummaries.firstOrNull { it.playlist.id == activePlaylistId }?.playlist?.name ?: "Playlist") to selectedUserPlaylistTracks
              }
              TvPlaylistDetailScreen(
                title = playlistTitle,
                subtitle = "${tracksToShow.size} bài hát",
                tracks = tracksToShow,
                currentTrackId = currentTrackId,
                onBack = { selectedPlaylistId = null },
                onPlayAll = {
                  playbackController.playTracks(tracksToShow, 0)
                  selectedTab = TvNavTab.NOW_PLAYING
                },
                onShufflePlay = {
                  playbackController.playTracks(tracksToShow.shuffled(), 0)
                  selectedTab = TvNavTab.NOW_PLAYING
                },
                onPlayTrackAt = { idx ->
                  playbackController.playTracks(tracksToShow, idx)
                  selectedTab = TvNavTab.NOW_PLAYING
                }
              )
            } else {
              TvPlaylistsScreen(
                favoriteTracks = favoriteTracks,
                losslessTracksCount = losslessTracks.size,
                recentTracksCount = recentTracks.size,
                topTracksCount = listeningStats.topTracks.size,
                playlists = playlistSummaries,
                onOpenFavorites = { selectedPlaylistId = PlaylistRepository.SMART_FAVORITES_ID },
                onOpenLosslessSmart = { selectedPlaylistId = SMART_LOSSLESS_ID },
                onOpenRecentSmart = { selectedPlaylistId = SMART_RECENT_ID },
                onOpenTopSmart = { selectedPlaylistId = SMART_TOP_ID },
                onOpenPlaylist = { summary -> selectedPlaylistId = summary.playlist.id }
              )
            }
          }

          TvNavTab.NOW_PLAYING -> {
            TvPlayerScreen(
              playbackState = playbackState,
              positionMsFlow = playbackController.positionMsFlow,
              isFavorite = currentTrackEntity?.isFavorite == true,
              parsedLyrics = parsedLyrics,
              lyricsSource = currentLyricsEntity?.source,
              isLoadingLyrics = isLoadingLyrics,
              lyricsLoadingMessage = lyricsLoadingMsg,
              lyricsStatusMessage = lyricsStatusMsg,
              hasAiOrFingerprint = hasAiOrFingerprint,
              eqState = eqState,
              eqPresets = eqPresets,
              isFullscreenKaraoke = isFullscreenKaraoke,
              onToggleFullscreenKaraoke = { isFullscreenKaraoke = it },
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
              onRecognizeLyricsWithAi = { recognizeLyricsWithAiOrFingerprint(isAutoTriggered = false) },
              isScanningQueueLyrics = isScanningQueueLyrics,
              onScanQueueLyricsWithAi = { scanQueueLyricsWithAi() },
              onAdjustLyricsOffset = { newOffsetMs ->
                currentTrackId?.let { id ->
                  scope.launch { lyricsRepo.updateLyricsOffset(id, newOffsetMs) }
                }
              },
              onSelectEqPreset = audioEqController::selectPreset,
              onToggleEqEnabled = audioEqController::setEnabled,
              onSelectOutputMode = audioEqController::setOutputMode,
              onAdjustPreamp = audioEqController::setPreamp,
              onAdjustBass = audioEqController::setBassBoost,
              onAdjustTreble = audioEqController::setTreble,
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
              onReconcileLibrary = { triggerReconcileLibrary() },
              onToggleTvPullOnlySync = { enabled ->
                scope.launch { cloudSyncManager.setTvPullOnlySync(enabled) }
              },
              onToggleSyncLyrics = { enabled ->
                scope.launch { cloudSyncManager.setSyncLyricsEnabled(enabled) }
              },
              autoAiLyricsOnTv = autoAiLyricsOnTv,
              onToggleAutoAiLyricsOnTv = { enabled ->
                scope.launch { playbackPreferences.saveAutoAiLyricsOnTv(enabled) }
              },
              onRescanAllSources = {
                scope.launch {
                  isRescanning = true
                  val summary = libraryRepo.rescanAllSavedSources(
                    sources = savedSources,
                    googleDriveProvider = googleDriveProvider,
                    multiHostCloudProvider = multiHostCloudProvider,
                    megaPublicProvider = megaPublicProvider,
                    youTubeProvider = youTubeProvider
                  )
                  isRescanning = false
                  val badCount = summary.problematicItems.size
                  val msg = if (badCount > 0) {
                    "Quét lại ${summary.totalSourcesScanned} nguồn (+${summary.totalNewTracksAdded} bài) • Cảnh báo $badCount nguồn mất bài/lỗi!"
                  } else {
                    "Quét lại ${summary.totalSourcesScanned} nguồn hoàn tất (+${summary.totalNewTracksAdded} bài mới)"
                  }
                  snackbarHostState.showSnackbar(msg)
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
              onSelectOutputMode = audioEqController::setOutputMode,
              onSelectDecoderMode = audioEqController::setDecoderMode,
              onAdjustPreamp = audioEqController::setPreamp,
              onAdjustBass = audioEqController::setBassBoost,
              onAdjustTreble = audioEqController::setTreble,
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

      // Single-focus compact MiniPlayer (never traps D-Pad focus with 3 sub-buttons)
      if (!isFullscreenKaraoke && playbackState.hasActiveTrack && selectedTab != TvNavTab.NOW_PLAYING) {
        TvBottomMiniPlayer(
          state = playbackState,
          positionMsFlow = playbackController.positionMsFlow,
          onOpenNowPlaying = { selectedTab = TvNavTab.NOW_PLAYING }
        )
      }
    }

    // ================= FLOATING OVERLAY TV NAVIGATION RAIL (0% CONTENT RELAYOUT!) =================
    if (!isFullscreenKaraoke) {
      if (isSidebarFocused) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .zIndex(2f)
            .background(Color.Black.copy(alpha = 0.36f))
        )
      }
      TvOverlayNavigationRail(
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
          if (tab != TvNavTab.NOW_PLAYING) isFullscreenKaraoke = false
        },
        onExitPreviewMode = onExitPreviewMode,
        modifier = Modifier
          .align(Alignment.CenterStart)
          .zIndex(3f)
      )
    }

    // Sleek dark top-right Toast (inside 5% overscan safe area)
    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier
        .align(Alignment.TopEnd)
        .zIndex(4f)
        .padding(top = 28.dp, end = 48.dp)
        .widthIn(max = 480.dp)
    ) { data ->
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.78f))
      ) {
        Text(
          text = data.visuals.message,
          fontSize = 18.sp,
          lineHeight = 24.sp,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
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
private fun TvOverlayNavigationRail(
  selectedTab: TvNavTab,
  expanded: Boolean,
  hasActiveTrack: Boolean,
  isPlaying: Boolean,
  hasUpdate: Boolean,
  isPreviewMode: Boolean,
  onFocusChanged: (Boolean) -> Unit,
  onSelectTab: (TvNavTab) -> Unit,
  onExitPreviewMode: () -> Unit,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier
      .width(if (expanded) 244.dp else 88.dp)
      .fillMaxHeight()
      .onFocusChanged { onFocusChanged(it.hasFocus) },
    color = MaterialTheme.colorScheme.surface.copy(alpha = if (expanded) 0.97f else 1f),
    border = if (expanded) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)) else null
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(
          start = if (expanded) 24.dp else 20.dp,
          end = 10.dp,
          top = 28.dp,
          bottom = 28.dp
        ),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = if (expanded) 6.dp else 0.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) Arrangement.spacedBy(10.dp) else Arrangement.Center
      ) {
        Box(
          modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(23.dp)
          )
        }
        if (expanded) {
          Column {
            Text(
              text = "Music-C",
              fontSize = 20.sp,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1
            )
            Text(
              text = "ANDROID TV",
              fontSize = 14.sp,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.Bold,
              maxLines = 1
            )
          }
        }
      }

      Spacer(Modifier.height(4.dp))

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
            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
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
            horizontalArrangement = if (expanded) Arrangement.spacedBy(12.dp) else Arrangement.Center
          ) {
            Box {
              Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
              )
              if (!expanded && ((tab == TvNavTab.NOW_PLAYING && hasActiveTrack && isPlaying) || (tab == TvNavTab.SETTINGS && hasUpdate))) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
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
                fontSize = 18.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
              )
              if (tab == TvNavTab.NOW_PLAYING && hasActiveTrack && isPlaying) {
                Box(
                  modifier = Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.primary)
                )
              } else if (tab == TvNavTab.SETTINGS && hasUpdate) {
                Box(
                  modifier = Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(5.dp))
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
          contentPadding = PaddingValues(horizontal = if (expanded) 12.dp else 8.dp, vertical = 10.dp)
        ) {
          Icon(Icons.Rounded.PhoneAndroid, contentDescription = "Thoát chế độ TV", modifier = Modifier.size(20.dp))
          if (expanded) {
            Text("Thoát TV", fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
          }
        }
      }
    }
  }
}

@Composable
private fun TvBottomMiniPlayer(
  state: PlaybackUiState,
  positionMsFlow: StateFlow<Long>,
  onOpenNowPlaying: () -> Unit
) {
  val track = state.currentTrack ?: return
  TvFocusableSurface(
    onClick = onOpenNowPlaying,
    focusedScale = 1.015f,
    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
    modifier = Modifier
      .fillMaxWidth()
      .padding(start = 16.dp, top = 6.dp)
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      TvMiniPlayerLeafProgress(
        durationMs = state.durationMs,
        positionMsFlow = positionMsFlow
      )
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        TrackArtworkBox(
          artworkUrl = track.artworkUrl,
          modifier = Modifier.size(44.dp),
          cornerRadiusDp = 10,
          decodeSizePx = 128
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = track.title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "${track.artist} • ${track.album}",
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Icon(
              imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp)
            )
            Text(
              text = "OK mở Đang phát",
              fontSize = 16.sp,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.SemiBold
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TvMiniPlayerLeafProgress(
  durationMs: Long,
  positionMsFlow: StateFlow<Long>
) {
  val pos by positionMsFlow.collectAsStateWithLifecycle()
  val fraction = if (durationMs > 0L) (pos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
  LinearProgressIndicator(
    progress = { fraction },
    modifier = Modifier
      .fillMaxWidth()
      .height(2.5.dp),
    color = MaterialTheme.colorScheme.primary,
    trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
  )
}
