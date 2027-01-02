package com.cloudpulse.music.ui

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.BuildConfig
import com.cloudpulse.music.audio.AudioProSettings
import com.cloudpulse.music.audio.EqState
import com.cloudpulse.music.cloud.CloudItem
import com.cloudpulse.music.cloud.GoogleDriveProvider
import com.cloudpulse.music.cloud.MultiHostUriCodec
import com.cloudpulse.music.cloud.NativeDriveAuthOutcome
import com.cloudpulse.music.cloud.ShareLinkResolver
import com.cloudpulse.music.cloud.ShareLinkSource
import com.cloudpulse.music.data.repository.CopyToPersonalDriveOutcome
import com.cloudpulse.music.data.artwork.ArtworkExtractor
import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.local.PlaylistEntity
import com.cloudpulse.music.data.local.SavedSourceEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.repository.PlaylistRepository
import com.cloudpulse.music.data.repository.PlaylistSummary
import com.cloudpulse.music.data.repository.RescanAllSummary
import com.cloudpulse.music.data.repository.RescanSourceStatus
import com.cloudpulse.music.data.repository.SourceOriginGroup
import com.cloudpulse.music.data.repository.SourceOriginGrouper
import com.cloudpulse.music.di.AppContainer
import com.cloudpulse.music.domain.model.AlbumDuplicateFinder
import com.cloudpulse.music.domain.model.AlbumGroup
import com.cloudpulse.music.domain.model.AlbumGrouper
import com.cloudpulse.music.domain.model.AlbumSortOption
import com.cloudpulse.music.domain.model.ArtistGroup
import com.cloudpulse.music.domain.model.ArtistGrouper
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.LibraryDuplicateSummary
import com.cloudpulse.music.domain.model.ListeningStats
import com.cloudpulse.music.domain.model.ListeningStatsCalculator
import com.cloudpulse.music.domain.model.SourceType
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.download.AlbumDownloadSummary
import com.cloudpulse.music.download.OfflineCacheStats
import com.cloudpulse.music.download.OfflineDownloadManager
import com.cloudpulse.music.sync.CloudSyncUiState
import com.cloudpulse.music.ui.cloud.FshareVipConfigDialog
import com.cloudpulse.music.ui.cloud.GoogleDriveBrowserScreen
import com.cloudpulse.music.ui.eq.EqualizerScreen
import com.cloudpulse.music.ui.home.ListeningStatsCard
import com.cloudpulse.music.ui.library.AlbumCollectionView
import com.cloudpulse.music.ui.library.AlbumDuplicateCleanupDialog
import com.cloudpulse.music.ui.library.ArtistCollectionView
import com.cloudpulse.music.ui.library.ArtistDetailContent
import com.cloudpulse.music.ui.player.FullPlayerScreen
import com.cloudpulse.music.ui.player.MiniPlayerBar
import com.cloudpulse.music.ui.player.PlaybackSpeedBottomSheet
import com.cloudpulse.music.ui.player.QueueBottomSheet
import com.cloudpulse.music.ui.player.LocalEditTrackAction
import com.cloudpulse.music.ui.player.TrackMetadataEditorDialog
import androidx.compose.runtime.CompositionLocalProvider
import com.cloudpulse.music.ui.player.SleepTimerBottomSheet
import com.cloudpulse.music.ui.player.TrackArtworkBox
import com.cloudpulse.music.ui.player.TvRemoteControlDialog
import com.cloudpulse.music.ui.player.formatDurationMs
import com.cloudpulse.music.ui.playlist.AddToPlaylistBottomSheet
import com.cloudpulse.music.ui.playlist.PlaylistCollectionView
import com.cloudpulse.music.ui.playlist.PlaylistDetailContent
import com.cloudpulse.music.ui.playlist.PlaylistEditorDialog
import com.cloudpulse.music.ui.settings.AboutDonateSheet
import com.cloudpulse.music.ui.settings.AiApiConfigDialog
import com.cloudpulse.music.ui.settings.AudioProSettingsCard
import com.cloudpulse.music.ui.settings.BackupRestoreCard
import com.cloudpulse.music.ui.settings.CloudAuthDialog
import com.cloudpulse.music.ui.settings.CloudSyncCard
import com.cloudpulse.music.ui.settings.FingerprintConfigDialog
import com.cloudpulse.music.ui.settings.LinkTvPairingDialog
import com.cloudpulse.music.ui.settings.SyncPassphraseDialog
import com.cloudpulse.music.ui.settings.ThemeSettingsCard
import com.cloudpulse.music.ui.update.AppUpdateDialog
import com.cloudpulse.music.update.AppReleaseInfo
import com.cloudpulse.music.update.AppUpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AppTab(val label: String, val icon: ImageVector) {
  HOME("Trang chủ", Icons.Rounded.Home),
  LIBRARY("Thư viện", Icons.Rounded.LibraryMusic),
  SOURCES("Nguồn Cloud", Icons.Rounded.CloudQueue),
  SETTINGS("Cài đặt", Icons.Rounded.Settings)
}

private enum class LibraryFilter {
  TRACKS,
  ALBUMS,
  ARTISTS,
  PLAYLISTS,
  OFFLINE,
  YOUTUBE
}

private data class RenameAlbumRequest(
  val currentName: String,
  val savedSourceId: String?
)

private sealed class CopyDriveTarget {
  abstract val displayTitle: String
  data class SingleSource(val source: SavedSourceEntity) : CopyDriveTarget() {
    override val displayTitle: String get() = source.displayName
  }
  data class OriginGroup(val group: SourceOriginGroup) : CopyDriveTarget() {
    override val displayTitle: String get() = "${group.originLabel} (${group.sources.size} album)"
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudPulseApp(appContainer: AppContainer) {
  val context = LocalContext.current
  val libraryRepo = appContainer.libraryRepository
  val playlistRepo = appContainer.playlistRepository
  val lyricsRepo = appContainer.lyricsRepository
  val aiLyricsService = appContainer.aiLyricsService
  val audioFingerprintService = appContainer.audioFingerprintService
  val offlineDownloadManager = appContainer.offlineDownloadManager
  val audioEqController = appContainer.audioEqController
  val cloudSyncManager = appContainer.cloudSyncManager
  val tvPairingManager = appContainer.tvPairingManager
  val tvRemoteCastManager = appContainer.tvRemoteCastManager
  val libraryBackupManager = appContainer.libraryBackupManager
  val playbackPreferences = appContainer.playbackPreferences
  val playbackController = appContainer.playbackController
  val googleDriveProvider = appContainer.googleDriveProvider
  val multiHostCloudProvider = appContainer.multiHostCloudProvider
  val megaPublicProvider = appContainer.megaPublicProvider
  val youTubeProvider = appContainer.youTubeProvider
  val appUpdateManager = appContainer.appUpdateManager
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  var selectedTab by rememberSaveable { mutableStateOf(AppTab.HOME) }
  var showFullPlayer by rememberSaveable { mutableStateOf(false) }
  var showEqualizerScreen by rememberSaveable { mutableStateOf(false) }
  var showQueueSheet by rememberSaveable { mutableStateOf(false) }
  var showSpeedSheet by rememberSaveable { mutableStateOf(false) }
  var showSleepTimerSheet by rememberSaveable { mutableStateOf(false) }
  var showAboutDonateSheet by rememberSaveable { mutableStateOf(false) }
  var showAiConfigDialog by rememberSaveable { mutableStateOf(false) }
  var showFingerprintConfigDialog by rememberSaveable { mutableStateOf(false) }
  var showCloudAuthDialog by rememberSaveable { mutableStateOf(false) }
  var showSyncPassphraseDialog by rememberSaveable { mutableStateOf(false) }
  var showLinkTvDialog by rememberSaveable { mutableStateOf(false) }
  var isLinkingTv by remember { mutableStateOf(false) }
  var linkTvError by remember { mutableStateOf<String?>(null) }
  var showTvRemoteDialog by rememberSaveable { mutableStateOf(false) }
  var isTvCastBusy by remember { mutableStateOf(false) }
  var tvCastTitle by rememberSaveable { mutableStateOf("") }
  var tvCastStatus by remember { mutableStateOf<String?>(null) }
  var aiKeyConfigured by remember { mutableStateOf(aiLyricsService.isConfigured()) }
  var aiMaskedKey by remember { mutableStateOf(aiLyricsService.getMaskedApiKey()) }
  var fingerprintConfigured by remember { mutableStateOf(audioFingerprintService.isConfigured()) }
  var fingerprintSummary by remember { mutableStateOf(audioFingerprintService.getStatusSummary()) }
  var showClearOfflineDialog by rememberSaveable { mutableStateOf(false) }
  var showAddUrlDialog by rememberSaveable { mutableStateOf(false) }
  var showFshareVipDialog by rememberSaveable { mutableStateOf(false) }
  var fshareVipEmail by remember { mutableStateOf(multiHostCloudProvider.getFshareCredentials()?.email) }
  var showOAuthGuideDialog by rememberSaveable { mutableStateOf(false) }
  var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
  var editingPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
  var pendingDeletePlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
  var addToPlaylistTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
  var activeDriveAccountId by rememberSaveable { mutableStateOf<String?>(null) }
  var isCompletingDriveAuth by remember { mutableStateOf(false) }
  var searchQuery by rememberSaveable { mutableStateOf("") }
  var libraryFilter by rememberSaveable { mutableStateOf(LibraryFilter.TRACKS) }
  var albumSortOption by rememberSaveable { mutableStateOf(AlbumSortOption.NAME_ASC) }
  var isAlbumGridView by rememberSaveable { mutableStateOf(true) }
  var selectedAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
  var selectedArtistKey by rememberSaveable { mutableStateOf<String?>(null) }
  var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
  var renameAlbumRequest by remember { mutableStateOf<RenameAlbumRequest?>(null) }
  var pendingDeleteAlbum by remember { mutableStateOf<AlbumGroup?>(null) }
  var pendingDeleteAlbumsBatch by remember { mutableStateOf<List<AlbumGroup>>(emptyList()) }
  var pendingDuplicateCleanup by remember { mutableStateOf<Pair<LibraryDuplicateSummary, String?>?>(null) }
  var pendingDeleteSource by remember { mutableStateOf<SavedSourceEntity?>(null) }
  var pendingDeleteSourcesBatch by remember { mutableStateOf<List<SavedSourceEntity>>(emptyList()) }
  var pendingDeleteOriginGroup by remember { mutableStateOf<SourceOriginGroup?>(null) }
  var pendingCopyDriveTarget by remember { mutableStateOf<CopyDriveTarget?>(null) }
  var copyingDriveTitle by remember { mutableStateOf<String?>(null) }
  var copyingDriveProgress by remember { mutableStateOf<GoogleDriveProvider.DriveCopyProgress?>(null) }
  var copyDriveResultOutcome by remember { mutableStateOf<CopyToPersonalDriveOutcome?>(null) }
  var copyDriveResultError by remember { mutableStateOf<String?>(null) }
  var offlineCacheStats by remember { mutableStateOf(OfflineCacheStats()) }
  var isBackupBusy by remember { mutableStateOf(false) }
  var editingTrack by remember { mutableStateOf<TrackEntity?>(null) }
  var isSavingMetadata by remember { mutableStateOf(false) }
  var rescanningSourceId by remember { mutableStateOf<String?>(null) }
  var isRescanningAlbum by remember { mutableStateOf(false) }
  var isRescanningAll by remember { mutableStateOf(false) }
  var rescanAllProgressText by remember { mutableStateOf<String?>(null) }
  var rescanAllSummary by remember { mutableStateOf<RescanAllSummary?>(null) }
  var editingBrokenSource by remember { mutableStateOf<SavedSourceEntity?>(null) }
  var importingSharedUrlLabel by remember { mutableStateOf<String?>(null) }
  val pendingSharedUrl by appContainer.pendingSharedUrl.collectAsStateWithLifecycle()

  LaunchedEffect(pendingSharedUrl) {
    val sharedUrl = pendingSharedUrl ?: return@LaunchedEffect
    appContainer.consumePendingSharedUrl()
    val preview = ShareLinkResolver.resolve(sharedUrl).getOrNull()
    importingSharedUrlLabel = when (preview?.source) {
      ShareLinkSource.YOUTUBE_PLAYLIST -> "Đang nhập Playlist YouTube..."
      ShareLinkSource.YOUTUBE_VIDEO -> "Đang lấy âm thanh YouTube chất lượng cao nhất..."
      else -> "Đang xử lý liên kết chia sẻ..."
    }
    libraryRepo.addSharedLinkOrFolder(
      rawUrl = sharedUrl,
      customTitle = "",
      customArtist = "",
      googleDriveProvider = googleDriveProvider,
      multiHostCloudProvider = multiHostCloudProvider,
      megaPublicProvider = megaPublicProvider,
      youTubeProvider = youTubeProvider
    ).onSuccess { outcome ->
      importingSharedUrlLabel = null
      if (outcome.tracks.isNotEmpty() && outcome.autoPlay) {
        playbackController.playTracks(outcome.tracks, 0)
        if (!outcome.isFolder) {
          showFullPlayer = true
        }
      }
      if (outcome.isFolder) {
        selectedTab = AppTab.LIBRARY
        libraryFilter = LibraryFilter.ALBUMS
        selectedAlbumKey = if (outcome.albumCount == 1) outcome.sourceTitle.trim().lowercase() else null
      }
      val msg = outcome.notice?.let { "\"${outcome.sourceTitle}\" — $it" }
        ?: "Đã thêm và phát \"${outcome.sourceTitle}\" (${outcome.providerName})"
      snackbarHostState.showSnackbar(msg)
    }.onFailure { err ->
      importingSharedUrlLabel = null
      snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể mở liên kết được chia sẻ")
    }
  }

  fun refreshLocalSecretSummaries() {
    aiKeyConfigured = aiLyricsService.isConfigured()
    aiMaskedKey = aiLyricsService.getMaskedApiKey()
    fingerprintConfigured = audioFingerprintService.isConfigured()
    fingerprintSummary = audioFingerprintService.getStatusSummary()
    fshareVipEmail = multiHostCloudProvider.getFshareCredentials()?.email
  }

  fun triggerCloudSyncWithAutoScan(prefixNotice: String? = null) {
    scope.launch {
      cloudSyncManager.syncNow()
        .onSuccess { summary ->
          refreshLocalSecretSummaries()
          if (summary.removedTrackIds.isNotEmpty()) {
            playbackController.removeTracksFromQueue(summary.removedTrackIds)
            offlineCacheStats = offlineDownloadManager.calculateCacheStats()
          }
          var scannedMsg = ""
          if (summary.unscannedSourcesCount > 0) {
            val pendingSources = cloudSyncManager.findUnscannedSyncedSources()
            if (pendingSources.isNotEmpty()) {
              val (scannedCount, addedTracks) = libraryRepo.materializeUnscannedSyncedSources(
                sources = pendingSources,
                googleDriveProvider = googleDriveProvider,
                multiHostCloudProvider = multiHostCloudProvider,
                megaPublicProvider = megaPublicProvider,
                youTubeProvider = youTubeProvider
              )
              if (scannedCount > 0) {
                scannedMsg = " • Đã tự quét $scannedCount nguồn mới ($addedTracks bài)"
                cloudSyncManager.pushLightweightTracksIndexIfSignedIn()
              }
            }
          }
          val secretPart = if (summary.syncedSecretsCount > 0) " • ${summary.syncedSecretsCount} Key E2E" else ""
          val cleanedPart = if (summary.removedTrackIds.isNotEmpty()) " • Dọn ${summary.removedTrackIds.size} bài đã xóa" else ""
          val baseMsg = "Đồng bộ xong: đẩy ${summary.pushedCount} • kéo ${summary.pulledCount}$secretPart$cleanedPart$scannedMsg"
          snackbarHostState.showSnackbar(
            if (!prefixNotice.isNullOrBlank()) "$prefixNotice — $baseMsg" else baseMsg
          )
        }
        .onFailure { err ->
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Đồng bộ thất bại")
        }
    }
  }

  fun triggerLibraryReconcile() {
    scope.launch {
      cloudSyncManager.reconcileLibraryWithCloud()
        .onSuccess { summary ->
          refreshLocalSecretSummaries()
          if (summary.removedTrackIds.isNotEmpty()) {
            playbackController.removeTracksFromQueue(summary.removedTrackIds)
            offlineCacheStats = offlineDownloadManager.calculateCacheStats()
          }
          var scannedMsg = ""
          if (summary.unscannedSourcesCount > 0) {
            val pendingSources = cloudSyncManager.findUnscannedSyncedSources()
            if (pendingSources.isNotEmpty()) {
              val (scannedCount, addedTracks) = libraryRepo.materializeUnscannedSyncedSources(
                sources = pendingSources,
                googleDriveProvider = googleDriveProvider,
                multiHostCloudProvider = multiHostCloudProvider,
                megaPublicProvider = megaPublicProvider,
                youTubeProvider = youTubeProvider
              )
              if (scannedCount > 0) {
                scannedMsg = " • Quét $scannedCount nguồn mới ($addedTracks bài)"
                cloudSyncManager.pushLightweightTracksIndexIfSignedIn()
              }
            }
          }
          snackbarHostState.showSnackbar(
            "Dọn sạch xong: ${summary.activeSourcesCount} nguồn hoạt động • " +
              "Xóa ${summary.removedStaleSourcesCount} nguồn cũ, ${summary.removedOrphanTracksCount} bài mồ côi$scannedMsg"
          )
        }
        .onFailure { err ->
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Đối chiếu & dọn sạch thư viện thất bại")
        }
    }
  }

  LaunchedEffect(Unit) {
    playbackController.connect()
    appUpdateManager.checkForUpdates(silent = true)
  }

  val playbackState by playbackController.uiState.collectAsStateWithLifecycle()
  val eqState by audioEqController.state.collectAsStateWithLifecycle()
  val cloudSyncState by cloudSyncManager.state.collectAsStateWithLifecycle()
  val themeMode by playbackPreferences.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
  val driveQuotaBypassEnabled by playbackPreferences.driveQuotaBypassEnabledFlow.collectAsStateWithLifecycle(initialValue = false)
  val hideLyricsRenameSuggestion by playbackPreferences.hideLyricsRenameSuggestionFlow.collectAsStateWithLifecycle(initialValue = false)
  val hideDuplicateBanner by playbackPreferences.hideDuplicateBannerFlow.collectAsStateWithLifecycle(initialValue = false)
  LaunchedEffect(driveQuotaBypassEnabled) {
    googleDriveProvider.setQuotaBypassEnabled(driveQuotaBypassEnabled)
  }
  val dynamicColor by playbackPreferences.dynamicColorFlow.collectAsStateWithLifecycle(initialValue = true)
  val audioProSettings by playbackPreferences.audioProSettingsFlow.collectAsStateWithLifecycle(initialValue = AudioProSettings())
  val updateState by appUpdateManager.state.collectAsStateWithLifecycle()
  val pendingOAuthUri by googleDriveProvider.pendingRedirectUri.collectAsStateWithLifecycle()

  val allTracks by libraryRepo.observeAllTracks().collectAsStateWithLifecycle(initialValue = emptyList())
  val recentTracks by libraryRepo.observeRecentlyPlayed().collectAsStateWithLifecycle(initialValue = emptyList())
  val favoriteTracks by playlistRepo.observeFavoriteTracks().collectAsStateWithLifecycle(initialValue = emptyList())
  val playlistSummaries by playlistRepo.observePlaylistSummaries().collectAsStateWithLifecycle(initialValue = emptyList())
  val savedSources by libraryRepo.observeSavedSources().collectAsStateWithLifecycle(initialValue = emptyList())
  val cloudAccounts by libraryRepo.observeCloudAccounts().collectAsStateWithLifecycle(initialValue = emptyList())
  val trackCount by libraryRepo.observeTrackCount().collectAsStateWithLifecycle(initialValue = 0)
  val downloadedCount by libraryRepo.observeDownloadedCount().collectAsStateWithLifecycle(initialValue = 0)
  val offlineCachedCount by offlineDownloadManager.observeOfflineCachedCount().collectAsStateWithLifecycle(initialValue = 0)
  val sourceCount by libraryRepo.observeSourceCount().collectAsStateWithLifecycle(initialValue = 0)
  val playlistCount by libraryRepo.observePlaylistCount().collectAsStateWithLifecycle(initialValue = 0)

  LaunchedEffect(offlineCachedCount, selectedTab) {
    if (selectedTab == AppTab.SETTINGS) {
      offlineCacheStats = offlineDownloadManager.calculateCacheStats()
    }
  }

  val driveAccounts = remember(cloudAccounts) {
    cloudAccounts.filter { it.provider == CloudProviderType.GOOGLE_DRIVE.dbValue }
  }
  val listeningStats = remember(allTracks) {
    ListeningStatsCalculator.compute(allTracks)
  }
  val activeDriveAccount = remember(driveAccounts, activeDriveAccountId) {
    activeDriveAccountId?.let { id -> driveAccounts.firstOrNull { it.id == id } }
  }

  // Handle Google Drive OAuth 2.0 PKCE redirect callback
  LaunchedEffect(pendingOAuthUri) {
    val uri = pendingOAuthUri ?: return@LaunchedEffect
    googleDriveProvider.clearPendingRedirect()
    isCompletingDriveAuth = true
    googleDriveProvider.completeOAuthSignIn(uri)
      .onSuccess { account ->
        selectedTab = AppTab.SOURCES
        activeDriveAccountId = account.id
        snackbarHostState.showSnackbar("Đã kết nối Google Drive: ${account.accountLabel}")
      }
      .onFailure { err ->
        snackbarHostState.showSnackbar(err.localizedMessage ?: "Đăng nhập Google Drive thất bại")
      }
    isCompletingDriveAuth = false
  }

  // Auto-open installer right after APK passes SHA-256 verification, and notify when already up to date
  LaunchedEffect(updateState) {
    when (val current = updateState) {
      is AppUpdateState.ReadyToInstall -> {
        appUpdateManager.launchInstaller(context, current.release, current.apkFile)
      }
      is AppUpdateState.UpToDate -> {
        snackbarHostState.showSnackbar(
          "Bạn đang dùng phiên bản mới nhất (v${current.currentVersionName})"
        )
      }
      else -> Unit
    }
  }

  val filteredTracks = remember(allTracks, searchQuery) {
    if (searchQuery.isBlank()) allTracks
    else {
      val q = searchQuery.trim().lowercase()
      allTracks.filter {
        it.title.lowercase().contains(q) ||
          it.artist.lowercase().contains(q) ||
          it.album.lowercase().contains(q)
      }
    }
  }

  val albums = remember(filteredTracks) {
    AlbumGrouper.groupTracks(filteredTracks)
  }

  val artists = remember(filteredTracks) {
    ArtistGrouper.groupTracks(filteredTracks)
  }

  LaunchedEffect(playbackState.errorMessage) {
    playbackState.errorMessage?.let { msg ->
      snackbarHostState.showSnackbar(msg)
      playbackController.clearError()
    }
  }

  val googleDriveAuthLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartIntentSenderForResult()
  ) { activityResult ->
    if (activityResult.resultCode != Activity.RESULT_OK) {
      isCompletingDriveAuth = false
      scope.launch {
        snackbarHostState.showSnackbar("Bạn đã hủy cấp quyền Google Drive")
      }
      return@rememberLauncherForActivityResult
    }
    scope.launch {
      isCompletingDriveAuth = true
      googleDriveProvider.completeNativeAuthorizationResult(activityResult.data)
        .onSuccess { account ->
          selectedTab = AppTab.SOURCES
          activeDriveAccountId = account.id
          snackbarHostState.showSnackbar("Đã kết nối Google Drive: ${account.accountLabel}")
        }
        .onFailure { err ->
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Đăng nhập Google Drive thất bại")
        }
      isCompletingDriveAuth = false
    }
  }

  fun startNativeDriveAuthForEmail(chosenEmail: String?) {
    scope.launch {
      isCompletingDriveAuth = true
      googleDriveProvider.requestNativeGoogleSignIn(chosenEmail)
        .onSuccess { outcome ->
          when (outcome) {
            is NativeDriveAuthOutcome.NeedsConsent -> {
              googleDriveAuthLauncher.launch(
                IntentSenderRequest.Builder(outcome.intentSender).build()
              )
            }
            is NativeDriveAuthOutcome.Authorized -> {
              isCompletingDriveAuth = false
              selectedTab = AppTab.SOURCES
              activeDriveAccountId = outcome.account.id
              snackbarHostState.showSnackbar(
                "Đã kết nối Google Drive: ${outcome.account.accountLabel}"
              )
            }
          }
        }
        .onFailure { err ->
          isCompletingDriveAuth = false
          snackbarHostState.showSnackbar(
            err.localizedMessage ?: "Không thể kết nối Google Drive"
          )
        }
    }
  }

  val googleAccountPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult()
  ) { result ->
    if (result.resultCode != Activity.RESULT_OK) {
      isCompletingDriveAuth = false
      return@rememberLauncherForActivityResult
    }
    val chosenEmail = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
    startNativeDriveAuthForEmail(chosenEmail)
  }

  val notificationPermLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission()
  ) { /* User decision handled silently */ }

  LaunchedEffect(Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  val audioPermLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) {
      scope.launch {
        libraryRepo.scanLocalAudio()
          .onSuccess { count ->
            snackbarHostState.showSnackbar("Đã quét xong $count bài hát trên máy")
          }
          .onFailure { err ->
            snackbarHostState.showSnackbar("Lỗi quét nhạc: ${err.localizedMessage}")
          }
      }
    } else {
      scope.launch {
        snackbarHostState.showSnackbar("Cần quyền đọc âm thanh để quét nhạc trong máy")
      }
    }
  }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json")
  ) { uri ->
    if (uri != null) {
      scope.launch {
        isBackupBusy = true
        libraryBackupManager.exportToUri(uri)
          .onSuccess { stats ->
            snackbarHostState.showSnackbar(
              "Đã sao lưu: ${stats.tracksCount} bài, ${stats.playlistsCount} playlist, ${stats.lyricsCount} lời, ${stats.eqPresetsCount} EQ"
            )
          }
          .onFailure { err ->
            snackbarHostState.showSnackbar("Lỗi xuất sao lưu: ${err.localizedMessage}")
          }
        isBackupBusy = false
      }
    }
  }

  val importBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      scope.launch {
        isBackupBusy = true
        libraryBackupManager.importFromUri(uri)
          .onSuccess { stats ->
            snackbarHostState.showSnackbar(
              "Đã khôi phục: ${stats.tracksCount} bài, ${stats.playlistsCount} playlist, ${stats.lyricsCount} lời, ${stats.eqPresetsCount} EQ"
            )
          }
          .onFailure { err ->
            snackbarHostState.showSnackbar("Lỗi nhập sao lưu: ${err.localizedMessage}")
          }
        isBackupBusy = false
      }
    }
  }

  fun requestLocalScan() {
    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      Manifest.permission.READ_MEDIA_AUDIO
    } else {
      Manifest.permission.READ_EXTERNAL_STORAGE
    }
    audioPermLauncher.launch(perm)
  }

  val isViewingLibraryDetail = selectedTab == AppTab.LIBRARY && (
    (libraryFilter == LibraryFilter.ALBUMS && selectedAlbumKey != null && albums.any { it.key == selectedAlbumKey }) ||
      (libraryFilter == LibraryFilter.ARTISTS && selectedArtistKey != null && artists.any { it.key == selectedArtistKey }) ||
      (libraryFilter == LibraryFilter.PLAYLISTS && selectedPlaylistId != null && (
        selectedPlaylistId == PlaylistRepository.SMART_FAVORITES_ID ||
          playlistSummaries.any { it.playlist.id == selectedPlaylistId }
        ))
    )

  Box(modifier = Modifier.fillMaxSize()) {
   CompositionLocalProvider(LocalEditTrackAction provides { track -> editingTrack = track }) {
    Scaffold(
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      topBar = {
        if (!isViewingLibraryDetail) {
          TopAppBar(
            title = {
              Text(
                text = when (selectedTab) {
                  AppTab.HOME -> "Music-C"
                  AppTab.LIBRARY -> "Thư viện nhạc"
                  AppTab.SOURCES -> "Nguồn Cloud & Link"
                  AppTab.SETTINGS -> "Cài đặt"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
              )
            },
            actions = {
              if (selectedTab != AppTab.SETTINGS) {
                IconButton(onClick = { showAddUrlDialog = true }) {
                  Icon(
                    imageVector = Icons.Rounded.AddLink,
                    contentDescription = "Thêm link YouTube / Cloud",
                    tint = MaterialTheme.colorScheme.primary
                  )
                }
              }
            },
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.background,
              titleContentColor = MaterialTheme.colorScheme.onBackground
            )
          )
        }
      },
      bottomBar = {
        Column {
          if (playbackState.hasActiveTrack) {
            MiniPlayerBar(
              state = playbackState,
              onExpandClick = { showFullPlayer = true },
              onTogglePlayPause = playbackController::togglePlayPause,
              onSkipNext = playbackController::skipToNext,
              onSkipPrevious = playbackController::skipToPrevious,
              positionMsFlow = playbackController.positionMsFlow
            )
          }
          NavigationBar {
            AppTab.entries.forEach { tab ->
              NavigationBarItem(
                selected = selectedTab == tab,
                onClick = { selectedTab = tab },
                icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                label = { Text(tab.label) }
              )
            }
          }
        }
      }
    ) { innerPadding ->
      when (selectedTab) {
        AppTab.HOME -> HomeTab(
          innerPadding = innerPadding,
          trackCount = trackCount,
          downloadedCount = downloadedCount,
          sourceCount = sourceCount,
          playlistCount = playlistCount,
          listeningStats = listeningStats,
          recentTracks = recentTracks,
          activeTrackId = playbackState.currentTrack?.trackId,
          onScanLocal = ::requestLocalScan,
          onAddDirectUrl = { showAddUrlDialog = true },
          onSeedDemoStreams = {
            scope.launch {
              val added = libraryRepo.seedDemoStreams()
              snackbarHostState.showSnackbar("Đã nạp $added bài mẫu HTTPS. Chạm vào bài hát để nghe thử!")
            }
          },
          onPlayTrack = { list, index -> playbackController.playTracks(list, index) },
          onPlayNext = { track ->
            playbackController.playNext(track)
            scope.launch { snackbarHostState.showSnackbar("Đã đưa \"${track.title}\" lên phát kế tiếp") }
          },
          onAddToQueue = { track ->
            playbackController.addToQueue(track)
            scope.launch { snackbarHostState.showSnackbar("Đã thêm \"${track.title}\" vào hàng đợi") }
          },
          onAddToPlaylist = { track -> addToPlaylistTarget = track.id to track.title },
          onOpenTracks = {
            selectedTab = AppTab.LIBRARY
            libraryFilter = LibraryFilter.TRACKS
          },
          onOpenOffline = {
            selectedTab = AppTab.LIBRARY
            libraryFilter = LibraryFilter.OFFLINE
          },
          onOpenSources = {
            selectedTab = AppTab.SOURCES
          },
          onOpenFavorites = {
            selectedTab = AppTab.LIBRARY
            libraryFilter = LibraryFilter.PLAYLISTS
            selectedPlaylistId = PlaylistRepository.SMART_FAVORITES_ID
          },
          onOpenPlaylists = {
            selectedTab = AppTab.LIBRARY
            libraryFilter = LibraryFilter.PLAYLISTS
            selectedPlaylistId = null
          },
          onClearRecentlyPlayed = {
            scope.launch {
              libraryRepo.clearRecentlyPlayed()
              snackbarHostState.showSnackbar("Đã xóa lịch sử Nghe gần đây")
            }
          },
          onToggleFavorite = { track -> scope.launch { libraryRepo.toggleFavorite(track) } },
          onDownloadTrack = { track ->
            scope.launch {
              val queued = offlineDownloadManager.enqueueTrackDownload(track)
              snackbarHostState.showSnackbar(
                if (queued) "Đang tải Offline \"${track.title}\"..." else "Bài hát đã có sẵn trên máy"
              )
            }
          },
          onRemoveOfflineTrack = { track ->
            scope.launch {
              offlineDownloadManager.removeOfflineTrack(track)
              snackbarHostState.showSnackbar("Đã xóa bản Offline của \"${track.title}\"")
            }
          },
          onDeleteTrack = { track ->
            scope.launch {
              val removed = libraryRepo.deleteTrack(track.id)
              playbackController.removeTracksFromQueue(removed)
              snackbarHostState.showSnackbar("Đã xóa \"${track.title}\" khỏi thư viện")
            }
          }
        )

        AppTab.LIBRARY -> LibraryTab(
          innerPadding = innerPadding,
          searchQuery = searchQuery,
          onSearchQueryChange = { searchQuery = it },
          filter = libraryFilter,
          onFilterChange = { newFilter ->
            libraryFilter = newFilter
            if (newFilter != LibraryFilter.ALBUMS) selectedAlbumKey = null
            if (newFilter != LibraryFilter.ARTISTS) selectedArtistKey = null
            if (newFilter != LibraryFilter.PLAYLISTS) selectedPlaylistId = null
          },
          tracks = filteredTracks,
          albums = albums,
          artists = artists,
          favoriteTracks = favoriteTracks,
          playlistSummaries = playlistSummaries,
          playlistRepository = playlistRepo,
          albumSortOption = albumSortOption,
          onAlbumSortOptionChange = { albumSortOption = it },
          isAlbumGridView = isAlbumGridView,
          onToggleAlbumGridView = { isAlbumGridView = !isAlbumGridView },
          selectedAlbumKey = selectedAlbumKey,
          onSelectAlbum = { key -> selectedAlbumKey = key },
          selectedArtistKey = selectedArtistKey,
          onSelectArtist = { key -> selectedArtistKey = key },
          selectedPlaylistId = selectedPlaylistId,
          onSelectPlaylist = { id -> selectedPlaylistId = id },
          onCreatePlaylist = { showCreatePlaylistDialog = true },
          onRenamePlaylist = { pl -> editingPlaylist = pl },
          onDeletePlaylist = { pl -> pendingDeletePlaylist = pl },
          onDownloadTracksBatch = { label, batch ->
            scope.launch {
              val queued = offlineDownloadManager.enqueueAlbumDownload(batch)
              snackbarHostState.showSnackbar(
                if (queued > 0) "Đang tải Offline $queued bài trong \"$label\"..."
                else "Tất cả bài trong \"$label\" đã có sẵn Offline"
              )
            }
          },
          onJumpToAlbumFromArtist = { album ->
            selectedArtistKey = null
            libraryFilter = LibraryFilter.ALBUMS
            selectedAlbumKey = album.key
          },
          onRenameAlbum = { album ->
            renameAlbumRequest = RenameAlbumRequest(album.name, album.savedSourceId)
          },
          isRescanningAlbum = isRescanningAlbum,
          onRescanAlbum = { album ->
            if (!isRescanningAlbum) {
              scope.launch {
                isRescanningAlbum = true
                libraryRepo.rescanAlbum(
                  album = album,
                  googleDriveProvider = googleDriveProvider,
                  multiHostCloudProvider = multiHostCloudProvider,
                  megaPublicProvider = megaPublicProvider,
                  youTubeProvider = youTubeProvider
                ).onSuccess { outcome ->
                  val msg = if (outcome.newTracksAdded > 0) {
                    "Đã quét lại \"${album.name}\": cập nhật +${outcome.newTracksAdded} bài hát mới (tổng ${outcome.totalTracks} bài)"
                  } else {
                    "Album \"${album.name}\" đã đầy đủ (${outcome.totalTracks} bài), chưa có bài mới"
                  }
                  snackbarHostState.showSnackbar(msg)
                }.onFailure { err ->
                  snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể quét lại Album")
                }
                isRescanningAlbum = false
              }
            }
          },
          onDeleteAlbum = { album ->
            pendingDeleteAlbum = album
          },
          onDeleteAlbumsBatch = { selectedAlbums ->
            pendingDeleteAlbumsBatch = selectedAlbums
          },
          onCleanupAlbumDuplicates = { album ->
            val report = AlbumDuplicateFinder.findDuplicatesInAlbum(album)
            if (report != null) {
              pendingDuplicateCleanup = LibraryDuplicateSummary(listOf(report)) to album.name
            } else {
              scope.launch {
                snackbarHostState.showSnackbar("Album \"${album.name}\" không có bài trùng")
              }
            }
          },
          onCleanupAllAlbumDuplicates = {
            val summary = AlbumDuplicateFinder.findDuplicatesAcrossAlbums(albums)
            if (summary.hasDuplicates) {
              pendingDuplicateCleanup = summary to null
            } else {
              scope.launch {
                snackbarHostState.showSnackbar("Không phát hiện bài trùng trong các Album")
              }
            }
          },
          hideDuplicateBanner = hideDuplicateBanner,
          onHideDuplicateBannerForever = {
            scope.launch {
              playbackPreferences.saveHideDuplicateBanner(true)
              snackbarHostState.showSnackbar("Đã ẩn thanh gợi ý lọc trùng (bật lại trong Cài đặt)")
            }
          },
          onDownloadAlbum = { album ->
            scope.launch {
              val queued = offlineDownloadManager.enqueueAlbumDownload(album.tracks)
              snackbarHostState.showSnackbar(
                if (queued > 0) "Đang tải Offline $queued bài hát trong Album \"${album.name}\"..."
                else "Tất cả bài hát trong Album \"${album.name}\" đã có sẵn Offline"
              )
            }
          },
          onCancelDownloadAlbum = { album ->
            scope.launch {
              val cancelled = offlineDownloadManager.cancelAlbumDownload(album.tracks)
              snackbarHostState.showSnackbar(
                if (cancelled > 0) "Đã dừng tải $cancelled bài trong Album \"${album.name}\""
                else "Album \"${album.name}\" không có tác vụ nào đang tải"
              )
            }
          },
          onRemoveOfflineAlbum = { album ->
            scope.launch {
              val removed = offlineDownloadManager.removeOfflineAlbum(album.tracks)
              offlineCacheStats = offlineDownloadManager.calculateCacheStats()
              snackbarHostState.showSnackbar(
                if (removed > 0) "Đã xóa file Offline của $removed bài trong Album \"${album.name}\""
                else "Album \"${album.name}\" chưa có file Offline nào"
              )
            }
          },
          activeTrackId = playbackState.currentTrack?.trackId,
          onScanLocal = ::requestLocalScan,
          onAddDirectUrl = { showAddUrlDialog = true },
          onPlayTrack = { list, index -> playbackController.playTracks(list, index) },
          onPlayNext = { track ->
            playbackController.playNext(track)
            scope.launch { snackbarHostState.showSnackbar("Đã đưa \"${track.title}\" lên phát kế tiếp") }
          },
          onAddToQueue = { track ->
            playbackController.addToQueue(track)
            scope.launch { snackbarHostState.showSnackbar("Đã thêm \"${track.title}\" vào hàng đợi") }
          },
          onAddToPlaylist = { track -> addToPlaylistTarget = track.id to track.title },
          onToggleFavorite = { track -> scope.launch { libraryRepo.toggleFavorite(track) } },
          onDownloadTrack = { track ->
            scope.launch {
              val queued = offlineDownloadManager.enqueueTrackDownload(track)
              snackbarHostState.showSnackbar(
                if (queued) "Đang tải Offline \"${track.title}\"..." else "Bài hát đã có sẵn trên máy"
              )
            }
          },
          onRemoveOfflineTrack = { track ->
            scope.launch {
              offlineDownloadManager.removeOfflineTrack(track)
              snackbarHostState.showSnackbar("Đã xóa bản Offline của \"${track.title}\"")
            }
          },
          onDeleteTrack = { track ->
            scope.launch {
              val removed = libraryRepo.deleteTrack(track.id)
              playbackController.removeTracksFromQueue(removed)
              snackbarHostState.showSnackbar("Đã xóa \"${track.title}\" khỏi thư viện")
            }
          }
        )

        AppTab.SOURCES -> SourcesTab(
          innerPadding = innerPadding,
          sources = savedSources,
          driveAccounts = driveAccounts,
          isDriveConfigured = googleDriveProvider.isPlayServicesAvailable() || googleDriveProvider.isConfigured,
          isConnectingDrive = isCompletingDriveAuth,
          onConnectGoogleDrive = {
            if (googleDriveProvider.isPlayServicesAvailable()) {
              runCatching {
                googleAccountPickerLauncher.launch(googleDriveProvider.buildGoogleAccountPickerIntent())
              }.onFailure {
                // Fallback directly if OEM blocks AccountManager picker
                startNativeDriveAuthForEmail(null)
              }
            } else if (!googleDriveProvider.isConfigured) {
              showOAuthGuideDialog = true
            } else {
              googleDriveProvider.launchOAuthSignIn(context).onFailure { err ->
                scope.launch {
                  snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể mở trình duyệt đăng nhập")
                }
              }
            }
          },
          onBrowseDriveAccount = { account ->
            if (!googleDriveProvider.hasValidStoredSession(account.id)) {
              scope.launch {
                snackbarHostState.showSnackbar("Phiên Google Drive đã hết hạn. Vui lòng kết nối lại tài khoản.")
              }
            } else {
              activeDriveAccountId = account.id
            }
          },
          onDisconnectDriveAccount = { account ->
            scope.launch {
              googleDriveProvider.disconnectAccount(account.id)
              if (activeDriveAccountId == account.id) activeDriveAccountId = null
              snackbarHostState.showSnackbar("Đã ngắt kết nối ${account.accountLabel}")
            }
          },
          onOpenFolderAlbum = { source ->
            selectedTab = AppTab.LIBRARY
            libraryFilter = LibraryFilter.ALBUMS
            selectedAlbumKey = source.displayName.trim().lowercase()
          },
          onRenameFolderSource = { source ->
            renameAlbumRequest = RenameAlbumRequest(source.displayName, source.id)
          },
          rescanningSourceId = rescanningSourceId,
          isRescanningAll = isRescanningAll,
          rescanAllProgressText = rescanAllProgressText,
          onRescanAllSources = {
            if (!isRescanningAll && rescanningSourceId == null) {
              scope.launch {
                isRescanningAll = true
                rescanAllProgressText = "Đang chuẩn bị quét lại toàn bộ nguồn Cloud..."
                val summary = libraryRepo.rescanAllSavedSources(
                  sources = savedSources,
                  googleDriveProvider = googleDriveProvider,
                  multiHostCloudProvider = multiHostCloudProvider,
                  megaPublicProvider = megaPublicProvider,
                  youTubeProvider = youTubeProvider,
                  onProgress = { current, total, name ->
                    rescanAllProgressText = "Đang quét ($current/$total): $name"
                  }
                )
                isRescanningAll = false
                rescanAllProgressText = null
                if (summary.totalSourcesScanned == 0) {
                  snackbarHostState.showSnackbar("Chưa có nguồn Cloud nào để quét lại.")
                } else if (summary.problematicItems.isEmpty()) {
                  val msg = if (summary.totalNewTracksAdded > 0) {
                    "Quét xong ${summary.totalSourcesScanned} nguồn: +${summary.totalNewTracksAdded} bài hát mới"
                  } else {
                    "Đã kiểm tra xong ${summary.totalSourcesScanned} nguồn — tất cả đều ổn định!"
                  }
                  snackbarHostState.showSnackbar(msg)
                } else {
                  rescanAllSummary = summary
                }
              }
            }
          },
          onRescanFolderSource = { source ->
            if (rescanningSourceId == null) {
              scope.launch {
                rescanningSourceId = source.id
                libraryRepo.rescanSavedSource(
                  source = source,
                  googleDriveProvider = googleDriveProvider,
                  multiHostCloudProvider = multiHostCloudProvider,
                  megaPublicProvider = megaPublicProvider,
                  youTubeProvider = youTubeProvider
                ).onSuccess { outcome ->
                  val msg = if (outcome.newTracksAdded > 0) {
                    "Đã quét lại \"${outcome.sourceName}\": +${outcome.newTracksAdded} bài hát mới (tổng ${outcome.totalTracks} bài)"
                  } else {
                    "Nguồn \"${outcome.sourceName}\" đã đầy đủ (${outcome.totalTracks} bài), chưa có bài mới"
                  }
                  snackbarHostState.showSnackbar(msg)
                }.onFailure { err ->
                  snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể quét lại nguồn này")
                }
                rescanningSourceId = null
              }
            }
          },
          onScanLocal = ::requestLocalScan,
          onAddDirectUrl = { showAddUrlDialog = true },
          onSeedDemoStreams = {
            scope.launch {
              val added = libraryRepo.seedDemoStreams()
              snackbarHostState.showSnackbar("Đã nạp $added link nhạc mẫu HTTPS")
            }
          },
          fshareVipEmail = fshareVipEmail,
          onOpenFshareVipConfig = { showFshareVipDialog = true },
          onDeleteSource = { source -> pendingDeleteSource = source },
          onDeleteSourcesBatch = { selectedSources -> pendingDeleteSourcesBatch = selectedSources },
          onDeleteOriginGroup = { group -> pendingDeleteOriginGroup = group },
          onCopySourceToPersonalDrive = { source ->
            if (copyingDriveTitle == null) {
              pendingCopyDriveTarget = CopyDriveTarget.SingleSource(source)
            }
          },
          onCopyOriginGroupToPersonalDrive = { group ->
            if (copyingDriveTitle == null) {
              pendingCopyDriveTarget = CopyDriveTarget.OriginGroup(group)
            }
          }
        )

        AppTab.SETTINGS -> SettingsTab(
          innerPadding = innerPadding,
          updateState = updateState,
          eqState = eqState,
          cloudSyncState = cloudSyncState,
          themeMode = themeMode,
          dynamicColor = dynamicColor,
          audioProSettings = audioProSettings,
          driveQuotaBypassEnabled = driveQuotaBypassEnabled,
          hideLyricsRenameSuggestion = hideLyricsRenameSuggestion,
          hideDuplicateBanner = hideDuplicateBanner,
          onToggleHideLyricsRenameSuggestion = { hidden ->
            scope.launch { playbackPreferences.saveHideLyricsRenameSuggestion(hidden) }
          },
          onToggleHideDuplicateBanner = { hidden ->
            scope.launch { playbackPreferences.saveHideDuplicateBanner(hidden) }
          },
          onToggleDriveQuotaBypass = { enabled ->
            scope.launch {
              googleDriveProvider.setQuotaBypassEnabled(enabled)
              playbackPreferences.saveDriveQuotaBypassEnabled(enabled)
              snackbarHostState.showSnackbar(
                if (enabled) {
                  "Đã bật Vượt giới hạn lượt tải Drive — hãy vào Nguồn Cloud ngắt kết nối và Đăng nhập lại Google Drive để cấp quyền ghi."
                } else {
                  "Đã tắt Vượt giới hạn lượt tải Google Drive (quay về chế độ chỉ đọc)."
                }
              )
            }
          },
          isBackupBusy = isBackupBusy,
          aiKeyConfigured = aiKeyConfigured,
          aiMaskedKey = aiMaskedKey,
          fingerprintConfigured = fingerprintConfigured,
          fingerprintSummary = fingerprintSummary,
          offlineCacheStats = offlineCacheStats,
          offlineCachedCount = offlineCachedCount,
          onCheckForUpdates = {
            scope.launch { appUpdateManager.checkForUpdates(silent = false) }
          },
          onStartUpdateDownload = { release ->
            scope.launch { appUpdateManager.downloadAndVerifyApk(release) }
          },
          onOpenCloudAuth = { showCloudAuthDialog = true },
          onSyncCloudNow = { triggerCloudSyncWithAutoScan() },
          onReconcileLibrary = { triggerLibraryReconcile() },
          onSignOutCloud = {
            scope.launch {
              cloudSyncManager.signOut()
              snackbarHostState.showSnackbar("Đã đăng xuất tài khoản đồng bộ")
            }
          },
          onToggleSyncTracksMetadata = { enabled ->
            scope.launch { cloudSyncManager.setSyncTracksMetadata(enabled) }
          },
          onToggleSyncLyrics = { enabled ->
            scope.launch { cloudSyncManager.setSyncLyricsEnabled(enabled) }
          },
          onOpenSyncPassphraseDialog = { showSyncPassphraseDialog = true },
          onOpenLinkTvDialog = {
            linkTvError = null
            showLinkTvDialog = true
          },
          onOpenTvPreview = {
            scope.launch { playbackPreferences.saveTvPreviewMode(true) }
          },
          onSelectThemeMode = { mode ->
            scope.launch { playbackPreferences.saveThemeMode(mode) }
          },
          onToggleDynamicColor = { enabled ->
            scope.launch { playbackPreferences.saveDynamicColor(enabled) }
          },
          onToggleSkipSilence = { enabled ->
            scope.launch { playbackPreferences.saveSkipSilence(enabled) }
          },
          onSelectCrossfadeSeconds = { seconds ->
            scope.launch { playbackPreferences.saveCrossfadeSeconds(seconds) }
          },
          onExportBackup = {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            exportBackupLauncher.launch("music_c_backup_$stamp.json")
          },
          onImportBackup = {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
          },
          onOpenAiConfig = { showAiConfigDialog = true },
          onOpenFingerprintConfig = { showFingerprintConfigDialog = true },
          onOpenEqualizer = { showEqualizerScreen = true },
          onRequestClearOfflineCache = { showClearOfflineDialog = true },
          onOpenAboutDonate = { showAboutDonateSheet = true }
        )
      }
    }

    if (activeDriveAccount != null) {
      GoogleDriveBrowserScreen(
        account = activeDriveAccount,
        googleDriveProvider = googleDriveProvider,
        libraryRepository = libraryRepo,
        onPlayTracks = { tracks, index ->
          playbackController.playTracks(tracks, index)
          scope.launch {
            snackbarHostState.showSnackbar("Đang phát thử \"${tracks[index].title}\" từ Google Drive")
          }
        },
        onFolderSaved = { firstAlbumName, albumCount, savedCount ->
          activeDriveAccountId = null
          selectedTab = AppTab.LIBRARY
          libraryFilter = LibraryFilter.ALBUMS
          selectedAlbumKey = if (albumCount == 1) firstAlbumName.trim().lowercase() else null
          scope.launch {
            val msg = if (albumCount > 1) {
              "Đã lưu $albumCount Album ($savedCount bài hát) từ Google Drive vào thư viện"
            } else {
              "Đã lưu Album \"$firstAlbumName\" ($savedCount bài hát) vào thư viện"
            }
            snackbarHostState.showSnackbar(msg)
          }
        },
        onShowMessage = { msg ->
          scope.launch { snackbarHostState.showSnackbar(msg) }
        },
        onClose = { activeDriveAccountId = null }
      )
    }

    if (showFullPlayer && playbackState.hasActiveTrack) {
      BackHandler { showFullPlayer = false }
      val activeTrackEntity = remember(allTracks, playbackState.currentTrack?.trackId) {
        val id = playbackState.currentTrack?.trackId
        if (id != null) allTracks.firstOrNull { it.id == id } else null
      }
      FullPlayerScreen(
        state = playbackState,
        lyricsRepository = lyricsRepo,
        aiLyricsService = aiLyricsService,
        aiKeyConfigured = aiKeyConfigured,
        fingerprintConfigured = fingerprintConfigured,
        eqEnabled = eqState.enabled,
        isFavorite = activeTrackEntity?.isFavorite == true,
        onToggleFavorite = activeTrackEntity?.let { entity ->
          {
            scope.launch { libraryRepo.toggleFavorite(entity) }
          }
        },
        signalPath = eqState.audioSignalPath,
        positionMsFlow = playbackController.positionMsFlow,
        onDismiss = { showFullPlayer = false },
        onTogglePlayPause = playbackController::togglePlayPause,
        onSkipPrevious = playbackController::skipToPrevious,
        onSkipNext = playbackController::skipToNext,
        onSeekTo = playbackController::seekTo,
        onSeekBy = playbackController::seekBy,
        onCycleRepeat = playbackController::cycleRepeatMode,
        onToggleShuffle = playbackController::toggleShuffle,
        onOpenEqualizer = { showEqualizerScreen = true },
        onOpenSpeedSheet = { showSpeedSheet = true },
        onOpenSleepTimerSheet = { showSleepTimerSheet = true },
        onOpenQueue = { showQueueSheet = true },
        onAddToPlaylist = { trackId, trackTitle -> addToPlaylistTarget = trackId to trackTitle },
        onOpenAiConfig = { showAiConfigDialog = true },
        onApplyTrackMetadata = { trackId, newTitle, newArtist ->
          scope.launch {
            val onlineArt = ArtworkExtractor.fetchOnlineArtworkUrl(
              okHttpClient = appContainer.okHttpClient,
              title = newTitle,
              artist = newArtist,
              durationMs = playbackState.durationMs
            )
            libraryRepo.updateTrackMetadata(trackId, newTitle, newArtist, onlineArt)
            val refreshed = libraryRepo.getTrackById(trackId)
            if (refreshed != null) {
              playbackController.updateTrackMetadataInQueue(refreshed)
            } else {
              playbackController.applyTrackMetadataOverride(
                trackId = trackId,
                title = newTitle,
                artist = newArtist,
                artworkUrl = onlineArt
              )
            }
          }
        },
        hideLyricsRenameSuggestion = hideLyricsRenameSuggestion,
        onHideLyricsRenameSuggestionForever = {
          scope.launch {
            playbackPreferences.saveHideLyricsRenameSuggestion(true)
            snackbarHostState.showSnackbar("Đã ẩn vĩnh viễn gợi ý đổi tên theo lời (bật lại trong Cài đặt)")
          }
        },
        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        onCastToTv = {
          if (!cloudSyncState.isSignedIn) {
            scope.launch {
              snackbarHostState.showSnackbar("Hãy đăng nhập Đồng bộ Đám mây (Cài đặt → Đồng bộ) để đẩy nhạc lên Android TV.")
            }
          } else {
            val activeItem = playbackState.currentTrack
            if (activeItem != null) {
              scope.launch {
                val tracksById = allTracks.associateBy { it.id }
                val queueEntities = playbackState.queue.mapNotNull { q -> tracksById[q.trackId] }
                val targetList = if (queueEntities.isNotEmpty()) {
                  queueEntities
                } else {
                  listOfNotNull(libraryRepo.getTrackById(activeItem.trackId))
                }
                val startIdx = targetList.indexOfFirst { it.id == activeItem.trackId }.coerceAtLeast(0)
                isTvCastBusy = true
                tvCastTitle = activeItem.title
                tvCastStatus = "Đang đẩy bài hát lên Android TV..."
                showTvRemoteDialog = true
                tvRemoteCastManager.pushPlaybackToTv(
                  tracks = targetList,
                  currentIndex = startIdx,
                  positionMs = playbackState.currentPositionMs
                ).onSuccess { pushedTitle ->
                  playbackController.pauseIfPlaying()
                  tvCastTitle = pushedTitle
                  tvCastStatus = "✓ Đã đẩy \"$pushedTitle\" sang Android TV!"
                }.onFailure { err ->
                  tvCastStatus = "⚠ ${err.localizedMessage ?: "Không đẩy được bài lên TV."}"
                }
                isTvCastBusy = false
              }
            }
          }
        },
        onEditTrackInfo = { trackId ->
          scope.launch {
            libraryRepo.getTrackById(trackId)?.let { editingTrack = it }
              ?: snackbarHostState.showSnackbar("Bài hát này không còn trong thư viện")
          }
        },
        onResolveTrackHeaderSource = { trackId ->
          val dbTrack = libraryRepo.getTrackById(trackId)
          if (dbTrack == null) {
            Triple(null, null, emptyMap())
          } else {
            val localPath = dbTrack.localFilePath?.takeIf { it.isNotBlank() }
              ?: if (dbTrack.provider == CloudProviderType.LOCAL.dbValue && !dbTrack.remoteFileId.startsWith("content://")) {
                dbTrack.remoteFileId.removePrefix("file://")
              } else null
            if (localPath != null) {
              Triple(localPath, null, emptyMap())
            } else if (dbTrack.provider == CloudProviderType.GOOGLE_DRIVE.dbValue && !dbTrack.cloudAccountId.isNullOrBlank()) {
              val stream = googleDriveProvider.resolveStreamRequest(dbTrack.cloudAccountId, dbTrack.remoteFileId).getOrNull()
              Triple(null, stream?.url, stream?.headers.orEmpty())
            } else if (dbTrack.remoteFileId.startsWith("${MultiHostUriCodec.SCHEME_ONEDRIVE_SHARE}://", ignoreCase = true)) {
              val parsed = MultiHostUriCodec.parseOneDriveShareUri(dbTrack.remoteFileId)
              val url = parsed?.let { (tok, item) -> multiHostCloudProvider.resolveOneDriveStreamUrl(tok, item).getOrNull() }
              Triple(null, url, emptyMap())
            } else if (dbTrack.remoteFileId.startsWith("${MultiHostUriCodec.SCHEME_MEDIAFIRE}://", ignoreCase = true)) {
              val qk = MultiHostUriCodec.parseMediaFireUri(dbTrack.remoteFileId)
              val url = qk?.let { multiHostCloudProvider.resolveMediaFireDirectUrl(it).getOrNull() }
              Triple(null, url, emptyMap())
            } else if (dbTrack.remoteFileId.startsWith("${MultiHostUriCodec.SCHEME_FSHARE}://", ignoreCase = true)) {
              val code = MultiHostUriCodec.parseFshareUri(dbTrack.remoteFileId)
              val url = code?.let { multiHostCloudProvider.resolveFshareVipStreamUrl(it).getOrNull() }
              Triple(null, url, emptyMap())
            } else {
              Triple(null, dbTrack.remoteFileId.takeIf { it.startsWith("http", ignoreCase = true) }, emptyMap())
            }
          }
        },
        onRecognizeTrackByAudio = { req ->
          val dbTrack = libraryRepo.getTrackById(req.trackId)
            ?: return@FullPlayerScreen Result.failure(IllegalStateException("Không tìm thấy bài hát trong thư viện."))

          // Priority 1: Shazam-style Acoustic Fingerprint (AudD / ACRCloud — ~1.5s, 99% accurate, 0 LLM tokens)
          if (audioFingerprintService.isConfigured()) {
            val fpClip = appContainer.audioSnippetExtractor.extractContinuousFingerprintClip(
              track = dbTrack,
              currentPositionMs = req.positionMs,
              durationMs = req.durationMs,
              attemptIndex = req.attemptIndex
            ).getOrNull()
            if (fpClip != null) {
              val fpHit = audioFingerprintService.identify(fpClip.bytes, fpClip.mimeType).getOrNull()
              if (fpHit != null && fpHit.isUsable) {
                val timeAt = formatDurationMs(fpClip.startPositionMs)
                return@FullPlayerScreen Result.success(
                  fpHit.copy(note = "${fpHit.note} • mốc $timeAt")
                )
              }
            }
          }

          // Priority 2: Gemini AI 2-window audio listening (Speech-to-Text + cumulative retries)
          if (!aiLyricsService.isConfigured()) {
            return@FullPlayerScreen Result.failure(
              IllegalStateException("Fingerprint không khớp bài này. Hãy bấm \"Nghe thêm đoạn khác\" hoặc nạp thêm Gemini API Key làm dự phòng.")
            )
          }
          val snippetResult = appContainer.audioSnippetExtractor.extractSnippet(
            track = dbTrack,
            currentPositionMs = req.positionMs,
            durationMs = req.durationMs,
            attemptIndex = req.attemptIndex
          )
          val snippet = snippetResult.getOrElse { return@FullPlayerScreen Result.failure(it) }
          val timeSummary = snippet.sampledPositionsMs.joinToString(" & ") { formatDurationMs(it) }
          aiLyricsService.identifySongFromAudioClip(
            audioBytes = snippet.bytes,
            mimeType = snippet.mimeType,
            hintTitle = dbTrack.title,
            hintArtist = dbTrack.artist,
            previousHeardLyrics = req.previousHeardLyrics,
            excludedGuesses = req.excludedGuesses,
            sampledTimeSummary = timeSummary,
            languageHint = req.languageHint
          )
        }
      )
    }

    if (showEqualizerScreen) {
      BackHandler { showEqualizerScreen = false }
      EqualizerScreen(
        audioEqController = audioEqController,
        onClose = { showEqualizerScreen = false },
        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
      )
    }

    if (showSpeedSheet) {
      PlaybackSpeedBottomSheet(
        currentSpeed = playbackState.playbackSpeed,
        onSelectSpeed = playbackController::setPlaybackSpeed,
        onDismiss = { showSpeedSheet = false }
      )
    }

    if (showSleepTimerSheet) {
      SleepTimerBottomSheet(
        state = playbackState.sleepTimer,
        onStartMinutes = { minutes ->
          playbackController.startSleepTimerMinutes(minutes)
          scope.launch { snackbarHostState.showSnackbar("Đã hẹn giờ tắt nhạc sau $minutes phút") }
        },
        onStartEndOfTrack = {
          playbackController.startSleepTimerEndOfTrack()
          scope.launch { snackbarHostState.showSnackbar("Nhạc sẽ tự dừng sau khi hết bài hiện tại") }
        },
        onCancelTimer = {
          playbackController.cancelSleepTimer()
          scope.launch { snackbarHostState.showSnackbar("Đã hủy hẹn giờ tắt nhạc") }
        },
        onDismiss = { showSleepTimerSheet = false }
      )
    }

    if (showAboutDonateSheet) {
      AboutDonateSheet(
        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        onDismiss = { showAboutDonateSheet = false }
      )
    }

    if (showAiConfigDialog) {
      AiApiConfigDialog(
        aiLyricsService = aiLyricsService,
        onConfigChanged = {
          aiKeyConfigured = aiLyricsService.isConfigured()
          aiMaskedKey = aiLyricsService.getMaskedApiKey()
          scope.launch { playbackPreferences.markSecretsUpdated() }
        },
        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        onDismiss = { showAiConfigDialog = false }
      )
    }

    if (showFingerprintConfigDialog) {
      FingerprintConfigDialog(
        fingerprintService = audioFingerprintService,
        onConfigChanged = {
          fingerprintConfigured = audioFingerprintService.isConfigured()
          fingerprintSummary = audioFingerprintService.getStatusSummary()
          scope.launch { playbackPreferences.markSecretsUpdated() }
        },
        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        onDismiss = { showFingerprintConfigDialog = false }
      )
    }

    if (showCloudAuthDialog) {
      CloudAuthDialog(
        isBusy = cloudSyncState.isAuthBusy,
        onSignIn = { email, password ->
          scope.launch {
            cloudSyncManager.signInWithEmail(email, password)
              .onSuccess {
                showCloudAuthDialog = false
                triggerCloudSyncWithAutoScan("Đăng nhập thành công")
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
                showCloudAuthDialog = false
                snackbarHostState.showSnackbar(msg)
                if (cloudSyncManager.state.value.isSignedIn) {
                  triggerCloudSyncWithAutoScan()
                }
              }
              .onFailure { err ->
                snackbarHostState.showSnackbar(err.localizedMessage ?: "Đăng ký thất bại")
              }
          }
        },
        onDismiss = { showCloudAuthDialog = false }
      )
    }

    if (showCreatePlaylistDialog) {
      PlaylistEditorDialog(
        dialogTitle = "Tạo Playlist mới",
        confirmLabel = "Tạo Playlist",
        onDismiss = { showCreatePlaylistDialog = false },
        onConfirm = { name, desc ->
          showCreatePlaylistDialog = false
          scope.launch {
            playlistRepo.createPlaylist(name, desc)
              .onSuccess { created ->
                snackbarHostState.showSnackbar("Đã tạo Playlist \"${created.name}\"")
              }
              .onFailure { err ->
                snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể tạo Playlist")
              }
          }
        }
      )
    }

    editingPlaylist?.let { pl ->
      PlaylistEditorDialog(
        dialogTitle = "Sửa Playlist",
        initialName = pl.name,
        initialDescription = pl.description.orEmpty(),
        confirmLabel = "Lưu thay đổi",
        onDismiss = { editingPlaylist = null },
        onConfirm = { name, desc ->
          editingPlaylist = null
          scope.launch {
            playlistRepo.renamePlaylist(pl.id, name, desc)
              .onSuccess { cleanName ->
                snackbarHostState.showSnackbar("Đã cập nhật Playlist \"$cleanName\"")
              }
              .onFailure { err ->
                snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể sửa Playlist")
              }
          }
        }
      )
    }

    pendingDeletePlaylist?.let { pl ->
      AlertDialog(
        onDismissRequest = { pendingDeletePlaylist = null },
        title = { Text("Xóa Playlist \"${pl.name}\"?") },
        text = { Text("Playlist sẽ bị xóa khỏi danh sách (bài hát gốc trong thư viện vẫn được giữ nguyên).") },
        confirmButton = {
          Button(onClick = {
            pendingDeletePlaylist = null
            scope.launch {
              playlistRepo.deletePlaylist(pl.id)
              if (selectedPlaylistId == pl.id) selectedPlaylistId = null
              snackbarHostState.showSnackbar("Đã xóa Playlist \"${pl.name}\"")
            }
          }) { Text("Xóa") }
        },
        dismissButton = {
          TextButton(onClick = { pendingDeletePlaylist = null }) { Text("Hủy") }
        }
      )
    }

    addToPlaylistTarget?.let { (trackId, trackTitle) ->
      AddToPlaylistBottomSheet(
        trackTitle = trackTitle,
        playlists = playlistSummaries,
        onCreateNewAndAdd = { newName ->
          addToPlaylistTarget = null
          scope.launch {
            playlistRepo.createPlaylist(newName).onSuccess { created ->
              playlistRepo.addTrackToPlaylist(created.id, trackId)
              snackbarHostState.showSnackbar("Đã tạo \"${created.name}\" và thêm \"$trackTitle\"")
            }.onFailure { err ->
              snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể tạo Playlist")
            }
          }
        },
        onSelectPlaylist = { summary ->
          addToPlaylistTarget = null
          scope.launch {
            playlistRepo.addTrackToPlaylist(summary.playlist.id, trackId).onSuccess { added ->
              val msg = if (added) {
                "Đã thêm \"$trackTitle\" vào \"${summary.playlist.name}\""
              } else {
                "\"$trackTitle\" đã có trong \"${summary.playlist.name}\""
              }
              snackbarHostState.showSnackbar(msg)
            }
          }
        },
        onDismiss = { addToPlaylistTarget = null }
      )
    }

    pendingDeleteAlbum?.let { albumToDelete ->
      AlertDialog(
        onDismissRequest = { pendingDeleteAlbum = null },
        title = { Text("Xóa Album \"${albumToDelete.name}\"?") },
        text = {
          Text(
            "Thao tác này sẽ xóa toàn bộ ${albumToDelete.trackCount} bài hát trong Album này, " +
              "nguồn liên kết và file tải Offline (nếu có), đồng thời cập nhật lại thống kê Trang chủ."
          )
        },
        confirmButton = {
          Button(onClick = {
            pendingDeleteAlbum = null
            scope.launch {
              val removedIds = libraryRepo.deleteAlbum(albumToDelete)
              playbackController.removeTracksFromQueue(removedIds)
              if (selectedAlbumKey == albumToDelete.key) selectedAlbumKey = null
              offlineCacheStats = offlineDownloadManager.calculateCacheStats()
              cloudSyncManager.triggerBackgroundSyncIfSignedIn()
              snackbarHostState.showSnackbar("Đã xóa Album \"${albumToDelete.name}\" (${removedIds.size} bài hát)")
            }
          }) {
            Text("Xóa Album")
          }
        },
        dismissButton = {
          TextButton(onClick = { pendingDeleteAlbum = null }) { Text("Hủy") }
        }
      )
    }

    pendingDeleteSource?.let { sourceToDelete ->
      AlertDialog(
        onDismissRequest = { pendingDeleteSource = null },
        title = { Text("Xóa nguồn \"${sourceToDelete.displayName}\"?") },
        text = {
          Text(
            "Xóa nguồn này sẽ tự động xóa toàn bộ bài hát thuộc nguồn khỏi thư viện, " +
              "xóa file Offline liên quan và đồng bộ lại thống kê ở Trang chủ."
          )
        },
        confirmButton = {
          Button(onClick = {
            pendingDeleteSource = null
            scope.launch {
              val removedIds = libraryRepo.deleteSource(sourceToDelete.id)
              playbackController.removeTracksFromQueue(removedIds)
              offlineCacheStats = offlineDownloadManager.calculateCacheStats()
              cloudSyncManager.triggerBackgroundSyncIfSignedIn()
              snackbarHostState.showSnackbar(
                "Đã xóa nguồn \"${sourceToDelete.displayName}\" và ${removedIds.size} bài hát liên quan"
              )
            }
          }) {
            Text("Xóa nguồn")
          }
        },
        dismissButton = {
          TextButton(onClick = { pendingDeleteSource = null }) { Text("Hủy") }
        }
      )
    }

    if (pendingDeleteAlbumsBatch.isNotEmpty()) {
      val albumsToDelete = pendingDeleteAlbumsBatch
      val totalTracksCount = albumsToDelete.sumOf { it.trackCount }
      AlertDialog(
        onDismissRequest = { pendingDeleteAlbumsBatch = emptyList() },
        title = { Text("Xóa ${albumsToDelete.size} Album đã chọn?") },
        text = {
          Text(
            "Thao tác này sẽ xóa toàn bộ ${albumsToDelete.size} Album ($totalTracksCount bài hát), " +
              "các nguồn thư mục con liên kết và file Offline của chúng."
          )
        },
        confirmButton = {
          Button(
            onClick = {
              pendingDeleteAlbumsBatch = emptyList()
              scope.launch {
                val removedIds = libraryRepo.deleteAlbumsBatch(albumsToDelete)
                playbackController.removeTracksFromQueue(removedIds)
                offlineCacheStats = offlineDownloadManager.calculateCacheStats()
                cloudSyncManager.triggerBackgroundSyncIfSignedIn()
                snackbarHostState.showSnackbar("Đã xóa ${albumsToDelete.size} Album (${removedIds.size} bài hát)")
              }
            },
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.error,
              contentColor = MaterialTheme.colorScheme.onError
            )
          ) { Text("Xóa ${albumsToDelete.size} Album") }
        },
        dismissButton = {
          TextButton(onClick = { pendingDeleteAlbumsBatch = emptyList() }) { Text("Hủy") }
        }
      )
    }

    pendingDuplicateCleanup?.let { (dupSummary, singleAlbumName) ->
      AlbumDuplicateCleanupDialog(
        summary = dupSummary,
        singleAlbumTitle = singleAlbumName,
        onDismiss = { pendingDuplicateCleanup = null },
        onConfirmDelete = { trackIdsToDelete ->
          pendingDuplicateCleanup = null
          if (trackIdsToDelete.isNotEmpty()) {
            scope.launch {
              val removedIds = libraryRepo.deleteTracksBatch(trackIdsToDelete)
              playbackController.removeTracksFromQueue(removedIds)
              offlineCacheStats = offlineDownloadManager.calculateCacheStats()
              cloudSyncManager.triggerBackgroundSyncIfSignedIn()
              snackbarHostState.showSnackbar(
                "Đã xóa ${removedIds.size} bài trùng, giữ lại bản chất lượng cao hơn"
              )
            }
          }
        }
      )
    }

    if (pendingDeleteSourcesBatch.isNotEmpty()) {
      val sourcesToDelete = pendingDeleteSourcesBatch
      AlertDialog(
        onDismissRequest = { pendingDeleteSourcesBatch = emptyList() },
        title = { Text("Xóa ${sourcesToDelete.size} nguồn đã chọn?") },
        text = {
          Text(
            "Xóa ${sourcesToDelete.size} nguồn này sẽ tự động xóa toàn bộ bài hát, Album và file Offline thuộc các nguồn đó."
          )
        },
        confirmButton = {
          Button(
            onClick = {
              pendingDeleteSourcesBatch = emptyList()
              scope.launch {
                val removedIds = libraryRepo.deleteSourcesBatch(sourcesToDelete.map { it.id })
                playbackController.removeTracksFromQueue(removedIds)
                offlineCacheStats = offlineDownloadManager.calculateCacheStats()
                cloudSyncManager.triggerBackgroundSyncIfSignedIn()
                snackbarHostState.showSnackbar("Đã xóa ${sourcesToDelete.size} nguồn (${removedIds.size} bài hát)")
              }
            },
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.error,
              contentColor = MaterialTheme.colorScheme.onError
            )
          ) { Text("Xóa ${sourcesToDelete.size} nguồn") }
        },
        dismissButton = {
          TextButton(onClick = { pendingDeleteSourcesBatch = emptyList() }) { Text("Hủy") }
        }
      )
    }

    pendingDeleteOriginGroup?.let { group ->
      AlertDialog(
        onDismissRequest = { pendingDeleteOriginGroup = null },
        title = { Text("Xóa cả nhóm nguồn gốc?") },
        text = {
          Text(
            "Nguồn gốc \"${group.originLabel}\" hiện có ${group.sources.size} Album/thư mục con được trích ra.\n\n" +
              "Xóa cả nhóm sẽ dọn sạch toàn bộ ${group.sources.size} nguồn con này cùng tất cả bài hát & file Offline liên quan."
          )
        },
        confirmButton = {
          Button(
            onClick = {
              pendingDeleteOriginGroup = null
              scope.launch {
                val removedIds = libraryRepo.deleteSourcesBatch(group.sources.map { it.id })
                playbackController.removeTracksFromQueue(removedIds)
                offlineCacheStats = offlineDownloadManager.calculateCacheStats()
                cloudSyncManager.triggerBackgroundSyncIfSignedIn()
                snackbarHostState.showSnackbar(
                  "Đã xóa nhóm \"${group.originLabel}\" (${group.sources.size} nguồn, ${removedIds.size} bài hát)"
                )
              }
            },
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.error,
              contentColor = MaterialTheme.colorScheme.onError
            )
          ) { Text("Xóa cả ${group.sources.size} nguồn") }
        },
        dismissButton = {
          TextButton(onClick = { pendingDeleteOriginGroup = null }) { Text("Hủy") }
        }
      )
    }

    pendingCopyDriveTarget?.let { targetToCopy ->
      val activeDriveAccount = remember(driveAccounts) {
        driveAccounts.firstOrNull { googleDriveProvider.hasValidStoredSession(it.id) }
      }
      val hasWritePermission = remember(activeDriveAccount, driveQuotaBypassEnabled) {
        activeDriveAccount != null && googleDriveProvider.hasWriteScopeForQuotaBypass(activeDriveAccount.id)
      }
      val isGroupCopy = targetToCopy is CopyDriveTarget.OriginGroup
      val defaultName = when (targetToCopy) {
        is CopyDriveTarget.SingleSource -> targetToCopy.source.displayName
        is CopyDriveTarget.OriginGroup -> targetToCopy.group.originLabel.substringAfterLast('/').trim().ifBlank { targetToCopy.group.originLabel }
      }
      var targetAlbumName by remember(targetToCopy) { mutableStateOf(defaultName) }
      var deleteOldAfterCopy by remember(targetToCopy) { mutableStateOf(true) }
      var folderStack by remember(targetToCopy) {
        mutableStateOf(listOf("root" to "Drive của tôi (Mặc định: Music-C Personal)"))
      }
      var childFolders by remember(targetToCopy) { mutableStateOf<List<CloudItem>>(emptyList()) }
      var isLoadingFolders by remember(targetToCopy) { mutableStateOf(false) }
      var folderLoadError by remember(targetToCopy) { mutableStateOf<String?>(null) }

      val currentParentId = folderStack.last().first
      LaunchedEffect(activeDriveAccount?.id, currentParentId) {
        if (activeDriveAccount != null) {
          isLoadingFolders = true
          folderLoadError = null
          googleDriveProvider.listFolder(activeDriveAccount.id, currentParentId)
            .onSuccess { page ->
              childFolders = page.items.filter { it.isFolder }
            }
            .onFailure { err ->
              folderLoadError = err.localizedMessage ?: "Không tải được danh sách thư mục Drive"
              childFolders = emptyList()
            }
          isLoadingFolders = false
        }
      }

      AlertDialog(
        onDismissRequest = { pendingCopyDriveTarget = null },
        title = {
          Text(
            if (isGroupCopy) "Chép cả nhóm về Drive cá nhân"
            else "Chọn thư mục lưu trên Drive cá nhân"
          )
        },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (activeDriveAccount == null) {
              Text(
                text = "⚠ Bạn chưa đăng nhập Google Drive. Hãy vào tab Nguồn Cloud → Đăng nhập Google Drive trước.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
              )
            } else if (!hasWritePermission) {
              Text(
                text = "⚠ Tài khoản ${activeDriveAccount.accountLabel} hiện đang ở chế độ chỉ đọc (drive.readonly).\n" +
                  "Để chép bài về Drive cá nhân: vào Cài đặt → bật \"Vượt giới hạn lượt tải Google Drive\", sau đó vào Nguồn Cloud → ngắt kết nối và Đăng nhập lại Google Drive.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
              )
            } else {
              if (!isGroupCopy) {
                OutlinedTextField(
                  value = targetAlbumName,
                  onValueChange = { targetAlbumName = it },
                  label = { Text("Tên thư mục Album mới") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth()
                )
              } else {
                Text(
                  text = "Sẽ sao chép toàn bộ các Album con của \"${targetToCopy.displayTitle}\" vào thư mục đích bên dưới.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = if (currentParentId == "root") "Vị trí: Music-C Personal (mặc định)"
                  else "Vị trí: ${folderStack.drop(1).joinToString(" / ") { it.second }}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.weight(1f),
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis
                )
                if (folderStack.size > 1) {
                  TextButton(
                    onClick = { folderStack = folderStack.dropLast(1) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                  ) {
                    Text("↑ Lên trên", style = MaterialTheme.typography.labelSmall)
                  }
                }
              }
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(160.dp)
              ) {
                when {
                  isLoadingFolders -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                  }
                  folderLoadError != null -> Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
                    Text(folderLoadError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                  }
                  childFolders.isEmpty() -> Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
                    Text(
                      "Thư mục này không có thư mục con. Bấm \"Bắt đầu chép\" để lưu trực tiếp vào đây.",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                  else -> LazyColumn(
                    contentPadding = PaddingValues(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    itemsIndexed(childFolders, key = { _, f -> f.remoteId }) { _, folder ->
                      Row(
                        modifier = Modifier
                          .fillMaxWidth()
                          .clickable { folderStack = folderStack + (folder.remoteId to folder.name) }
                          .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                      ) {
                        Icon(
                          Icons.Rounded.FolderOpen,
                          contentDescription = null,
                          modifier = Modifier.size(18.dp),
                          tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                          text = folder.name,
                          style = MaterialTheme.typography.bodySmall,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis
                        )
                      }
                    }
                  }
                }
              }
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { deleteOldAfterCopy = !deleteOldAfterCopy }
              ) {
                Checkbox(
                  checked = deleteOldAfterCopy,
                  onCheckedChange = { deleteOldAfterCopy = it }
                )
                Text(
                  text = if (isGroupCopy) "Tự động xóa toàn bộ nguồn/Album cũ sau khi chép xong"
                  else "Tự động xóa nguồn link cũ sau khi chép xong",
                  style = MaterialTheme.typography.bodySmall
                )
              }
            }
          }
        },
        confirmButton = {
          Button(
            enabled = hasWritePermission && (isGroupCopy || targetAlbumName.isNotBlank()),
            onClick = {
              val destParentId = if (currentParentId == "root") null else currentParentId
              val destParentPath = if (currentParentId == "root") null
              else "Google Drive / " + folderStack.drop(1).joinToString(" / ") { it.second }
              val chosenName = targetAlbumName.trim()
              val shouldDeleteOld = deleteOldAfterCopy
              pendingCopyDriveTarget = null
              copyingDriveTitle = targetToCopy.displayTitle
              copyingDriveProgress = GoogleDriveProvider.DriveCopyProgress(0, 0, 0, 0, "Đang tạo thư mục trên Google Drive...")
              scope.launch {
                val res = when (targetToCopy) {
                  is CopyDriveTarget.SingleSource -> libraryRepo.copyGoogleDriveSourceToPersonalDrive(
                    source = targetToCopy.source,
                    googleDriveProvider = googleDriveProvider,
                    targetAlbumName = chosenName,
                    destinationParentFolderId = destParentId,
                    destinationParentPath = destParentPath,
                    deleteOldSourceAfterCopy = shouldDeleteOld,
                    onProgress = { progress ->
                      withContext(Dispatchers.Main) { copyingDriveProgress = progress }
                    }
                  )
                  is CopyDriveTarget.OriginGroup -> libraryRepo.copyGoogleDriveOriginGroupToPersonalDrive(
                    group = targetToCopy.group,
                    googleDriveProvider = googleDriveProvider,
                    targetGroupName = chosenName,
                    destinationParentFolderId = destParentId,
                    destinationParentPath = destParentPath,
                    deleteOldSourcesAfterCopy = shouldDeleteOld,
                    onProgress = { progress ->
                      withContext(Dispatchers.Main) { copyingDriveProgress = progress }
                    }
                  )
                }
                copyingDriveTitle = null
                copyingDriveProgress = null
                res.onSuccess { outcome ->
                  if (outcome.removedOldTrackIds.isNotEmpty()) {
                    playbackController.removeTracksFromQueue(outcome.removedOldTrackIds)
                  }
                  offlineCacheStats = offlineDownloadManager.calculateCacheStats()
                  copyDriveResultOutcome = outcome
                }.onFailure { err ->
                  copyDriveResultError = err.localizedMessage ?: "Không thể sao chép về Google Drive cá nhân."
                }
              }
            }
          ) {
            Text("Bắt đầu chép")
          }
        },
        dismissButton = {
          TextButton(onClick = { pendingCopyDriveTarget = null }) { Text("Hủy") }
        }
      )
    }

    copyingDriveTitle?.let { activeTitle ->
      val prog = copyingDriveProgress
      AlertDialog(
        onDismissRequest = {},
        title = { Text("Đang sao chép về Drive cá nhân") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = "Nguồn: $activeTitle\nChạy trực tiếp trên máy chủ Google (không tốn mạng điện thoại).",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (prog != null && prog.total > 0) {
              LinearProgressIndicator(
                progress = { (prog.processed.toFloat() / prog.total.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text(
                  text = "Tiến độ: ${prog.processed}/${prog.total} bài (${prog.percent}%)",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary
                )
                Text(
                  text = "✓ ${prog.succeeded} • ✕ ${prog.failed}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              Text(
                text = "Đang xử lý: ${prog.currentFileName}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
              )
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
              Text(
                text = prog?.currentFileName ?: "Đang chuẩn bị thư mục đích...",
                style = MaterialTheme.typography.bodySmall
              )
            }
          }
        },
        confirmButton = {}
      )
    }

    copyDriveResultOutcome?.let { outcome ->
      val pct = if (outcome.totalTracksCount > 0) {
        (outcome.copiedTracksCount * 100) / outcome.totalTracksCount
      } else 100
      val hasRemainingOld = !outcome.deletedOldSource && outcome.remainingOldSourceIds.isNotEmpty()
      AlertDialog(
        onDismissRequest = { copyDriveResultOutcome = null },
        title = { Text("Sao chép hoàn tất ($pct%)") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = "✓ Đã chép thành công: ${outcome.copiedTracksCount}/${outcome.totalTracksCount} bài hát",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.primary
            )
            Text(
              text = "📁 Nơi lưu: ${outcome.destinationFolderPath}",
              style = MaterialTheme.typography.bodySmall
            )
            Text(
              text = if (outcome.deletedOldSource) "🗑️ Đã tự động xóa nguồn/Album link cũ khỏi thư viện."
              else "❓ Bạn có muốn xóa luôn ${outcome.remainingOldSourceIds.size} nguồn/Album link cũ để tránh trùng lặp và rối thư viện không?",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (outcome.failedTracksCount > 0) {
              Text(
                text = "⚠ Có ${outcome.failedTracksCount} bài không chép được${outcome.firstErrorMessage?.let { ": $it" } ?: "."}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
              )
            }
          }
        },
        confirmButton = {
          if (hasRemainingOld) {
            Button(
              onClick = {
                val idsToRemove = outcome.remainingOldSourceIds
                copyDriveResultOutcome = null
                scope.launch {
                  val removedTrackIds = libraryRepo.deleteSourcesBatch(idsToRemove)
                  playbackController.removeTracksFromQueue(removedTrackIds)
                  offlineCacheStats = offlineDownloadManager.calculateCacheStats()
                  snackbarHostState.showSnackbar("Đã xóa ${idsToRemove.size} nguồn cũ (${removedTrackIds.size} bài trùng)")
                }
              },
              colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
              )
            ) {
              Text("Xóa ${outcome.remainingOldSourceIds.size} nguồn cũ")
            }
          } else {
            Button(onClick = { copyDriveResultOutcome = null }) { Text("Đóng") }
          }
        },
        dismissButton = {
          if (hasRemainingOld) {
            TextButton(onClick = { copyDriveResultOutcome = null }) { Text("Giữ lại") }
          }
        }
      )
    }

    copyDriveResultError?.let { errMsg ->
      AlertDialog(
        onDismissRequest = { copyDriveResultError = null },
        title = { Text("Không thể sao chép về Drive") },
        text = {
          Text(
            text = errMsg,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error
          )
        },
        confirmButton = {
          Button(onClick = { copyDriveResultError = null }) { Text("Đã hiểu") }
        }
      )
    }

    rescanAllSummary?.let { summary ->
      val brokenItems = summary.problematicItems
      AlertDialog(
        onDismissRequest = { rescanAllSummary = null },
        title = {
          Text(
            if (brokenItems.isEmpty()) "Quét lại hoàn tất"
            else "Cảnh báo ${brokenItems.size} nguồn mất bài / lỗi"
          )
        },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              "Đã quét ${summary.totalSourcesScanned} nguồn: ${summary.healthyCount} nguồn ổn định (+${summary.totalNewTracksAdded} bài mới).",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (brokenItems.isNotEmpty()) {
              Text(
                "Các link dưới đây bị mất hết bài (0 bài) hoặc không truy cập được — bạn có thể cập nhật link mới hoặc xóa:",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
              )
              LazyColumn(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(220.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                itemsIndexed(brokenItems, key = { _, item -> item.source.id }) { _, item ->
                  Card(
                    colors = CardDefaults.cardColors(
                      containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    )
                  ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                      Text(
                        text = item.source.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                      )
                      Text(
                        text = if (item.status == RescanSourceStatus.EMPTY_TRACKS) {
                          "Mất hết bài (0 bài hát)"
                        } else {
                          item.errorMessage ?: "Lỗi truy cập link"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                      )
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                      ) {
                        TextButton(
                          onClick = { editingBrokenSource = item.source },
                          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                          Text("Cập nhật link", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(
                          onClick = {
                            scope.launch {
                              val removedIds = libraryRepo.deleteSource(item.source.id)
                              playbackController.removeTracksFromQueue(removedIds)
                              offlineCacheStats = offlineDownloadManager.calculateCacheStats()
                              val remaining = summary.items.filterNot { it.source.id == item.source.id }
                              rescanAllSummary = if (remaining.none { it.status != RescanSourceStatus.OK }) null
                              else summary.copy(items = remaining)
                              snackbarHostState.showSnackbar("Đã xóa nguồn \"${item.source.displayName}\"")
                            }
                          },
                          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                          Text(
                            "Xóa",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        },
        confirmButton = {
          if (brokenItems.size >= 2) {
            Button(onClick = {
              val toDelete = brokenItems.map { it.source }
              rescanAllSummary = null
              scope.launch {
                var removedTotal = 0
                toDelete.forEach { src ->
                  val ids = libraryRepo.deleteSource(src.id)
                  playbackController.removeTracksFromQueue(ids)
                  removedTotal += ids.size
                }
                offlineCacheStats = offlineDownloadManager.calculateCacheStats()
                snackbarHostState.showSnackbar("Đã xóa ${toDelete.size} nguồn lỗi ($removedTotal bài liên quan)")
              }
            }) {
              Text("Xóa tất cả (${brokenItems.size})")
            }
          } else {
            Button(onClick = { rescanAllSummary = null }) {
              Text("Đóng")
            }
          }
        },
        dismissButton = {
          if (brokenItems.size >= 2) {
            TextButton(onClick = { rescanAllSummary = null }) { Text("Đóng") }
          }
        }
      )
    }

    editingBrokenSource?.let { brokenSource ->
      var newUrlText by remember(brokenSource.id) { mutableStateOf(brokenSource.streamUrl.orEmpty()) }
      var newNameText by remember(brokenSource.id) { mutableStateOf(brokenSource.displayName) }
      var isUpdatingLink by remember(brokenSource.id) { mutableStateOf(false) }

      AlertDialog(
        onDismissRequest = { if (!isUpdatingLink) editingBrokenSource = null },
        title = { Text("Cập nhật link nguồn") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
              value = newNameText,
              onValueChange = { newNameText = it },
              label = { Text("Tên hiển thị") },
              singleLine = true,
              enabled = !isUpdatingLink,
              modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
              value = newUrlText,
              onValueChange = { newUrlText = it },
              label = { Text("Đường dẫn mới (https://...)") },
              singleLine = true,
              enabled = !isUpdatingLink,
              modifier = Modifier.fillMaxWidth()
            )
            if (isUpdatingLink) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Đang kiểm tra và quét lại link mới...", style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        },
        confirmButton = {
          Button(
            enabled = !isUpdatingLink && newUrlText.trim().startsWith("http", ignoreCase = true),
            onClick = {
              scope.launch {
                isUpdatingLink = true
                libraryRepo.updateSavedSourceLink(
                  oldSource = brokenSource,
                  newUrl = newUrlText,
                  newDisplayName = newNameText,
                  googleDriveProvider = googleDriveProvider,
                  multiHostCloudProvider = multiHostCloudProvider,
                  megaPublicProvider = megaPublicProvider,
                  youTubeProvider = youTubeProvider
                ).onSuccess { outcome ->
                  editingBrokenSource = null
                  rescanAllSummary = rescanAllSummary?.let { cur ->
                    val remaining = cur.items.filterNot { it.source.id == brokenSource.id }
                    if (remaining.none { it.status != RescanSourceStatus.OK }) null
                    else cur.copy(items = remaining, healthyCount = cur.healthyCount + 1)
                  }
                  snackbarHostState.showSnackbar(
                    "Đã cập nhật \"${outcome.sourceName}\": ${outcome.totalTracks} bài hát"
                  )
                }.onFailure { err ->
                  snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể cập nhật link mới")
                }
                isUpdatingLink = false
              }
            }
          ) {
            Text("Lưu & Quét lại")
          }
        },
        dismissButton = {
          TextButton(
            enabled = !isUpdatingLink,
            onClick = { editingBrokenSource = null }
          ) { Text("Hủy") }
        }
      )
    }

    if (showClearOfflineDialog) {
      AlertDialog(
        onDismissRequest = { showClearOfflineDialog = false },
        title = { Text("Xóa bộ nhớ đệm Offline?") },
        text = {
          Text(
            "Thao tác này sẽ xóa ${offlineCacheStats.fileCount} file nhạc đã tải offline " +
              "(${OfflineDownloadManager.formatBytes(offlineCacheStats.totalBytes)}) khỏi thiết bị. " +
              "Bài hát vẫn được giữ nguyên trong thư viện để phát trực tuyến."
          )
        },
        confirmButton = {
          Button(onClick = {
            showClearOfflineDialog = false
            scope.launch {
              val removed = offlineDownloadManager.clearAllOfflineCache()
              offlineCacheStats = offlineDownloadManager.calculateCacheStats()
              snackbarHostState.showSnackbar("Đã xóa $removed file nhạc Offline khỏi bộ nhớ đệm")
            }
          }) {
            Text("Xóa tất cả")
          }
        },
        dismissButton = {
          TextButton(onClick = { showClearOfflineDialog = false }) { Text("Hủy") }
        }
      )
    }

    if (showQueueSheet) {
      QueueBottomSheet(
        state = playbackState,
        onDismiss = { showQueueSheet = false },
        onSelectIndex = { idx -> playbackController.skipToQueueIndex(idx) },
        onMoveItem = { from, to -> playbackController.moveQueueItem(from, to) },
        onRemoveItem = { idx -> playbackController.removeQueueItem(idx) },
        onClearQueue = {
          playbackController.clearQueue()
          scope.launch { snackbarHostState.showSnackbar("Đã xóa hàng đợi, giữ lại bài đang phát") }
        }
      )
    }

    if (showAddUrlDialog) {
      var isAddingLink by remember { mutableStateOf(false) }
      AddDirectUrlDialog(
        isSubmitting = isAddingLink,
        onDismiss = { if (!isAddingLink) showAddUrlDialog = false },
        onConfirm = { title, artist, url, mergeParentAlbum ->
          scope.launch {
            isAddingLink = true
            libraryRepo.addSharedLinkOrFolder(
              rawUrl = url,
              customTitle = title,
              customArtist = artist,
              googleDriveProvider = googleDriveProvider,
              multiHostCloudProvider = multiHostCloudProvider,
              megaPublicProvider = megaPublicProvider,
              youTubeProvider = youTubeProvider,
              mergeSubfoldersIntoParentAlbum = mergeParentAlbum
            )
              .onSuccess { outcome ->
                isAddingLink = false
                showAddUrlDialog = false
                if (outcome.tracks.isNotEmpty() && outcome.autoPlay) {
                  playbackController.playTracks(outcome.tracks, 0)
                }
                val msg = outcome.notice ?: if (outcome.isFolder) {
                  if (outcome.albumCount > 1) {
                    "Đã lưu ${outcome.albumCount} Album (${outcome.tracks.size} bài hát) từ ${outcome.providerName} và bắt đầu phát"
                  } else {
                    "Đã lưu Album \"${outcome.sourceTitle}\" (${outcome.tracks.size} bài hát) từ ${outcome.providerName} và bắt đầu phát"
                  }
                } else {
                  "Đã lưu và đang phát \"${outcome.sourceTitle}\" (${outcome.providerName})"
                }
                if (outcome.isFolder) {
                  selectedTab = AppTab.LIBRARY
                  libraryFilter = LibraryFilter.ALBUMS
                  selectedAlbumKey = if (outcome.albumCount == 1) outcome.sourceTitle.trim().lowercase() else null
                }
                snackbarHostState.showSnackbar(msg)
              }
              .onFailure { err ->
                isAddingLink = false
                snackbarHostState.showSnackbar(err.localizedMessage ?: "URL không hợp lệ")
              }
          }
        }
      )
    }

    importingSharedUrlLabel?.let { statusText ->
      AlertDialog(
        onDismissRequest = {},
        title = { Text("Đang mở liên kết chia sẻ") },
        text = {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
            Text(statusText, style = MaterialTheme.typography.bodyMedium)
          }
        },
        confirmButton = {}
      )
    }

    if (showSyncPassphraseDialog) {
      SyncPassphraseDialog(
        hasExistingPassphrase = cloudSyncState.hasSyncPassphrase,
        onSaveAndSync = { pass ->
          runCatching { cloudSyncManager.saveSyncPassphrase(pass) }
            .onSuccess { triggerCloudSyncWithAutoScan("Đã bật mã hóa E2E") }
            .onFailure { err ->
              scope.launch { snackbarHostState.showSnackbar(err.localizedMessage ?: "Mật khẩu không hợp lệ") }
            }
        },
        onClearPassphrase = {
          cloudSyncManager.clearSyncPassphrase()
          scope.launch { snackbarHostState.showSnackbar("Đã tắt đồng bộ API Keys trên thiết bị này") }
        },
        onDismiss = { showSyncPassphraseDialog = false }
      )
    }

    if (showLinkTvDialog) {
      val validDriveIds = driveAccounts
        .filter { googleDriveProvider.hasValidStoredSession(it.id) }
        .map { it.id }
      val hasDriveSession = validDriveIds.isNotEmpty()
      val hasLongLivedDrive = googleDriveProvider.hasLongLivedRefreshToken(validDriveIds)
      LinkTvPairingDialog(
        hasSyncPassphrase = cloudSyncState.hasSyncPassphrase,
        hasGoogleDriveSession = hasDriveSession,
        hasLongLivedDriveToken = hasLongLivedDrive,
        canLaunchBrowserDriveOAuth = googleDriveProvider.isConfigured,
        isBusy = isLinkingTv,
        errorMessage = linkTvError,
        onLaunchLongLivedDriveLogin = {
          googleDriveProvider.launchOAuthSignIn(context)
            .onFailure { err ->
              linkTvError = err.localizedMessage ?: "Không thể mở đăng nhập Google Drive trên trình duyệt."
            }
        },
        onApprovePairing = { rawCode, includePass, includeDrive ->
          scope.launch {
            isLinkingTv = true
            linkTvError = null
            tvPairingManager.approvePairingCode(
              rawCodeOrUrl = rawCode,
              includeSyncPassphrase = includePass,
              includeGoogleDriveSession = includeDrive
            )
              .onSuccess { sentDrive ->
                isLinkingTv = false
                showLinkTvDialog = false
                val suffix = if (sentDrive) " (đã kèm phiên Google Drive E2E)" else ""
                snackbarHostState.showSnackbar("Đã xác nhận liên kết Android TV$suffix! TV sẽ cập nhật sau 2–3 giây.")
              }
              .onFailure { err ->
                isLinkingTv = false
                linkTvError = err.localizedMessage ?: "Không thể liên kết TV."
              }
          }
        },
        onDismiss = {
          if (!isLinkingTv) {
            showLinkTvDialog = false
            linkTvError = null
          }
        }
      )
    }

    if (showTvRemoteDialog) {
      TvRemoteControlDialog(
        castedTrackTitle = tvCastTitle.ifBlank { playbackState.currentTrack?.title ?: "Android TV" },
        isBusy = isTvCastBusy,
        statusMessage = tvCastStatus,
        onGrantDriveToTv = {
          showTvRemoteDialog = false
          linkTvError = null
          showLinkTvDialog = true
        },
        onPushCurrentAgain = {
          val activeItem = playbackState.currentTrack ?: return@TvRemoteControlDialog
          scope.launch {
            val tracksById = allTracks.associateBy { it.id }
            val queueEntities = playbackState.queue.mapNotNull { q -> tracksById[q.trackId] }
            val targetList = queueEntities.ifEmpty { listOfNotNull(libraryRepo.getTrackById(activeItem.trackId)) }
            val startIdx = targetList.indexOfFirst { it.id == activeItem.trackId }.coerceAtLeast(0)
            isTvCastBusy = true
            tvCastStatus = "Đang đẩy lại lên Android TV..."
            tvRemoteCastManager.pushPlaybackToTv(
              tracks = targetList,
              currentIndex = startIdx,
              positionMs = playbackState.currentPositionMs
            ).onSuccess { pushedTitle ->
              playbackController.pauseIfPlaying()
              tvCastTitle = pushedTitle
              tvCastStatus = "✓ Đã đẩy \"$pushedTitle\" sang Android TV!"
            }.onFailure { err ->
              tvCastStatus = "⚠ ${err.localizedMessage ?: "Lỗi đẩy bài lên TV."}"
            }
            isTvCastBusy = false
          }
        },
        onSendRemoteCommand = { cmdType, deltaMs ->
          scope.launch {
            isTvCastBusy = true
            tvRemoteCastManager.sendRemoteControl(cmdType, deltaMs)
              .onSuccess {
                tvCastStatus = "✓ Đã gửi lệnh điều khiển tới Android TV"
              }
              .onFailure { err ->
                tvCastStatus = "⚠ ${err.localizedMessage ?: "Không gửi được lệnh tới TV."}"
              }
            isTvCastBusy = false
          }
        },
        onDismiss = { showTvRemoteDialog = false }
      )
    }

    if (showFshareVipDialog) {
      FshareVipConfigDialog(
        existing = multiHostCloudProvider.getFshareCredentials(),
        onTestLogin = { creds -> multiHostCloudProvider.testFshareVipLogin(creds) },
        onSave = { creds ->
          multiHostCloudProvider.saveFshareCredentials(creds)
          fshareVipEmail = creds.email
          scope.launch {
            playbackPreferences.markSecretsUpdated()
            snackbarHostState.showSnackbar("Đã lưu tài khoản Fshare VIP (${creds.email}) bằng mã hóa cục bộ")
          }
        },
        onClear = {
          multiHostCloudProvider.clearFshareCredentials()
          fshareVipEmail = null
          scope.launch {
            playbackPreferences.markSecretsUpdated()
            snackbarHostState.showSnackbar("Đã đăng xuất tài khoản Fshare VIP")
          }
        },
        onDismiss = { showFshareVipDialog = false }
      )
    }

    if (showOAuthGuideDialog) {
      AlertDialog(
        onDismissRequest = { showOAuthGuideDialog = false },
        title = { Text("Hướng dẫn cấu hình Google Drive OAuth") },
        text = {
          Text(
            "Hiện chưa tìm thấy GOOGLE_OAUTH_CLIENT_ID hợp lệ trong local.properties.\n\n" +
              "1. Mở Google Cloud Console → bật Google Drive API.\n" +
              "2. Tạo OAuth Client ID loại Android (package: com.cloudpulse.music).\n" +
              "3. Dán Client ID vào GOOGLE_OAUTH_CLIENT_ID trong local.properties và biên dịch lại.\n\n" +
              "Mẹo: Bạn vẫn có thể dùng ngay tính năng \"Thêm Link\" để dán link chia sẻ Google Drive/Dropbox mà không cần đăng nhập!"
          )
        },
        confirmButton = {
          Button(onClick = { showOAuthGuideDialog = false }) { Text("Đã hiểu") }
        }
      )
    }

    renameAlbumRequest?.let { req ->
      RenameAlbumDialog(
        currentName = req.currentName,
        onDismiss = { renameAlbumRequest = null },
        onConfirm = { newName ->
          scope.launch {
            libraryRepo.renameAlbum(
              oldAlbumName = req.currentName,
              newAlbumName = newName,
              savedSourceId = req.savedSourceId
            ).onSuccess { cleanName ->
              if (selectedAlbumKey == req.currentName.trim().lowercase()) {
                selectedAlbumKey = cleanName.lowercase()
              }
              renameAlbumRequest = null
              snackbarHostState.showSnackbar("Đã đổi tên Album thành \"$cleanName\"")
            }.onFailure { err ->
              snackbarHostState.showSnackbar(err.localizedMessage ?: "Không thể đổi tên Album")
            }
          }
        }
      )
    }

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

    editingTrack?.let { target ->
      TrackMetadataEditorDialog(
        track = target,
        isSaving = isSavingMetadata,
        onDismiss = { editingTrack = null },
        onFindItunesArtwork = { title, artist ->
          ArtworkExtractor.fetchOnlineArtworkUrl(
            okHttpClient = appContainer.okHttpClient,
            title = title,
            artist = artist,
            durationMs = target.durationMs
          )
        },
        onSave = { metadata ->
          scope.launch {
            isSavingMetadata = true
            val updated = runCatching { libraryRepo.applyMetadataEdit(target.id, metadata) }.getOrNull()
            isSavingMetadata = false
            if (updated != null) {
              playbackController.updateTrackMetadataInQueue(updated)
              editingTrack = null
              snackbarHostState.showSnackbar("Đã cập nhật thông tin \"${updated.title}\"")
            } else {
              snackbarHostState.showSnackbar("Không thể lưu thông tin bài hát")
            }
          }
        }
      )
    }
   }
  }
}

@Composable
private fun HomeTab(
  innerPadding: PaddingValues,
  trackCount: Int,
  downloadedCount: Int,
  sourceCount: Int,
  playlistCount: Int,
  listeningStats: ListeningStats,
  recentTracks: List<TrackEntity>,
  activeTrackId: String?,
  onScanLocal: () -> Unit,
  onAddDirectUrl: () -> Unit,
  onSeedDemoStreams: () -> Unit,
  onPlayTrack: (List<TrackEntity>, Int) -> Unit,
  onPlayNext: (TrackEntity) -> Unit,
  onAddToQueue: (TrackEntity) -> Unit,
  onAddToPlaylist: (TrackEntity) -> Unit,
  onOpenTracks: () -> Unit,
  onOpenOffline: () -> Unit,
  onOpenSources: () -> Unit,
  onOpenFavorites: () -> Unit,
  onOpenPlaylists: () -> Unit,
  onClearRecentlyPlayed: () -> Unit,
  onToggleFavorite: (TrackEntity) -> Unit,
  onDownloadTrack: (TrackEntity) -> Unit,
  onRemoveOfflineTrack: (TrackEntity) -> Unit,
  onDeleteTrack: (TrackEntity) -> Unit
) {
  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(innerPadding),
    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    // Compact single-row clickable stats strip (4 metrics in 1 sleek row)
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        CompactStatPill(Modifier.weight(1f), "Bài hát", trackCount.toString(), Icons.Rounded.LibraryMusic, onOpenTracks)
        CompactStatPill(Modifier.weight(1f), "Offline", downloadedCount.toString(), Icons.Rounded.OfflinePin, onOpenOffline)
        CompactStatPill(Modifier.weight(1f), "Nguồn", sourceCount.toString(), Icons.Rounded.CloudQueue, onOpenSources)
        CompactStatPill(Modifier.weight(1f), "Playlist", playlistCount.toString(), Icons.AutoMirrored.Rounded.QueueMusic, onOpenPlaylists)
      }
    }

    if (trackCount == 0) {
      // First-time onboarding card (auto-hides once user has music)
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
          ),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ) {
          Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Text(
              text = "Bắt đầu nghe ngay",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold
            )
            Text(
              text = "Dán link YouTube, Google Drive, MEGA, OneDrive… hoặc quét nhạc có sẵn trên máy.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Button(
                onClick = onAddDirectUrl,
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
              ) {
                Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Thêm Link")
              }
              FilledTonalButton(
                onClick = onScanLocal,
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
              ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Quét máy")
              }
            }
            TextButton(onClick = onSeedDemoStreams, modifier = Modifier.align(Alignment.End)) {
              Text("Nghe thử 3 bài mẫu")
            }
          }
        }
      }
    } else {
      // Clean single-row quick actions when library already has music
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          FilledTonalButton(
            onClick = onAddDirectUrl,
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
          ) {
            Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Thêm Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          FilledTonalButton(
            onClick = onOpenFavorites,
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
          ) {
            Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Yêu thích", maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          OutlinedButton(
            onClick = onScanLocal,
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
          ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = "Quét máy", modifier = Modifier.size(20.dp))
          }
        }
      }
    }

    // Put Recently Played right up top so music is 1 tap away!
    if (recentTracks.isNotEmpty()) {
      item {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "Nghe gần đây",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
          )
          TextButton(onClick = onClearRecentlyPlayed) {
            Text("Xóa")
          }
        }
      }
      itemsIndexed(recentTracks, key = { _, t -> t.id }) { index, track ->
        TrackRowItem(
          track = track,
          isPlayingTrack = track.id == activeTrackId,
          onClick = { onPlayTrack(recentTracks, index) },
          onPlayNext = { onPlayNext(track) },
          onAddToQueue = { onAddToQueue(track) },
          onAddToPlaylist = { onAddToPlaylist(track) },
          onToggleFavorite = { onToggleFavorite(track) },
          onDownloadTrack = { onDownloadTrack(track) },
          onRemoveOfflineTrack = { onRemoveOfflineTrack(track) },
          onDelete = { onDeleteTrack(track) }
        )
      }
    }

    if (listeningStats.hasData) {
      item {
        ListeningStatsCard(
          stats = listeningStats,
          activeTrackId = activeTrackId,
          onPlayTopTrack = onPlayTrack
        )
      }
    }
  }
}

@Composable
private fun LibraryTab(
  innerPadding: PaddingValues,
  searchQuery: String,
  onSearchQueryChange: (String) -> Unit,
  filter: LibraryFilter,
  onFilterChange: (LibraryFilter) -> Unit,
  tracks: List<TrackEntity>,
  albums: List<AlbumGroup>,
  artists: List<ArtistGroup>,
  favoriteTracks: List<TrackEntity>,
  playlistSummaries: List<PlaylistSummary>,
  playlistRepository: PlaylistRepository,
  albumSortOption: AlbumSortOption,
  onAlbumSortOptionChange: (AlbumSortOption) -> Unit,
  isAlbumGridView: Boolean,
  onToggleAlbumGridView: () -> Unit,
  selectedAlbumKey: String?,
  onSelectAlbum: (String?) -> Unit,
  selectedArtistKey: String?,
  onSelectArtist: (String?) -> Unit,
  selectedPlaylistId: String?,
  onSelectPlaylist: (String?) -> Unit,
  onCreatePlaylist: () -> Unit,
  onRenamePlaylist: (PlaylistEntity) -> Unit,
  onDeletePlaylist: (PlaylistEntity) -> Unit,
  onDownloadTracksBatch: (label: String, tracks: List<TrackEntity>) -> Unit,
  onJumpToAlbumFromArtist: (AlbumGroup) -> Unit,
  onRenameAlbum: (AlbumGroup) -> Unit,
  isRescanningAlbum: Boolean,
  onRescanAlbum: (AlbumGroup) -> Unit,
  onDeleteAlbum: (AlbumGroup) -> Unit,
  onDeleteAlbumsBatch: (List<AlbumGroup>) -> Unit = {},
  onCleanupAlbumDuplicates: (AlbumGroup) -> Unit = {},
  onCleanupAllAlbumDuplicates: () -> Unit = {},
  hideDuplicateBanner: Boolean = false,
  onHideDuplicateBannerForever: (() -> Unit)? = null,
  onDownloadAlbum: (AlbumGroup) -> Unit,
  onCancelDownloadAlbum: (AlbumGroup) -> Unit,
  onRemoveOfflineAlbum: (AlbumGroup) -> Unit,
  activeTrackId: String?,
  onScanLocal: () -> Unit,
  onAddDirectUrl: () -> Unit,
  onPlayTrack: (List<TrackEntity>, Int) -> Unit,
  onPlayNext: (TrackEntity) -> Unit,
  onAddToQueue: (TrackEntity) -> Unit,
  onAddToPlaylist: (TrackEntity) -> Unit,
  onToggleFavorite: (TrackEntity) -> Unit,
  onDownloadTrack: (TrackEntity) -> Unit,
  onRemoveOfflineTrack: (TrackEntity) -> Unit,
  onDeleteTrack: (TrackEntity) -> Unit
) {
  val scope = rememberCoroutineScope()
  val selectedAlbum = remember(albums, selectedAlbumKey) {
    selectedAlbumKey?.let { key -> albums.firstOrNull { it.key == key } }
  }
  val selectedArtist = remember(artists, selectedArtistKey) {
    selectedArtistKey?.let { key -> artists.firstOrNull { it.key == key } }
  }

  if (filter == LibraryFilter.ALBUMS && selectedAlbum != null) {
    BackHandler { onSelectAlbum(null) }
    AlbumDetailContent(
      innerPadding = innerPadding,
      album = selectedAlbum,
      activeTrackId = activeTrackId,
      onBack = { onSelectAlbum(null) },
      onRenameAlbum = { onRenameAlbum(selectedAlbum) },
      isRescanningAlbum = isRescanningAlbum,
      onRescanAlbum = { onRescanAlbum(selectedAlbum) },
      onDeleteAlbum = { onDeleteAlbum(selectedAlbum) },
      onCleanupAlbumDuplicates = { onCleanupAlbumDuplicates(selectedAlbum) },
      hideDuplicateBanner = hideDuplicateBanner,
      onHideDuplicateBannerForever = onHideDuplicateBannerForever,
      onDownloadAlbum = { onDownloadAlbum(selectedAlbum) },
      onCancelDownloadAlbum = { onCancelDownloadAlbum(selectedAlbum) },
      onRemoveOfflineAlbum = { onRemoveOfflineAlbum(selectedAlbum) },
      onPlayTrack = onPlayTrack,
      onPlayNext = onPlayNext,
      onAddToQueue = onAddToQueue,
      onAddToPlaylist = onAddToPlaylist,
      onToggleFavorite = onToggleFavorite,
      onDownloadTrack = onDownloadTrack,
      onRemoveOfflineTrack = onRemoveOfflineTrack,
      onDeleteTrack = onDeleteTrack
    )
    return
  }

  if (filter == LibraryFilter.ARTISTS && selectedArtist != null) {
    BackHandler { onSelectArtist(null) }
    ArtistDetailContent(
      innerPadding = innerPadding,
      artist = selectedArtist,
      onBack = { onSelectArtist(null) },
      onSelectAlbum = onJumpToAlbumFromArtist,
      onPlayTracks = onPlayTrack
    ) { track, index ->
      TrackRowItem(
        track = track,
        isPlayingTrack = track.id == activeTrackId,
        onClick = { onPlayTrack(selectedArtist.tracks, index) },
        onPlayNext = { onPlayNext(track) },
        onAddToQueue = { onAddToQueue(track) },
        onAddToPlaylist = { onAddToPlaylist(track) },
        onToggleFavorite = { onToggleFavorite(track) },
        onDownloadTrack = { onDownloadTrack(track) },
        onRemoveOfflineTrack = { onRemoveOfflineTrack(track) },
        onDelete = { onDeleteTrack(track) }
      )
    }
    return
  }

  if (filter == LibraryFilter.PLAYLISTS && selectedPlaylistId != null) {
    BackHandler { onSelectPlaylist(null) }
    if (selectedPlaylistId == PlaylistRepository.SMART_FAVORITES_ID) {
      PlaylistDetailContent(
        innerPadding = innerPadding,
        title = "Bài hát yêu thích",
        subtitle = "Playlist thông minh • ${favoriteTracks.size} bài hát",
        coverUrl = null,
        isSmartFavorites = true,
        tracks = favoriteTracks,
        activeTrackId = activeTrackId,
        onBack = { onSelectPlaylist(null) },
        onRename = null,
        onDelete = null,
        onDownloadAll = { onDownloadTracksBatch("Bài hát yêu thích", favoriteTracks) },
        onPlayTracks = onPlayTrack,
        onMoveTrack = null,
        onRemoveTrack = { track -> onToggleFavorite(track) }
      )
      return
    }
    val chosenSummary = playlistSummaries.firstOrNull { it.playlist.id == selectedPlaylistId }
    if (chosenSummary != null) {
      val playlistTracks by playlistRepository
        .observeTracksForPlaylist(chosenSummary.playlist.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

      PlaylistDetailContent(
        innerPadding = innerPadding,
        title = chosenSummary.playlist.name,
        subtitle = buildString {
          append("${playlistTracks.size} bài hát")
          chosenSummary.playlist.description?.takeIf { it.isNotBlank() }?.let { append(" • $it") }
        },
        coverUrl = chosenSummary.coverUrl,
        isSmartFavorites = false,
        tracks = playlistTracks,
        activeTrackId = activeTrackId,
        onBack = { onSelectPlaylist(null) },
        onRename = { onRenamePlaylist(chosenSummary.playlist) },
        onDelete = { onDeletePlaylist(chosenSummary.playlist) },
        onDownloadAll = { onDownloadTracksBatch(chosenSummary.playlist.name, playlistTracks) },
        onPlayTracks = onPlayTrack,
        onMoveTrack = { from, to ->
          scope.launch { playlistRepository.moveTrackInPlaylist(chosenSummary.playlist.id, from, to) }
        },
        onRemoveTrack = { track ->
          scope.launch { playlistRepository.removeTrackFromPlaylist(chosenSummary.playlist.id, track.id) }
        }
      )
      return
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(innerPadding)
  ) {
    OutlinedTextField(
      value = searchQuery,
      onValueChange = onSearchQueryChange,
      placeholder = { Text("Tìm bài hát, nghệ sĩ, album...") },
      leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
      trailingIcon = {
        if (searchQuery.isNotEmpty()) {
          IconButton(onClick = { onSearchQueryChange("") }) {
            Icon(Icons.Rounded.Close, contentDescription = "Xóa tìm kiếm")
          }
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(24.dp),
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 4.dp)
    )

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      FilterChip(
        selected = filter == LibraryFilter.TRACKS,
        onClick = { onFilterChange(LibraryFilter.TRACKS) },
        label = { Text("Bài hát (${tracks.size})") },
        leadingIcon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(16.dp)) }
      )
      FilterChip(
        selected = filter == LibraryFilter.ALBUMS,
        onClick = { onFilterChange(LibraryFilter.ALBUMS) },
        label = { Text("Album (${albums.size})") },
        leadingIcon = { Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(16.dp)) }
      )
      FilterChip(
        selected = filter == LibraryFilter.ARTISTS,
        onClick = { onFilterChange(LibraryFilter.ARTISTS) },
        label = { Text("Ca sĩ (${artists.size})") },
        leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(16.dp)) }
      )
      FilterChip(
        selected = filter == LibraryFilter.PLAYLISTS,
        onClick = { onFilterChange(LibraryFilter.PLAYLISTS) },
        label = { Text("Playlist (${playlistSummaries.size})") },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp)) }
      )
      val offlineTracks = remember(tracks) {
        tracks.filter {
          it.downloadState == DownloadState.DOWNLOADED.name ||
            it.provider == CloudProviderType.LOCAL.dbValue
        }
      }
      val youTubeTracks = remember(tracks) {
        tracks.filter { it.provider == CloudProviderType.YOUTUBE.dbValue }
      }
      FilterChip(
        selected = filter == LibraryFilter.OFFLINE,
        onClick = { onFilterChange(LibraryFilter.OFFLINE) },
        label = { Text("Offline (${offlineTracks.size})") },
        leadingIcon = { Icon(Icons.Rounded.OfflinePin, contentDescription = null, modifier = Modifier.size(16.dp)) }
      )
      FilterChip(
        selected = filter == LibraryFilter.YOUTUBE,
        onClick = { onFilterChange(LibraryFilter.YOUTUBE) },
        label = { Text("YouTube (${youTubeTracks.size})") },
        leadingIcon = { Icon(Icons.Rounded.SmartDisplay, contentDescription = null, modifier = Modifier.size(16.dp)) }
      )
    }

    when (filter) {
      LibraryFilter.PLAYLISTS -> {
        val visiblePlaylists = remember(playlistSummaries, searchQuery) {
          if (searchQuery.isBlank()) playlistSummaries
          else {
            val q = searchQuery.trim().lowercase()
            playlistSummaries.filter { it.playlist.name.lowercase().contains(q) }
          }
        }
        PlaylistCollectionView(
          favoritesCount = favoriteTracks.size,
          playlists = visiblePlaylists,
          onOpenFavorites = { onSelectPlaylist(PlaylistRepository.SMART_FAVORITES_ID) },
          onPlayFavorites = { if (favoriteTracks.isNotEmpty()) onPlayTrack(favoriteTracks, 0) },
          onCreatePlaylist = onCreatePlaylist,
          onOpenPlaylist = { summary -> onSelectPlaylist(summary.playlist.id) },
          onPlayPlaylist = { summary ->
            scope.launch {
              val plTracks = playlistRepository.observeTracksForPlaylist(summary.playlist.id).first()
              if (plTracks.isNotEmpty()) {
                onPlayTrack(plTracks, 0)
              } else {
                onSelectPlaylist(summary.playlist.id)
              }
            }
          },
          onRenamePlaylist = onRenamePlaylist,
          onDeletePlaylist = onDeletePlaylist
        )
      }

      LibraryFilter.ALBUMS -> {
        if (albums.isEmpty()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Text(
              text = if (searchQuery.isBlank()) "Chưa có Album nào" else "Không tìm thấy Album phù hợp",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold
            )
            if (searchQuery.isBlank()) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddDirectUrl) { Text("Thêm Link Thư mục") }
                FilledTonalButton(onClick = onScanLocal) { Text("Quét nhạc máy") }
              }
            }
          }
        } else {
          AlbumCollectionView(
            albums = albums,
            sortOption = albumSortOption,
            onSortOptionChange = onAlbumSortOptionChange,
            isGridView = isAlbumGridView,
            onToggleGridView = onToggleAlbumGridView,
            onSelectAlbum = { album -> onSelectAlbum(album.key) },
            onPlayAlbum = { album -> onPlayTrack(album.tracks, 0) },
            onRenameAlbum = onRenameAlbum,
            onDownloadAlbum = onDownloadAlbum,
            onCancelDownloadAlbum = onCancelDownloadAlbum,
            onRemoveOfflineAlbum = onRemoveOfflineAlbum,
            onDeleteAlbum = onDeleteAlbum,
            onDeleteAlbumsBatch = onDeleteAlbumsBatch,
            onCleanupAlbumDuplicates = onCleanupAlbumDuplicates,
            onCleanupAllAlbumDuplicates = onCleanupAllAlbumDuplicates,
            hideDuplicateBanner = hideDuplicateBanner,
            onDismissDuplicateBanner = onHideDuplicateBannerForever
          )
        }
      }

      LibraryFilter.ARTISTS -> {
        if (artists.isEmpty()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Text(
              text = if (searchQuery.isBlank()) "Chưa có Ca sĩ nào" else "Không tìm thấy Ca sĩ phù hợp",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold
            )
          }
        } else {
          ArtistCollectionView(
            artists = artists,
            onSelectArtist = { artist -> onSelectArtist(artist.key) },
            onPlayArtist = { artist -> onPlayTrack(artist.tracks, 0) }
          )
        }
      }

      LibraryFilter.OFFLINE, LibraryFilter.YOUTUBE, LibraryFilter.TRACKS -> {
        val displayedTracks = remember(tracks, filter) {
          when (filter) {
            LibraryFilter.OFFLINE -> tracks.filter {
              it.downloadState == DownloadState.DOWNLOADED.name ||
                it.provider == CloudProviderType.LOCAL.dbValue
            }
            LibraryFilter.YOUTUBE -> tracks.filter { it.provider == CloudProviderType.YOUTUBE.dbValue }
            else -> tracks
          }
        }
        if (displayedTracks.isEmpty()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Text(
              text = when {
                searchQuery.isNotBlank() -> "Không tìm thấy kết quả phù hợp"
                filter == LibraryFilter.OFFLINE -> "Chưa có bài nhạc Offline nào"
                filter == LibraryFilter.YOUTUBE -> "Chưa có bài nhạc YouTube nào"
                else -> "Chưa có bài hát nào trong thư viện"
              },
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold
            )
            if (searchQuery.isBlank()) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (filter == LibraryFilter.YOUTUBE) {
                  Button(onClick = onAddDirectUrl) { Text("Thêm link YouTube") }
                } else {
                  Button(onClick = onScanLocal) { Text("Quét nhạc máy") }
                  FilledTonalButton(onClick = onAddDirectUrl) { Text("Thêm Link / Thư mục") }
                }
              }
            }
          }
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            itemsIndexed(displayedTracks, key = { _, t -> t.id }) { index, track ->
              TrackRowItem(
                track = track,
                isPlayingTrack = track.id == activeTrackId,
                onClick = { onPlayTrack(displayedTracks, index) },
                onPlayNext = { onPlayNext(track) },
                onAddToQueue = { onAddToQueue(track) },
                onAddToPlaylist = { onAddToPlaylist(track) },
                onToggleFavorite = { onToggleFavorite(track) },
                onDownloadTrack = { onDownloadTrack(track) },
                onRemoveOfflineTrack = { onRemoveOfflineTrack(track) },
                onDelete = { onDeleteTrack(track) }
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AlbumDetailContent(
  innerPadding: PaddingValues,
  album: AlbumGroup,
  activeTrackId: String?,
  onBack: () -> Unit,
  onRenameAlbum: () -> Unit,
  isRescanningAlbum: Boolean,
  onRescanAlbum: () -> Unit,
  onDeleteAlbum: () -> Unit,
  onCleanupAlbumDuplicates: () -> Unit = {},
  hideDuplicateBanner: Boolean = false,
  onHideDuplicateBannerForever: (() -> Unit)? = null,
  onDownloadAlbum: () -> Unit,
  onCancelDownloadAlbum: () -> Unit,
  onRemoveOfflineAlbum: () -> Unit,
  onPlayTrack: (List<TrackEntity>, Int) -> Unit,
  onPlayNext: (TrackEntity) -> Unit,
  onAddToQueue: (TrackEntity) -> Unit,
  onAddToPlaylist: (TrackEntity) -> Unit,
  onToggleFavorite: (TrackEntity) -> Unit,
  onDownloadTrack: (TrackEntity) -> Unit,
  onRemoveOfflineTrack: (TrackEntity) -> Unit,
  onDeleteTrack: (TrackEntity) -> Unit
) {
  val dlSummary = remember(album.tracks) { AlbumDownloadSummary.fromTracks(album.tracks) }
  val albumDuplicates = remember(album) { AlbumDuplicateFinder.findDuplicatesInAlbum(album) }
  var showConfirmClearAlbumOffline by remember { mutableStateOf(false) }

  if (showConfirmClearAlbumOffline) {
    AlertDialog(
      onDismissRequest = { showConfirmClearAlbumOffline = false },
      title = { Text("Xóa file đã tải của Album?") },
      text = {
        Text(
          "Xóa ${dlSummary.downloadedCount} file nhạc Offline của Album \"${album.name}\" để giải phóng bộ nhớ? " +
            "Các bài hát vẫn còn trong thư viện và có thể phát trực tuyến lại bất cứ lúc nào."
        )
      },
      confirmButton = {
        TextButton(onClick = {
          showConfirmClearAlbumOffline = false
          onRemoveOfflineAlbum()
        }) {
          Text("Xóa file đã tải")
        }
      },
      dismissButton = {
        TextButton(onClick = { showConfirmClearAlbumOffline = false }) { Text("Hủy") }
      }
    )
  }

  val totalAlbumBytes = remember(album.tracks) {
    album.tracks.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
  }
  val hasCloudRescan = album.provider != CloudProviderType.LOCAL &&
    (album.savedSourceId != null || album.tracks.any { it.savedSourceId != null })

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(innerPadding),
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    item {
      // Dedicated full-width navigation & action toolbar (leaves 100% width for Album title below!)
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        IconButton(onClick = onBack) {
          Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại danh sách Album")
        }
        Text(
          text = "Album",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f)
        )
        if (hasCloudRescan) {
          IconButton(
            onClick = onRescanAlbum,
            enabled = !isRescanningAlbum
          ) {
            if (isRescanningAlbum) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Rounded.Refresh, contentDescription = "Quét lại thư mục Album")
            }
          }
        }
        IconButton(onClick = onRenameAlbum) {
          Icon(Icons.Rounded.Edit, contentDescription = "Đổi tên Album")
        }
        IconButton(onClick = onDeleteAlbum) {
          Icon(Icons.Rounded.DeleteOutline, contentDescription = "Xóa Album")
        }
      }
    }

    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
          containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
          ) {
            TrackArtworkBox(
              artworkUrl = album.artworkUrl,
              modifier = Modifier.size(88.dp),
              cornerRadiusDp = 16
            )
            Spacer(Modifier.width(14.dp))
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Text(
                text = album.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
              )
              val sizeSuffix = if (totalAlbumBytes > 0L) {
                " • ${OfflineDownloadManager.formatBytes(totalAlbumBytes)}"
              } else ""
              Text(
                text = "${album.trackCount} bài hát • ${album.provider.displayName}$sizeSuffix",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
              )
              if (album.subtitle.isNotBlank() && !album.subtitle.equals(album.provider.displayName, ignoreCase = true)) {
                Text(
                  text = album.subtitle,
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { onPlayTrack(album.tracks, 0) },
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Phát Album")
            }
            FilledTonalButton(
              onClick = { onPlayTrack(album.tracks.shuffled(), 0) },
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Ngẫu nhiên")
            }
          }

          if (dlSummary.hasCloudTracks) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              when {
                dlSummary.isDownloading -> {
                  OutlinedButton(
                    onClick = onCancelDownloadAlbum,
                    modifier = Modifier.weight(1f)
                  ) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(14.dp),
                      strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                      imageVector = Icons.Rounded.StopCircle,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Dừng tải (${dlSummary.downloadedCount}/${dlSummary.cloudTrackCount})")
                  }
                }
                dlSummary.isFullyDownloaded -> {
                  OutlinedButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.weight(1f)
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.OfflinePin,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Đã tải (${dlSummary.downloadedCount}/${dlSummary.cloudTrackCount})")
                  }
                }
                else -> {
                  OutlinedButton(
                    onClick = onDownloadAlbum,
                    modifier = Modifier.weight(1f)
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Download,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                      if (dlSummary.hasDownloadedFiles) "Tải tiếp (${dlSummary.remainingCount})"
                      else "Tải cả Album"
                    )
                  }
                }
              }

              if (dlSummary.hasDownloadedFiles) {
                OutlinedButton(
                  onClick = { showConfirmClearAlbumOffline = true }
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Xóa file đã tải",
                    modifier = Modifier.size(18.dp)
                  )
                  Spacer(Modifier.width(4.dp))
                  Text("Xóa đã tải")
                }
              }
            }
          }

          if (albumDuplicates != null && !hideDuplicateBanner) {
            var dismissedAlbumDup by remember(album.key) { mutableStateOf(false) }
            if (!dismissedAlbumDup) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                FilledTonalButton(
                  onClick = onCleanupAlbumDuplicates,
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(
                    imageVector = Icons.Rounded.HighQuality,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                  )
                  Spacer(Modifier.width(6.dp))
                  Text(
                    text = "Lọc ${albumDuplicates.duplicateTrackCount} bài trùng (giữ bản chất lượng hơn)",
                    maxLines = 2
                  )
                }
                IconButton(
                  onClick = {
                    dismissedAlbumDup = true
                    onHideDuplicateBannerForever?.invoke()
                  }
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Ẩn gợi ý lọc trùng"
                  )
                }
              }
            }
          }
        }
      }
    }

    itemsIndexed(album.tracks, key = { _, t -> t.id }) { index, track ->
      TrackRowItem(
        track = track,
        isPlayingTrack = track.id == activeTrackId,
        onClick = { onPlayTrack(album.tracks, index) },
        onPlayNext = { onPlayNext(track) },
        onAddToQueue = { onAddToQueue(track) },
        onAddToPlaylist = { onAddToPlaylist(track) },
        onToggleFavorite = { onToggleFavorite(track) },
        onDownloadTrack = { onDownloadTrack(track) },
        onRemoveOfflineTrack = { onRemoveOfflineTrack(track) },
        onDelete = { onDeleteTrack(track) }
      )
    }
  }
}

@Composable
private fun SourcesTab(
  innerPadding: PaddingValues,
  sources: List<SavedSourceEntity>,
  driveAccounts: List<CloudAccountEntity>,
  isDriveConfigured: Boolean,
  isConnectingDrive: Boolean,
  onConnectGoogleDrive: () -> Unit,
  onBrowseDriveAccount: (CloudAccountEntity) -> Unit,
  onDisconnectDriveAccount: (CloudAccountEntity) -> Unit,
  onOpenFolderAlbum: (SavedSourceEntity) -> Unit,
  onRenameFolderSource: (SavedSourceEntity) -> Unit,
  rescanningSourceId: String?,
  isRescanningAll: Boolean,
  rescanAllProgressText: String?,
  onRescanAllSources: () -> Unit,
  onRescanFolderSource: (SavedSourceEntity) -> Unit,
  onScanLocal: () -> Unit,
  onAddDirectUrl: () -> Unit,
  onSeedDemoStreams: () -> Unit,
  fshareVipEmail: String?,
  onOpenFshareVipConfig: () -> Unit,
  onDeleteSource: (SavedSourceEntity) -> Unit,
  onDeleteSourcesBatch: (List<SavedSourceEntity>) -> Unit = {},
  onDeleteOriginGroup: (SourceOriginGroup) -> Unit = {},
  onCopySourceToPersonalDrive: (SavedSourceEntity) -> Unit = {},
  onCopyOriginGroupToPersonalDrive: (SourceOriginGroup) -> Unit = {}
) {
  var isSourceSelectionMode by remember { mutableStateOf(false) }
  var selectedSourceIds by remember { mutableStateOf(emptySet<String>()) }
  var groupSourcesByOrigin by rememberSaveable { mutableStateOf(true) }
  var expandedOriginKeys by remember { mutableStateOf(emptySet<String>()) }
  var accountsExpanded by rememberSaveable { mutableStateOf(false) }
  val originGroupsByKey = remember(sources) { SourceOriginGrouper.groupByRootOrigin(sources) }
  val toggleSourceSelection: (SavedSourceEntity) -> Unit = { src ->
    selectedSourceIds = if (src.id in selectedSourceIds) selectedSourceIds - src.id else selectedSourceIds + src.id
  }
  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(innerPadding),
    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    // Primary quick actions RIGHT AT THE TOP (Add YouTube/Cloud Link + Scan Local)
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onAddDirectUrl, modifier = Modifier.weight(1.4f)) {
          Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Thêm Link (YouTube / Cloud)", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(onClick = onScanLocal, modifier = Modifier.weight(0.9f)) {
          Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text("Quét máy", maxLines = 1)
        }
      }
    }

    // Compact collapsible Cloud Accounts card (Google Drive & Fshare VIP)
    item {
      val accountSummary = buildString {
        if (driveAccounts.isNotEmpty()) {
          append("Drive: ${driveAccounts.first().accountEmail ?: driveAccounts.first().accountLabel}")
          if (driveAccounts.size > 1) append(" (+${driveAccounts.size - 1})")
        } else {
          append("Drive: chưa đăng nhập")
        }
        if (!fshareVipEmail.isNullOrBlank()) {
          append(" • Fshare VIP")
        }
      }
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
          containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { accountsExpanded = !accountsExpanded },
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(
              imageVector = if (driveAccounts.isNotEmpty() || !fshareVipEmail.isNullOrBlank()) {
                Icons.Rounded.CloudDone
              } else {
                Icons.Rounded.CloudQueue
              },
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Tài khoản Cloud (Drive & Fshare)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
              )
              Text(
                text = accountSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
            if (!accountsExpanded && driveAccounts.isNotEmpty()) {
              FilledTonalButton(
                onClick = { onBrowseDriveAccount(driveAccounts.first()) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
              ) {
                Text("Duyệt", style = MaterialTheme.typography.labelMedium)
              }
              Spacer(Modifier.width(4.dp))
            }
            Icon(
              imageVector = if (accountsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = if (accountsExpanded) "Thu gọn" else "Mở rộng",
              tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }

          AnimatedVisibility(visible = accountsExpanded) {
            Column(
              modifier = Modifier.padding(top = 12.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
              if (!isDriveConfigured) {
                Text(
                  text = "Chưa cấu hình GOOGLE_OAUTH_CLIENT_ID — bấm đăng nhập để xem hướng dẫn.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              driveAccounts.forEach { account ->
                Surface(
                  modifier = Modifier.fillMaxWidth(),
                  shape = RoundedCornerShape(12.dp),
                  color = MaterialTheme.colorScheme.surface
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = account.accountLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                      )
                      if (!account.accountEmail.isNullOrBlank()) {
                        Text(
                          text = account.accountEmail,
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis
                        )
                      }
                    }
                    FilledTonalButton(
                      onClick = { onBrowseDriveAccount(account) },
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                      Text("Duyệt", style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.width(6.dp))
                    TextButton(
                      onClick = { onDisconnectDriveAccount(account) },
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                      Text("Thoát", style = MaterialTheme.typography.labelMedium)
                    }
                  }
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Button(
                  onClick = onConnectGoogleDrive,
                  enabled = !isConnectingDrive,
                  modifier = Modifier.weight(1f),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                  if (isConnectingDrive) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(16.dp),
                      strokeWidth = 2.dp,
                      color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Đang kết nối...", maxLines = 1)
                  } else {
                    Text(
                      if (driveAccounts.isEmpty()) "Đăng nhập Drive" else "+ Thêm Drive",
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                  }
                }
                OutlinedButton(
                  onClick = onOpenFshareVipConfig,
                  modifier = Modifier.weight(1f),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                  Text(
                    if (!fshareVipEmail.isNullOrBlank()) "Fshare VIP ✓" else "Fshare VIP",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
              }
            }
          }
        }
      }
    }
    item {
      val hasCloudSources = sources.any { it.sourceType != SourceType.LOCAL_FOLDER.name }
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "Địa chỉ nguồn đã lưu (${sources.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
          )
          Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            if (sources.size >= 2) {
              IconButton(
                onClick = {
                  isSourceSelectionMode = !isSourceSelectionMode
                  if (!isSourceSelectionMode) selectedSourceIds = emptySet()
                },
                modifier = Modifier.size(36.dp)
              ) {
                Icon(
                  imageVector = Icons.Rounded.CheckBox,
                  contentDescription = "Chọn nhiều nguồn để xóa",
                  tint = if (isSourceSelectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
            if (hasCloudSources) {
              FilledTonalButton(
                onClick = onRescanAllSources,
                enabled = !isRescanningAll && rescanningSourceId == null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
              ) {
                if (isRescanningAll) {
                  CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                  Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("Quét tất cả", style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }
        if (isSourceSelectionMode) {
          val selectedSources = sources.filter { it.id in selectedSourceIds }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = selectedSourceIds.size == sources.size && sources.isNotEmpty(),
                onClick = {
                  selectedSourceIds = if (selectedSourceIds.size == sources.size) emptySet()
                  else sources.map { it.id }.toSet()
                },
                label = { Text("Chọn tất cả", style = MaterialTheme.typography.labelMedium) }
              )
              FilterChip(
                selected = false,
                onClick = { selectedSourceIds = emptySet() },
                label = { Text("Bỏ chọn", style = MaterialTheme.typography.labelMedium) }
              )
            }
            Button(
              onClick = {
                if (selectedSources.isNotEmpty()) {
                  onDeleteSourcesBatch(selectedSources)
                  selectedSourceIds = emptySet()
                  isSourceSelectionMode = false
                }
              },
              enabled = selectedSources.isNotEmpty(),
              colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
              ),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
              Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Xóa (${selectedSources.size})", style = MaterialTheme.typography.labelMedium)
            }
          }
        }
        if (isRescanningAll && !rescanAllProgressText.isNullOrBlank()) {
          Text(
            text = rescanAllProgressText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
        }
        if (originGroupsByKey.isNotEmpty() && !isSourceSelectionMode) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = groupSourcesByOrigin,
              onClick = { groupSourcesByOrigin = !groupSourcesByOrigin },
              label = {
                Text(
                  text = if (groupSourcesByOrigin) "📂 Đang gom theo nhóm nguồn (${originGroupsByKey.size})"
                  else "📋 Danh sách phẳng",
                  style = MaterialTheme.typography.labelMedium
                )
              }
            )
          }
        }
      }
    }
    if (sources.isEmpty()) {
      item {
        Text(
          text = "Chưa có địa chỉ nguồn nào được lưu. Đăng nhập Google Drive để lưu thư mục nhạc hoặc bấm \"Thêm Link\" để dán link chia sẻ Google Drive / Dropbox.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    } else if (groupSourcesByOrigin && originGroupsByKey.isNotEmpty() && !isSourceSelectionMode) {
      val groupedSourceIds = originGroupsByKey.values.flatMap { it.sources.map { s -> s.id } }.toSet()
      val multiGroups = originGroupsByKey.values.sortedByDescending { it.sources.size }
      val standaloneSources = sources.filterNot { it.id in groupedSourceIds }

      itemsIndexed(multiGroups, key = { _, g -> "group_${g.originKey}" }) { _, group ->
        val isExpanded = group.originKey in expandedOriginKeys
        val canCopyGroup = group.sources.any { SourceOriginGrouper.isGoogleDriveCopyCandidate(it) }
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
          ),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  expandedOriginKeys = if (isExpanded) expandedOriginKeys - group.originKey
                  else expandedOriginKeys + group.originKey
                },
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
              )
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = group.originLabel,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = "${group.sources.size} Album/thư mục con • Bấm để ${if (isExpanded) "thu gọn" else "mở danh sách"}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.End,
              verticalAlignment = Alignment.CenterVertically
            ) {
              if (canCopyGroup) {
                TextButton(
                  onClick = { onCopyOriginGroupToPersonalDrive(group) },
                  enabled = rescanningSourceId == null && !isRescanningAll,
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                  Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Chép cả nhóm về Drive", style = MaterialTheme.typography.labelMedium)
                }
              }
              TextButton(
                onClick = {
                  expandedOriginKeys = if (isExpanded) expandedOriginKeys - group.originKey
                  else expandedOriginKeys + group.originKey
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
              ) {
                Text(
                  text = if (isExpanded) "Thu gọn" else "Xem ${group.sources.size} album",
                  style = MaterialTheme.typography.labelMedium
                )
              }
              TextButton(
                onClick = { onDeleteOriginGroup(group) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
              ) {
                Icon(
                  Icons.Rounded.DeleteOutline,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                  tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(4.dp))
                Text(
                  "Xóa nhóm (${group.sources.size})",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.error
                )
              }
            }
            if (isExpanded) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                group.sources.forEach { childSrc ->
                  val canCopyChild = SourceOriginGrouper.isGoogleDriveCopyCandidate(childSrc)
                  Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier
                      .fillMaxWidth()
                      .clickable { onOpenFolderAlbum(childSrc) }
                  ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                      Text(
                        text = childSrc.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                      )
                      Row(
                        modifier = Modifier
                          .fillMaxWidth()
                          .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.End
                      ) {
                        if (canCopyChild) {
                          TextButton(
                            onClick = { onCopySourceToPersonalDrive(childSrc) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                          ) {
                            Text("Chép về Drive", style = MaterialTheme.typography.labelSmall)
                          }
                        }
                        TextButton(
                          onClick = { onRescanFolderSource(childSrc) },
                          enabled = rescanningSourceId == null,
                          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                          Text("Quét lại", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(
                          onClick = { onDeleteSource(childSrc) },
                          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                          Text("Xóa", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      if (standaloneSources.isNotEmpty()) {
        itemsIndexed(standaloneSources, key = { _, s -> "single_${s.id}" }) { _, source ->
          val isFolderSource = SourceType.fromDb(source.sourceType) == SourceType.FOLDER
          val canCopyToPersonalDrive = SourceOriginGrouper.isGoogleDriveCopyCandidate(source)
          Card(
            modifier = Modifier
              .fillMaxWidth()
              .then(if (isFolderSource) Modifier.clickable { onOpenFolderAlbum(source) } else Modifier)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 10.dp, bottom = if (isFolderSource) 6.dp else 12.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(
                  imageVector = if (isFolderSource) Icons.Rounded.Album else Icons.Rounded.Link,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = source.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                  )
                  Text(
                    text = source.remotePath ?: source.streamUrl ?: source.sourceType,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
                if (!isFolderSource) {
                  IconButton(onClick = { onDeleteSource(source) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Xóa nguồn", modifier = Modifier.size(20.dp))
                  }
                }
              }
              if (isFolderSource) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 4.dp),
                  horizontalArrangement = Arrangement.End
                ) {
                  if (canCopyToPersonalDrive) {
                    TextButton(
                      onClick = { onCopySourceToPersonalDrive(source) },
                      enabled = rescanningSourceId == null && !isRescanningAll,
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                      Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Chép về Drive tôi", style = MaterialTheme.typography.labelMedium)
                    }
                  }
                  TextButton(
                    onClick = { onRescanFolderSource(source) },
                    enabled = rescanningSourceId == null,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                  ) {
                    Text("Quét lại", style = MaterialTheme.typography.labelMedium)
                  }
                  TextButton(
                    onClick = { onRenameFolderSource(source) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                  ) {
                    Text("Đổi tên", style = MaterialTheme.typography.labelMedium)
                  }
                  TextButton(
                    onClick = { onDeleteSource(source) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                  ) {
                    Text("Xóa", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                  }
                }
              }
            }
          }
        }
      }
    } else {
      itemsIndexed(sources, key = { _, s -> s.id }) { _, source ->
        val isFolderSource = SourceType.fromDb(source.sourceType) == SourceType.FOLDER
        val isSelected = source.id in selectedSourceIds
        val rootOriginLabel = SourceOriginGrouper.resolveRootOriginLabel(source)
        val originGroup = rootOriginLabel?.lowercase()?.let { originGroupsByKey[it] }
        val canCopyToPersonalDrive = SourceOriginGrouper.isGoogleDriveCopyCandidate(source)
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .then(
              if (isSourceSelectionMode) Modifier.clickable { toggleSourceSelection(source) }
              else if (isFolderSource) Modifier.clickable { onOpenFolderAlbum(source) }
              else Modifier
            ),
          colors = if (isSelected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
          } else {
            CardDefaults.cardColors()
          }
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(start = 14.dp, top = 12.dp, end = 10.dp, bottom = if (isFolderSource) 6.dp else 12.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically
            ) {
              if (isSourceSelectionMode) {
                Checkbox(
                  checked = isSelected,
                  onCheckedChange = { toggleSourceSelection(source) }
                )
              } else {
                Icon(
                  imageVector = if (isFolderSource) Icons.Rounded.Album else Icons.Rounded.Link,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary
                )
              }
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = source.displayName,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = if (isFolderSource) {
                    "Album thư mục • ${source.remotePath ?: source.streamUrl ?: "Google Drive"}"
                  } else {
                    source.streamUrl ?: source.remotePath ?: source.sourceType
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                if (originGroup != null) {
                  Text(
                    text = "Trích từ nguồn gốc: ${originGroup.originLabel} (${originGroup.sources.size} album)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
              }
              if (!isFolderSource && !isSourceSelectionMode) {
                IconButton(
                  onClick = { onDeleteSource(source) },
                  modifier = Modifier.size(36.dp)
                ) {
                  Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Xóa nguồn",
                    modifier = Modifier.size(20.dp)
                  )
                }
              }
            }
            if (isFolderSource && !isSourceSelectionMode) {
              val isRescanningThis = rescanningSourceId == source.id
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState())
                  .padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
              ) {
                if (canCopyToPersonalDrive) {
                  TextButton(
                    onClick = { onCopySourceToPersonalDrive(source) },
                    enabled = rescanningSourceId == null && !isRescanningAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                  ) {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chép về Drive tôi", style = MaterialTheme.typography.labelMedium)
                  }
                }
                TextButton(
                  onClick = { onRescanFolderSource(source) },
                  enabled = rescanningSourceId == null,
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                  if (isRescanningThis) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                  } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                  }
                  Spacer(Modifier.width(4.dp))
                  Text("Quét lại", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                  onClick = { onRenameFolderSource(source) },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                  Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Đổi tên", style = MaterialTheme.typography.labelMedium)
                }
                if (originGroup != null) {
                  TextButton(
                    onClick = { onDeleteOriginGroup(originGroup) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                  ) {
                    Icon(
                      Icons.Rounded.DeleteOutline,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                      tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                      "Xóa cả nhóm (${originGroup.sources.size})",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.error
                    )
                  }
                }
                TextButton(
                  onClick = { onDeleteSource(source) },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                  Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.error
                  )
                  Spacer(Modifier.width(4.dp))
                  Text(
                    "Xóa",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsTab(
  innerPadding: PaddingValues,
  updateState: AppUpdateState,
  eqState: EqState,
  cloudSyncState: CloudSyncUiState,
  themeMode: ThemeMode,
  dynamicColor: Boolean,
  audioProSettings: AudioProSettings,
  driveQuotaBypassEnabled: Boolean,
  hideLyricsRenameSuggestion: Boolean = false,
  hideDuplicateBanner: Boolean = false,
  onToggleHideLyricsRenameSuggestion: (Boolean) -> Unit = {},
  onToggleHideDuplicateBanner: (Boolean) -> Unit = {},
  onToggleDriveQuotaBypass: (Boolean) -> Unit,
  isBackupBusy: Boolean,
  aiKeyConfigured: Boolean,
  aiMaskedKey: String?,
  fingerprintConfigured: Boolean,
  fingerprintSummary: String,
  offlineCacheStats: OfflineCacheStats,
  offlineCachedCount: Int,
  onCheckForUpdates: () -> Unit,
  onStartUpdateDownload: (AppReleaseInfo) -> Unit,
  onOpenCloudAuth: () -> Unit,
  onSyncCloudNow: () -> Unit,
  onReconcileLibrary: () -> Unit = {},
  onSignOutCloud: () -> Unit,
  onToggleSyncTracksMetadata: (Boolean) -> Unit,
  onToggleSyncLyrics: (Boolean) -> Unit = {},
  onOpenSyncPassphraseDialog: () -> Unit,
  onOpenLinkTvDialog: () -> Unit,
  onOpenTvPreview: () -> Unit,
  onSelectThemeMode: (ThemeMode) -> Unit,
  onToggleDynamicColor: (Boolean) -> Unit,
  onToggleSkipSilence: (Boolean) -> Unit,
  onSelectCrossfadeSeconds: (Int) -> Unit,
  onExportBackup: () -> Unit,
  onImportBackup: () -> Unit,
  onOpenAiConfig: () -> Unit,
  onOpenFingerprintConfig: () -> Unit,
  onOpenEqualizer: () -> Unit,
  onRequestClearOfflineCache: () -> Unit,
  onOpenAboutDonate: () -> Unit
) {
  val isCheckingUpdate = updateState is AppUpdateState.Checking
  var expandAudioPro by rememberSaveable { mutableStateOf(false) }
  var expandCloudSync by rememberSaveable { mutableStateOf(false) }
  var expandAppearance by rememberSaveable { mutableStateOf(false) }
  var expandSuggestions by rememberSaveable { mutableStateOf(false) }
  var expandBackup by rememberSaveable { mutableStateOf(false) }
  var expandDriveQuotaInfo by rememberSaveable { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(innerPadding),
    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    // GROUP 1: ÂM THANH & LƯU TRỮ
    item {
      SettingsGroupCard(title = "Âm thanh & Lưu trữ") {
        SettingsRowItem(
          icon = Icons.Rounded.Equalizer,
          title = "Bộ tinh chỉnh 10-band EQ & Auto-EQ",
          subtitle = if (eqState.enabled) {
            "Đang bật • ${eqState.activePresetName} • ${eqState.activeDevice.displayName}"
          } else {
            "Đang tắt • ${eqState.activeDevice.displayName}"
          },
          subtitleHighlighted = eqState.enabled,
          onClick = onOpenEqualizer
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.Tune,
          title = "Phát nhạc nâng cao",
          subtitle = buildString {
            append(if (audioProSettings.skipSilenceEnabled) "Bỏ khoảng lặng: Bật" else "Bỏ khoảng lặng: Tắt")
            append(" • ")
            append(if (audioProSettings.crossfadeSeconds > 0) "Crossfade ${audioProSettings.crossfadeSeconds}s" else "Gapless")
          },
          trailingIcon = if (expandAudioPro) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          onClick = { expandAudioPro = !expandAudioPro }
        )
        AnimatedVisibility(visible = expandAudioPro) {
          Box(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            AudioProSettingsCard(
              settings = audioProSettings,
              onToggleSkipSilence = onToggleSkipSilence,
              onSelectCrossfadeSeconds = onSelectCrossfadeSeconds
            )
          }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.Storage,
          title = "Bộ nhớ đệm Offline",
          subtitle = "$offlineCachedCount bài đã tải • ${OfflineDownloadManager.formatBytes(offlineCacheStats.totalBytes)}",
          trailingContent = {
            if (offlineCacheStats.fileCount > 0 || offlineCachedCount > 0) {
              TextButton(onClick = onRequestClearOfflineCache) {
                Text("Xóa", color = MaterialTheme.colorScheme.error)
              }
            }
          },
          onClick = {
            if (offlineCacheStats.fileCount > 0 || offlineCachedCount > 0) {
              onRequestClearOfflineCache()
            }
          }
        )
      }
    }

    // GROUP 2: ĐỒNG BỘ & GIAO DIỆN
    item {
      SettingsGroupCard(title = "Đồng bộ & Giao diện") {
        SettingsRowItem(
          icon = Icons.Rounded.Sync,
          title = "Đồng bộ Đám mây & Liên kết TV",
          subtitle = if (cloudSyncState.isSignedIn) {
            cloudSyncState.userEmail?.takeIf { it.isNotBlank() } ?: "Đã đăng nhập tài khoản đồng bộ"
          } else {
            "Chưa đăng nhập • Chạm để mở cấu hình đồng bộ"
          },
          subtitleHighlighted = cloudSyncState.isSignedIn,
          trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
              if (cloudSyncState.isSignedIn) {
                FilledTonalButton(
                  onClick = onSyncCloudNow,
                  enabled = !cloudSyncState.isSyncing,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                  Text(if (cloudSyncState.isSyncing) "..." else "Đồng bộ", style = MaterialTheme.typography.labelMedium)
                }
              }
              Icon(
                imageVector = if (expandCloudSync) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
              )
            }
          },
          onClick = { expandCloudSync = !expandCloudSync }
        )
        AnimatedVisibility(visible = expandCloudSync) {
          Box(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            CloudSyncCard(
              syncState = cloudSyncState,
              onOpenAuthDialog = onOpenCloudAuth,
              onSyncNow = onSyncCloudNow,
              onReconcileLibrary = onReconcileLibrary,
              onSignOut = onSignOutCloud,
              onToggleSyncTracksMetadata = onToggleSyncTracksMetadata,
              onToggleSyncLyrics = onToggleSyncLyrics,
              onOpenSyncPassphraseDialog = onOpenSyncPassphraseDialog,
              onOpenLinkTvDialog = onOpenLinkTvDialog
            )
          }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.Palette,
          title = "Giao diện & Chế độ hiển thị",
          subtitle = "${themeMode.label}${if (dynamicColor) " • Material You" else ""}",
          trailingIcon = if (expandAppearance) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          onClick = { expandAppearance = !expandAppearance }
        )
        AnimatedVisibility(visible = expandAppearance) {
          Box(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            ThemeSettingsCard(
              themeMode = themeMode,
              dynamicColor = dynamicColor,
              onSelectThemeMode = onSelectThemeMode,
              onToggleDynamicColor = onToggleDynamicColor,
              onOpenTvPreview = onOpenTvPreview
            )
          }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.AutoAwesome,
          title = "Gợi ý nổi trên giao diện",
          subtitle = if (hideLyricsRenameSuggestion && hideDuplicateBanner) {
            "Đang ẩn tất cả gợi ý nổi"
          } else if (hideLyricsRenameSuggestion || hideDuplicateBanner) {
            "Đang ẩn 1 gợi ý"
          } else {
            "Đang bật gợi ý đổi tên lời & lọc trùng"
          },
          trailingIcon = if (expandSuggestions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          onClick = { expandSuggestions = !expandSuggestions }
        )
        AnimatedVisibility(visible = expandSuggestions) {
          Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text("Ẩn gợi ý đổi tên theo lời bài hát", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
              Switch(checked = hideLyricsRenameSuggestion, onCheckedChange = onToggleHideLyricsRenameSuggestion)
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text("Ẩn banner gợi ý lọc bài trùng", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
              Switch(checked = hideDuplicateBanner, onCheckedChange = onToggleHideDuplicateBanner)
            }
          }
        }
      }
    }

    // GROUP 3: CÔNG CỤ THÔNG MINH & NÂNG CAO
    item {
      SettingsGroupCard(title = "Công cụ thông minh & Nâng cao") {
        SettingsRowItem(
          icon = Icons.Rounded.AutoAwesome,
          title = "AI nhận diện lời bài hát",
          subtitle = if (aiKeyConfigured) "Đã nạp: ${aiMaskedKey.orEmpty()}" else "Chưa cấu hình (Gemini, OpenAI, Groq...)",
          subtitleHighlighted = aiKeyConfigured,
          onClick = onOpenAiConfig
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.GraphicEq,
          title = "Nhận diện sóng âm (AudD / ACRCloud)",
          subtitle = fingerprintSummary,
          subtitleHighlighted = fingerprintConfigured,
          onClick = onOpenFingerprintConfig
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.CloudQueue,
          title = "Vượt giới hạn lượt tải Google Drive",
          subtitle = if (driveQuotaBypassEnabled) "Đang bật • Chạm để xem lưu ý quyền ghi" else "Tự tạo bản sao tạm khi gặp lỗi quota 24h",
          trailingContent = {
            Switch(
              checked = driveQuotaBypassEnabled,
              onCheckedChange = onToggleDriveQuotaBypass
            )
          },
          onClick = { expandDriveQuotaInfo = !expandDriveQuotaInfo }
        )
        AnimatedVisibility(visible = expandDriveQuotaInfo) {
          Text(
            text = "Yêu cầu quyền ghi Google Drive (scope drive). Sau khi bật, hãy đăng xuất & đăng nhập lại Google Drive trong tab Nguồn Cloud để cấp quyền mới.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 52.dp, end = 16.dp, bottom = 12.dp)
          )
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.Backup,
          title = "Sao lưu & Khôi phục thư viện (JSON)",
          subtitle = "Xuất / nhập danh sách bài hát & playlist ngoại tuyến",
          trailingIcon = if (expandBackup) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          onClick = { expandBackup = !expandBackup }
        )
        AnimatedVisibility(visible = expandBackup) {
          Box(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            BackupRestoreCard(
              isBusy = isBackupBusy,
              onExportBackup = onExportBackup,
              onImportBackup = onImportBackup
            )
          }
        }
      }
    }

    // GROUP 4: ỨNG DỤNG
    item {
      SettingsGroupCard(title = "Ứng dụng") {
        val updateSubtitle = when (updateState) {
          is AppUpdateState.UpToDate -> {
            val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updateState.checkedAtEpochMs))
            "v${BuildConfig.VERSION_NAME} • Bản mới nhất (đã kiểm tra $timeStr)"
          }
          is AppUpdateState.UpdateAvailable -> "Có bản mới v${updateState.release.versionName} (Build ${updateState.release.versionCode})!"
          is AppUpdateState.Downloading -> "Đang tải v${updateState.release.versionName}: ${updateState.progressPercent}%..."
          is AppUpdateState.Error -> "Lỗi: ${updateState.message}"
          else -> "Phiên bản v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        }
        SettingsRowItem(
          icon = Icons.Rounded.SystemUpdate,
          title = "Cập nhật ứng dụng",
          subtitle = updateSubtitle,
          subtitleHighlighted = updateState is AppUpdateState.UpdateAvailable || updateState is AppUpdateState.UpToDate,
          trailingContent = {
            if (updateState is AppUpdateState.UpdateAvailable) {
              Button(
                onClick = { onStartUpdateDownload(updateState.release) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
              ) {
                Text("Cập nhật", style = MaterialTheme.typography.labelMedium)
              }
            } else {
              FilledTonalButton(
                onClick = onCheckForUpdates,
                enabled = !isCheckingUpdate,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
              ) {
                if (isCheckingUpdate) {
                  CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                  Text("Kiểm tra", style = MaterialTheme.typography.labelMedium)
                }
              }
            }
          },
          onClick = {
            if (updateState is AppUpdateState.UpdateAvailable) {
              onStartUpdateDownload(updateState.release)
            } else if (!isCheckingUpdate) {
              onCheckForUpdates()
            }
          }
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        SettingsRowItem(
          icon = Icons.Rounded.VolunteerActivism,
          title = "Giới thiệu & Ủng hộ",
          subtitle = "Tác giả, thư viện mã nguồn mở & ủng hộ dự án",
          onClick = onOpenAboutDonate
        )
      }
    }
  }
}

@Composable
private fun SettingsGroupCard(
  title: String,
  content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(
      text = title.uppercase(Locale.getDefault()),
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(start = 6.dp)
    )
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(16.dp),
      colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
      )
    ) {
      Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
  }
}

@Composable
private fun SettingsRowItem(
  icon: ImageVector,
  title: String,
  subtitle: String,
  subtitleHighlighted: Boolean = false,
  trailingIcon: ImageVector = Icons.Rounded.ChevronRight,
  trailingContent: (@Composable () -> Unit)? = null,
  onClick: () -> Unit
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 14.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(22.dp)
    )
    Spacer(Modifier.width(14.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = if (subtitleHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
      )
    }
    Spacer(Modifier.width(8.dp))
    if (trailingContent != null) {
      trailingContent()
    } else {
      Icon(
        imageVector = trailingIcon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp)
      )
    }
  }
}

@Composable
private fun TrackRowItem(
  track: TrackEntity,
  isPlayingTrack: Boolean,
  onClick: () -> Unit,
  onPlayNext: () -> Unit,
  onAddToQueue: () -> Unit,
  onAddToPlaylist: () -> Unit,
  onToggleFavorite: () -> Unit,
  onDownloadTrack: () -> Unit,
  onRemoveOfflineTrack: () -> Unit,
  onDelete: () -> Unit
) {
  var menuExpanded by remember { mutableStateOf(false) }
  val editTrackAction = LocalEditTrackAction.current
  val provider = CloudProviderType.fromDb(track.provider)
  val isLocalProvider = provider == CloudProviderType.LOCAL
  val downloadState = runCatching { DownloadState.valueOf(track.downloadState) }
    .getOrDefault(DownloadState.NOT_DOWNLOADED)

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    color = if (isPlayingTrack) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
    } else {
      MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
    },
    border = BorderStroke(
      width = 1.dp,
      color = if (isPlayingTrack) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
      } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
      }
    )
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      TrackArtworkBox(
        artworkUrl = track.artworkUrl,
        modifier = Modifier.size(46.dp),
        cornerRadiusDp = 10
      )

      Spacer(modifier = Modifier.width(10.dp))

      Column(modifier = Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isPlayingTrack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
          )
          if (!isLocalProvider) {
            when (downloadState) {
              DownloadState.DOWNLOADED -> {
                Spacer(Modifier.width(5.dp))
                Icon(
                  imageVector = Icons.Rounded.OfflinePin,
                  contentDescription = "Đã tải Offline",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(15.dp)
                )
              }
              DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                Spacer(Modifier.width(5.dp))
                CircularProgressIndicator(
                  modifier = Modifier.size(14.dp),
                  strokeWidth = 2.dp
                )
              }
              DownloadState.FAILED -> {
                Spacer(Modifier.width(5.dp))
                Icon(
                  imageVector = Icons.Rounded.ErrorOutline,
                  contentDescription = "Tải Offline thất bại",
                  tint = MaterialTheme.colorScheme.error,
                  modifier = Modifier.size(15.dp)
                )
              }
              DownloadState.NOT_DOWNLOADED -> Unit
            }
          }
        }
        val specPart = AudioFormatHelper.formatSpecLine(
          mimeType = track.mimeType,
          fileSizeBytes = track.fileSizeBytes,
          fileHint = track.remoteFileId
        )?.let { " • $it" }.orEmpty()
        val durationPart = if (track.durationMs > 0L) " • ${formatDurationMs(track.durationMs)}" else ""
        Text(
          text = "${track.artist} • ${provider.displayName}$specPart$durationPart",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }

      IconButton(
        onClick = onToggleFavorite,
        modifier = Modifier.size(44.dp)
      ) {
        Icon(
          imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Yêu thích",
          tint = if (track.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(20.dp)
        )
      }

      Box {
        IconButton(
          onClick = { menuExpanded = true },
          modifier = Modifier.size(44.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "Tùy chọn",
            modifier = Modifier.size(20.dp)
          )
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
          DropdownMenuItem(
            text = { Text("Phát kế tiếp") },
            leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, contentDescription = null) },
            onClick = {
              menuExpanded = false
              onPlayNext()
            }
          )
          DropdownMenuItem(
            text = { Text("Thêm vào hàng đợi") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
            onClick = {
              menuExpanded = false
              onAddToQueue()
            }
          )
          DropdownMenuItem(
            text = { Text("Thêm vào Playlist") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
            onClick = {
              menuExpanded = false
              onAddToPlaylist()
            }
          )
          if (editTrackAction != null) {
            DropdownMenuItem(
              text = { Text("Chỉnh sửa thông tin") },
              leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
              onClick = {
                menuExpanded = false
                editTrackAction(track)
              }
            )
          }
          if (!isLocalProvider) {
            when (downloadState) {
              DownloadState.DOWNLOADED -> {
                DropdownMenuItem(
                  text = { Text("Xóa bản Offline") },
                  leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                  onClick = {
                    menuExpanded = false
                    onRemoveOfflineTrack()
                  }
                )
              }
              DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                DropdownMenuItem(
                  text = { Text("Hủy tải Offline") },
                  leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                  onClick = {
                    menuExpanded = false
                    onRemoveOfflineTrack()
                  }
                )
              }
              DownloadState.NOT_DOWNLOADED, DownloadState.FAILED -> {
                DropdownMenuItem(
                  text = { Text(if (downloadState == DownloadState.FAILED) "Thử tải Offline lại" else "Tải Offline") },
                  leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                  onClick = {
                    menuExpanded = false
                    onDownloadTrack()
                  }
                )
              }
            }
          }
          DropdownMenuItem(
            text = { Text("Xóa khỏi thư viện") },
            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
            onClick = {
              menuExpanded = false
              onDelete()
            }
          )
        }
      }
    }
  }
}

@Composable
private fun AddDirectUrlDialog(
  isSubmitting: Boolean = false,
  onDismiss: () -> Unit,
  onConfirm: (title: String, artist: String, url: String, mergeSubfoldersIntoParentAlbum: Boolean) -> Unit
) {
  val context = LocalContext.current
  var url by rememberSaveable { mutableStateOf("") }
  var title by rememberSaveable { mutableStateOf("") }
  var artist by rememberSaveable { mutableStateOf("") }
  var mergeSubfoldersIntoParentAlbum by rememberSaveable { mutableStateOf(false) }

  val clipboardUrl = remember {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
    ShareLinkResolver.extractFirstUrlFromSharedText(clipText)
  }

  val resolvedPreview = remember(url) {
    if (url.isBlank()) null else ShareLinkResolver.resolve(url).getOrNull()
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Thêm Link nhạc & Thư mục") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!clipboardUrl.isNullOrBlank() && url.isBlank()) {
          val clipHost = remember(clipboardUrl) {
            ShareLinkResolver.resolve(clipboardUrl).getOrNull()?.source?.defaultArtist ?: "Link"
          }
          AssistChip(
            onClick = { url = clipboardUrl },
            enabled = !isSubmitting,
            leadingIcon = {
              Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("Dán nhanh $clipHost vừa copy", maxLines = 1, overflow = TextOverflow.Ellipsis) }
          )
        }
        OutlinedTextField(
          value = url,
          onValueChange = { url = it },
          label = { Text("Dán link YouTube, Cloud hoặc URL nhạc") },
          placeholder = { Text("YouTube, Drive, OneDrive, MEGA, MediaFire, Fshare...") },
          singleLine = true,
          enabled = !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )
        Text(
          text = "Hỗ trợ: YouTube (Video & Playlist) • Google Drive • OneDrive • MEGA • MediaFire • Fshare (VIP) • Dropbox & HTTPS",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        when (resolvedPreview?.source) {
          ShareLinkSource.GOOGLE_DRIVE_FOLDER -> Text(
            text = "✓ Đã nhận diện thư mục Google Drive — tự tách mỗi thư mục con chứa nhạc thành 1 Album riêng.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.GOOGLE_DRIVE_SHARE -> Text(
            text = "✓ Đã nhận diện file Google Drive — tự động chuyển sang stream trực tiếp.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.ONEDRIVE_SHARE, ShareLinkSource.ONEDRIVE_FOLDER -> Text(
            text = "✓ Đã nhận diện link OneDrive — tự kiểm tra file/thư mục đa tầng và cấp link phát tự động.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.DROPBOX_SHARE -> Text(
            text = "✓ Đã nhận diện file Dropbox — tự động chuyển sang chế độ raw=1 (giữ nguyên rlkey).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.DROPBOX_FOLDER -> Text(
            text = "⚠ Link thư mục Dropbox cần dán link từng file (Dropbox không mở API quét thư mục công khai).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
          )
          ShareLinkSource.MEDIAFIRE_FILE -> Text(
            text = "✓ Đã nhận diện file MediaFire — tự động lấy tên file & luồng phát trực tiếp.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.MEDIAFIRE_FOLDER -> Text(
            text = "✓ Đã nhận diện thư mục MediaFire — tự quét đệ quy mọi thư mục con thành các Album riêng.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.MEGA_FILE -> Text(
            text = "✓ Đã nhận diện file MEGA — phát & tua mượt với giải mã AES-128-CTR trực tiếp theo luồng.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.MEGA_FOLDER -> Text(
            text = "✓ Đã nhận diện thư mục MEGA — tự giải mã cây thư mục & tách từng thư mục nhạc thành Album riêng.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.FSHARE_FILE -> Text(
            text = "✓ Đã nhận diện file Fshare — dùng tài khoản Fshare VIP (tab Nguồn Cloud) để phát tốc độ cao.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.FSHARE_FOLDER -> Text(
            text = "✓ Đã nhận diện thư mục Fshare — tự quét danh sách bài & thư mục con thành các Album riêng.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.YOUTUBE_VIDEO -> Text(
            text = "✓ Đã nhận diện video YouTube — tự chọn luồng âm thanh chất lượng cao nhất (Opus/AAC) & ưu tiên lấy phụ đề đồng bộ làm lời bài hát.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          ShareLinkSource.YOUTUBE_PLAYLIST -> Text(
            text = "✓ Đã nhận diện Playlist YouTube — tự nhập danh sách thành 1 Album riêng, hỗ trợ phát chất lượng cao & tải Offline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
          )
          else -> Unit
        }
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = {
            Text(
              if (resolvedPreview?.isFolder == true) "Tên Album (để trống = tên thư mục)"
              else "Tên bài hát (tùy chọn)"
            )
          },
          singleLine = true,
          enabled = !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = artist,
          onValueChange = { artist = it },
          label = { Text("Nghệ sĩ / nguồn (tùy chọn)") },
          singleLine = true,
          enabled = !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )
        if (resolvedPreview?.isFolder == true && resolvedPreview.source != ShareLinkSource.YOUTUBE_PLAYLIST) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
              .fillMaxWidth()
              .clickable(enabled = !isSubmitting) {
                mergeSubfoldersIntoParentAlbum = !mergeSubfoldersIntoParentAlbum
              }
          ) {
            Checkbox(
              checked = mergeSubfoldersIntoParentAlbum,
              onCheckedChange = { mergeSubfoldersIntoParentAlbum = it },
              enabled = !isSubmitting
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Gộp tất cả thư mục con thành 1 Album (lấy thư mục mẹ)",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
              )
              Text(
                text = "Dùng khi thư mục mẹ có nhiều thư mục con nhưng mỗi thư mục chỉ có 1–2 bài.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(title, artist, url, mergeSubfoldersIntoParentAlbum) },
        enabled = url.isNotBlank() && !isSubmitting
      ) {
        if (isSubmitting) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary
          )
          Spacer(Modifier.width(8.dp))
          Text("Đang quét...")
        } else {
          Text(if (resolvedPreview?.isFolder == true) "Lưu Album & Phát" else "Lưu & Phát")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !isSubmitting) { Text("Hủy") }
    }
  )
}

@Composable
private fun RenameAlbumDialog(
  currentName: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit
) {
  var name by rememberSaveable(currentName) { mutableStateOf(currentName) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Đổi tên Album") },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Tên Album mới") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
      )
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name) },
        enabled = name.isNotBlank()
      ) {
        Text("Lưu tên")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Hủy") }
    }
  )
}

@Composable
private fun CompactStatPill(
  modifier: Modifier = Modifier,
  title: String,
  value: String,
  icon: ImageVector,
  onClick: () -> Unit
) {
  Surface(
    modifier = modifier
      .heightIn(min = 74.dp)
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
      Icon(
        imageVector = icon,
        contentDescription = title,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(18.dp)
      )
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 1
      )
      Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

@Composable
private fun StatCard(
  modifier: Modifier = Modifier,
  title: String,
  value: String,
  icon: ImageVector
) {
  Card(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    )
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.size(38.dp)
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
          )
        }
      }
      Spacer(modifier = Modifier.width(12.dp))
      Column {
        Text(
          text = value,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold
        )
        Text(
          text = title,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
    }
  }
}
