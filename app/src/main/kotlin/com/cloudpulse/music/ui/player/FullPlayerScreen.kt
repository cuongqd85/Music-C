package com.cloudpulse.music.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.audio.AudioSignalPath
import com.cloudpulse.music.data.repository.AutoLyricsResult
import com.cloudpulse.music.data.repository.LyricsRepository
import com.cloudpulse.music.domain.lyrics.AiLyricsService
import com.cloudpulse.music.domain.lyrics.AiSongIdentification
import com.cloudpulse.music.domain.lyrics.LyricsLanguageHint
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.domain.model.RepeatMode
import com.cloudpulse.music.playback.PlaybackSpeedHelper
import com.cloudpulse.music.playback.PlaybackUiState
import com.cloudpulse.music.playback.SleepTimerLogic
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private enum class PlayerStageTab(val label: String) {
  ARTWORK("Bìa đĩa"),
  LYRICS("Lời bài hát")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerScreen(
  state: PlaybackUiState,
  lyricsRepository: LyricsRepository,
  aiLyricsService: AiLyricsService,
  aiKeyConfigured: Boolean,
  fingerprintConfigured: Boolean = false,
  eqEnabled: Boolean,
  isFavorite: Boolean = false,
  onToggleFavorite: (() -> Unit)? = null,
  signalPath: AudioSignalPath? = null,
  positionMsFlow: StateFlow<Long>? = null,
  onDismiss: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSkipPrevious: () -> Unit,
  onSkipNext: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onSeekBy: (Long) -> Unit,
  onCycleRepeat: () -> Unit,
  onToggleShuffle: () -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenSpeedSheet: () -> Unit,
  onOpenSleepTimerSheet: () -> Unit,
  onOpenQueue: () -> Unit,
  onAddToPlaylist: (trackId: String, trackTitle: String) -> Unit,
  onOpenAiConfig: () -> Unit,
  onApplyTrackMetadata: (trackId: String, title: String, artist: String) -> Unit,
  hideLyricsRenameSuggestion: Boolean = false,
  onHideLyricsRenameSuggestionForever: (() -> Unit)? = null,
  onShowMessage: (String) -> Unit,
  onCastToTv: (() -> Unit)? = null,
  onEditTrackInfo: ((trackId: String) -> Unit)? = null,
  onResolveTrackHeaderSource: (suspend (trackId: String) -> Triple<String?, String?, Map<String, String>>)? = null,
  onRecognizeTrackByAudio: (suspend (AudioRecognitionRequest) -> Result<AiSongIdentification>)? = null
) {
  val track = state.currentTrack ?: return
  val scope = rememberCoroutineScope()

  var isDragging by remember(track.trackId) { mutableStateOf(false) }
  var dragPositionMs by remember(track.trackId) { mutableFloatStateOf(0f) }
  var activeStageTab by rememberSaveable { mutableStateOf(PlayerStageTab.ARTWORK) }
  var isFetchingLyrics by remember(track.trackId) { mutableStateOf(false) }
  var lyricsLoadingMessage by remember(track.trackId) { mutableStateOf<String?>(null) }
  var lyricsStatusMessage by remember(track.trackId) { mutableStateOf<String?>(null) }
  var autoLookupAttempted by remember(track.trackId) { mutableStateOf(false) }
  var showManualLyricsDialog by remember { mutableStateOf(false) }
  var showSearchLyricsDialog by remember { mutableStateOf(false) }
  var startSearchWithAudio by remember { mutableStateOf(false) }
  var selectedLanguageHint by rememberSaveable { mutableStateOf(LyricsLanguageHint.AUTO) }
  var showSignalPathDialog by remember { mutableStateOf(false) }
  var showMoreMenu by remember { mutableStateOf(false) }

  val lyricsEntity by lyricsRepository
    .observeLyrics(track.trackId)
    .collectAsStateWithLifecycle(initialValue = null)

  val parsedLyrics = remember(lyricsEntity) {
    lyricsRepository.parseEntity(lyricsEntity)
  }

  fun triggerLyricsFetch(forceRemote: Boolean) {
    if (isFetchingLyrics) return
    scope.launch {
      isFetchingLyrics = true
      lyricsLoadingMessage = "Đang tìm lời bài hát..."
      lyricsStatusMessage = null
      val headerSource = onResolveTrackHeaderSource?.invoke(track.trackId)
      lyricsRepository.fetchLyrics(
        trackId = track.trackId,
        title = track.title,
        artist = track.artist,
        album = track.album,
        durationMs = state.durationMs.takeIf { it > 0L } ?: track.durationMs,
        forceRemoteRefresh = forceRemote,
        localFilePath = headerSource?.first,
        remoteHeaderUrl = headerSource?.second,
        remoteHeaders = headerSource?.third.orEmpty(),
        isCueTrack = track.isCueTrack,
        cueTrackNumber = track.cueTrackNumber
      ).onSuccess { result ->
        when (result) {
          is AutoLyricsResult.Found -> {
            if (forceRemote) onShowMessage("Đã cập nhật lời bài hát từ LRCLIB")
          }
          is AutoLyricsResult.GenericTitleSkipped -> {
            lyricsStatusMessage =
              "File đang có tên chung \"${result.currentTitle}\" nên chưa thể tự đoán lời chính xác. " +
                "Hãy bấm \"Tìm lời theo tên bài hát\" để gõ tên thật và cập nhật ảnh bìa!"
            if (forceRemote) {
              showSearchLyricsDialog = true
            }
          }
          AutoLyricsResult.NotFound -> {
            // Stage 2: Automatically ask AI to normalize/split noisy filename -> re-query LRCLIB
            var resolvedByAi = false
            if (aiKeyConfigured) {
              val aiId = aiLyricsService.identifySongFromTitle(
                rawTitle = track.title,
                rawArtist = track.artist,
                rawAlbum = track.album,
                languageHint = selectedLanguageHint
              ).getOrNull()
              if (aiId != null && aiId.isUsable) {
                val aiLookup = lyricsRepository.fetchLyrics(
                  trackId = track.trackId,
                  title = aiId.title,
                  artist = aiId.artist,
                  album = track.album,
                  durationMs = state.durationMs.takeIf { it > 0L } ?: track.durationMs,
                  forceRemoteRefresh = true,
                  isCueTrack = track.isCueTrack,
                  cueTrackNumber = track.cueTrackNumber
                ).getOrNull()
                if (aiLookup is AutoLyricsResult.Found) {
                  resolvedByAi = true
                  val artistLabel = aiId.artist.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                  lyricsStatusMessage = "AI đã tự nhận diện \"${aiId.title}$artistLabel\" và tải lời chuẩn."
                  if (forceRemote) {
                    onShowMessage("AI đã nhận diện \"${aiId.title}\" & cập nhật lời!")
                  }
                }
              }
            }
            if (!resolvedByAi) {
              lyricsStatusMessage =
                "Không tìm thấy lời khớp chính xác cho \"${track.title}\". Bấm \"Tìm lời\" để thử AI theo tên/ca sĩ hoặc gõ 1 câu lời."
              if (forceRemote) {
                onShowMessage("Không tìm thấy lời khớp chính xác cho bài hát này")
              }
            }
          }
        }
      }.onFailure { err ->
        lyricsStatusMessage = err.localizedMessage ?: "Không thể kết nối LRCLIB"
        if (forceRemote) {
          onShowMessage(lyricsStatusMessage!!)
        }
      }
      isFetchingLyrics = false
      lyricsLoadingMessage = null
    }
  }

  fun openAudioRecognitionSheet() {
    if (onRecognizeTrackByAudio == null) return
    if (!aiKeyConfigured && !fingerprintConfigured) {
      onOpenAiConfig()
      return
    }
    startSearchWithAudio = true
    showSearchLyricsDialog = true
  }

  // Automatically check Room cache & LRCLIB once when opening Lyrics tab for a track without cached lyrics
  LaunchedEffect(track.trackId, activeStageTab) {
    if (activeStageTab == PlayerStageTab.LYRICS && !autoLookupAttempted && parsedLyrics.isEmpty) {
      autoLookupAttempted = true
      triggerLyricsFetch(forceRemote = false)
    }
  }

  val livePositionMs = if (positionMsFlow != null) {
    positionMsFlow.collectAsStateWithLifecycle().value
  } else {
    state.currentPositionMs
  }
  val effectivePositionMs = if (isDragging) dragPositionMs.toLong() else livePositionMs
  val safeDurationMs = state.durationMs.coerceAtLeast(1L)

  Surface(
    modifier = Modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(
              MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
              MaterialTheme.colorScheme.background,
              MaterialTheme.colorScheme.background
            )
          )
        )
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      // Top header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.size(48.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Thu gọn",
            modifier = Modifier.size(30.dp)
          )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            text = if (track.isOfflineAvailable) "ĐANG PHÁT (OFFLINE)" else "ĐANG PHÁT TỪ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          Text(
            text = track.provider.displayName,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
          )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = onOpenQueue,
            modifier = Modifier.size(48.dp)
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
              contentDescription = "Hàng đợi (${state.queue.size})"
            )
          }
          Box {
            IconButton(
              onClick = { showMoreMenu = true },
              modifier = Modifier.size(48.dp)
            ) {
              Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Thêm tùy chọn"
              )
            }
            DropdownMenu(
              expanded = showMoreMenu,
              onDismissRequest = { showMoreMenu = false }
            ) {
              if (onCastToTv != null) {
                DropdownMenuItem(
                  text = { Text("Đẩy lên Android TV") },
                  leadingIcon = { Icon(Icons.Rounded.Cast, contentDescription = null) },
                  onClick = {
                    showMoreMenu = false
                    onCastToTv()
                  }
                )
              }
              DropdownMenuItem(
                text = { Text("Thêm vào Playlist") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                onClick = {
                  showMoreMenu = false
                  onAddToPlaylist(track.trackId, track.title)
                }
              )
              DropdownMenuItem(
                text = { Text("Tua lùi 10 giây") },
                leadingIcon = { Icon(Icons.Rounded.Replay10, contentDescription = null) },
                onClick = {
                  showMoreMenu = false
                  onSeekBy(-10_000L)
                }
              )
              DropdownMenuItem(
                text = { Text("Tua tới 10 giây") },
                leadingIcon = { Icon(Icons.Rounded.Forward10, contentDescription = null) },
                onClick = {
                  showMoreMenu = false
                  onSeekBy(10_000L)
                }
              )
              if (onEditTrackInfo != null) {
                DropdownMenuItem(
                  text = { Text("Chỉnh sửa thông tin bài hát") },
                  leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                  onClick = {
                    showMoreMenu = false
                    onEditTrackInfo(track.trackId)
                  }
                )
              }
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      // Smooth toggle between Artwork & Lyrics
      SingleChoiceSegmentedButtonRow(
        modifier = Modifier.widthIn(max = 260.dp)
      ) {
        PlayerStageTab.entries.forEachIndexed { index, tab ->
          SegmentedButton(
            selected = activeStageTab == tab,
            onClick = { activeStageTab = tab },
            shape = SegmentedButtonDefaults.itemShape(
              index = index,
              count = PlayerStageTab.entries.size
            ),
            icon = {
              Icon(
                imageVector = if (tab == PlayerStageTab.ARTWORK) Icons.Rounded.Album else Icons.Rounded.Lyrics,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
              )
            },
            label = { Text(tab.label, maxLines = 1) }
          )
        }
      }

      Spacer(modifier = Modifier.height(14.dp))

      // Center Stage: Artwork <-> Lyrics with smooth Crossfade
      Crossfade(
        targetState = activeStageTab,
        label = "player_stage_crossfade",
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
      ) { tab ->
        when (tab) {
          PlayerStageTab.ARTWORK -> {
            Box(
              modifier = Modifier.fillMaxSize(),
              contentAlignment = Alignment.Center
            ) {
              Surface(
                modifier = Modifier
                  .fillMaxWidth(0.86f)
                  .aspectRatio(1f),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
                tonalElevation = 4.dp
              ) {
                TrackArtworkBox(
                  artworkUrl = track.artworkUrl,
                  modifier = Modifier.fillMaxSize(),
                  cornerRadiusDp = 24,
                  decodeSizePx = 720
                )
              }
            }
          }

          PlayerStageTab.LYRICS -> {
            LyricsPanel(
              trackId = track.trackId,
              currentTrackTitle = track.title,
              currentTrackArtist = track.artist,
              lyricsEntity = lyricsEntity,
              parsedLyrics = parsedLyrics,
              currentPositionMs = effectivePositionMs,
              isLoading = isFetchingLyrics,
              loadingMessage = lyricsLoadingMessage,
              statusMessage = lyricsStatusMessage,
              onSeekTo = onSeekTo,
              onFetchAutoLyrics = { triggerLyricsFetch(forceRemote = true) },
              onOpenSearchLyrics = {
                startSearchWithAudio = false
                showSearchLyricsDialog = true
              },
              onOpenManualEditor = { showManualLyricsDialog = true },
              onApplyLyricsTrackMetadata = { newTitle, newArtist ->
                onApplyTrackMetadata(track.trackId, newTitle, newArtist)
                onShowMessage("Đã đổi tên bài thành \"$newTitle\"")
              },
              hideRenameSuggestion = hideLyricsRenameSuggestion,
              onHideRenameSuggestionForever = onHideLyricsRenameSuggestionForever,
              selectedLanguageHint = selectedLanguageHint,
              onSelectLanguageHint = { selectedLanguageHint = it },
              onRecognizeByAudio = if (onRecognizeTrackByAudio != null) {
                { openAudioRecognitionSheet() }
              } else null,
              onAdjustLyricsOffset = { newOffsetMs ->
                scope.launch {
                  lyricsRepository.updateLyricsOffset(track.trackId, newOffsetMs)
                }
              },
              modifier = Modifier.fillMaxSize()
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(16.dp))

      // Title, artist & Favorite heart + single compact quality pill
      Column(modifier = Modifier.fillMaxWidth()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = track.title,
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text = "${track.artist} • ${track.album}",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
          if (onToggleFavorite != null) {
            IconButton(
              onClick = onToggleFavorite,
              modifier = Modifier.size(48.dp)
            ) {
              Icon(
                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (isFavorite) "Bỏ yêu thích" else "Yêu thích",
                tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(26.dp)
              )
            }
          }
        }

        if (signalPath != null) {
          Spacer(modifier = Modifier.height(6.dp))
          SignalPathBadge(
            signalPath = signalPath,
            onClick = { showSignalPathDialog = true }
          )
        } else {
          val audioBadge = AudioFormatHelper.detectBadge(track.mimeType)
          val audioSpecLine = AudioFormatHelper.formatSpecLine(
            mimeType = track.mimeType,
            fileSizeBytes = track.fileSizeBytes,
            bitrateKbps = track.bitrateKbps,
            sampleRateHz = track.sampleRateHz,
            includeLosslessTag = true
          )
          if (!audioSpecLine.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
              shape = MaterialTheme.shapes.small,
              color = if (audioBadge?.isLossless == true) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
              } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
              },
              border = BorderStroke(
                width = 1.dp,
                color = if (audioBadge?.isLossless == true) {
                  MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                  MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                }
              )
            ) {
              Text(
                text = audioSpecLine,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (audioBadge?.isLossless == true) FontWeight.SemiBold else FontWeight.Medium,
                color = if (audioBadge?.isLossless == true) {
                  MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Smooth Seekbar (never fights user finger during scrub)
      Slider(
        value = effectivePositionMs.toFloat().coerceIn(0f, safeDurationMs.toFloat()),
        onValueChange = { newValue ->
          isDragging = true
          dragPositionMs = newValue
        },
        onValueChangeFinished = {
          onSeekTo(dragPositionMs.toLong())
          isDragging = false
        },
        valueRange = 0f..safeDurationMs.toFloat(),
        colors = SliderDefaults.colors(
          thumbColor = MaterialTheme.colorScheme.primary,
          activeTrackColor = MaterialTheme.colorScheme.primary,
          inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(
          text = formatDurationMs(effectivePositionMs),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
          text = formatDurationMs(state.durationMs),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Main playback transport bar (spacious 5-button layout for comfortable 1-hand use)
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        IconButton(
          onClick = onToggleShuffle,
          modifier = Modifier.size(48.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.Shuffle,
            contentDescription = "Phát ngẫu nhiên",
            tint = if (state.shuffleEnabled) {
              MaterialTheme.colorScheme.primary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            }
          )
        }

        IconButton(
          onClick = onSkipPrevious,
          modifier = Modifier.size(56.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipPrevious,
            contentDescription = "Bài trước",
            modifier = Modifier.size(36.dp)
          )
        }

        FilledIconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier.size(68.dp),
          shape = CircleShape,
          colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
          )
        ) {
          if (state.isBuffering) {
            CircularProgressIndicator(
              modifier = Modifier.size(28.dp),
              color = MaterialTheme.colorScheme.onPrimary,
              strokeWidth = 3.dp
            )
          } else {
            Icon(
              imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
              modifier = Modifier.size(38.dp)
            )
          }
        }

        IconButton(
          onClick = onSkipNext,
          modifier = Modifier.size(56.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = "Bài tiếp theo",
            modifier = Modifier.size(36.dp)
          )
        }

        IconButton(
          onClick = onCycleRepeat,
          modifier = Modifier.size(48.dp)
        ) {
          val repeatIcon = if (state.repeatMode == RepeatMode.ONE) {
            Icons.Rounded.RepeatOne
          } else {
            Icons.Rounded.Repeat
          }
          Icon(
            imageVector = repeatIcon,
            contentDescription = "Chế độ lặp",
            tint = if (state.repeatMode != RepeatMode.OFF) {
              MaterialTheme.colorScheme.primary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            }
          )
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      // Secondary action chips: EQ, Speed Picker, Sleep Timer, Queue
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
      ) {
        AssistChip(
          onClick = onOpenEqualizer,
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Equalizer,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
              tint = if (eqEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
          },
          label = { Text(if (eqEnabled) "EQ Bật" else "EQ") },
          colors = if (eqEnabled) {
            AssistChipDefaults.assistChipColors(
              containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
              labelColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
          } else {
            AssistChipDefaults.assistChipColors()
          }
        )

        val isCustomSpeed = kotlin.math.abs(state.playbackSpeed - PlaybackSpeedHelper.DEFAULT_SPEED) > 0.005f
        AssistChip(
          onClick = onOpenSpeedSheet,
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Speed,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
              tint = if (isCustomSpeed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
          },
          label = {
            Text(PlaybackSpeedHelper.formatSpeed(state.playbackSpeed))
          },
          colors = if (isCustomSpeed) {
            AssistChipDefaults.assistChipColors(
              containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
              labelColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
          } else {
            AssistChipDefaults.assistChipColors()
          }
        )

        val isSleepActive = state.sleepTimer.isActive
        AssistChip(
          onClick = onOpenSleepTimerSheet,
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Bedtime,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
              tint = if (isSleepActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
          },
          label = {
            Text(SleepTimerLogic.formatChipLabel(state.sleepTimer))
          },
          colors = if (isSleepActive) {
            AssistChipDefaults.assistChipColors(
              containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
              labelColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
          } else {
            AssistChipDefaults.assistChipColors()
          }
        )

        AssistChip(
          onClick = { onAddToPlaylist(track.trackId, track.title) },
          leadingIcon = {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
              contentDescription = null,
              modifier = Modifier.size(18.dp)
            )
          },
          label = { Text("Playlist") }
        )
      }
    }
  }

  if (showSearchLyricsDialog) {
    LyricsSearchDialog(
      initialTitle = track.title,
      initialArtist = track.artist,
      durationMs = state.durationMs.takeIf { it > 0L } ?: track.durationMs,
      lyricsRepository = lyricsRepository,
      aiLyricsService = aiLyricsService,
      aiKeyConfigured = aiKeyConfigured || fingerprintConfigured,
      selectedLanguageHint = selectedLanguageHint,
      onSelectLanguageHint = { selectedLanguageHint = it },
      startWithAudioRecognition = startSearchWithAudio,
      onOpenAiConfig = {
        showSearchLyricsDialog = false
        startSearchWithAudio = false
        onOpenAiConfig()
      },
      onRecognizeByAudioClip = if (onRecognizeTrackByAudio != null) {
        { attemptIndex, prevHeard, excluded, langHint ->
          onRecognizeTrackByAudio(
            AudioRecognitionRequest(
              trackId = track.trackId,
              positionMs = livePositionMs,
              durationMs = state.durationMs.takeIf { it > 0L } ?: track.durationMs,
              attemptIndex = attemptIndex,
              previousHeardLyrics = prevHeard,
              excludedGuesses = excluded,
              languageHint = langHint
            )
          )
        }
      } else null,
      onDismiss = {
        showSearchLyricsDialog = false
        startSearchWithAudio = false
      },
      onSelectCandidate = { candidate, updateTrackInfo ->
        showSearchLyricsDialog = false
        startSearchWithAudio = false
        scope.launch {
          lyricsRepository.applySearchCandidate(track.trackId, candidate)
          if (updateTrackInfo) {
            onApplyTrackMetadata(track.trackId, candidate.trackName, candidate.artistName)
            onShowMessage("Đã nạp lời & cập nhật tên bài \"${candidate.trackName}\"")
          } else {
            onShowMessage("Đã chọn lời bài hát \"${candidate.trackName}\"")
          }
        }
      }
    )
  }

  if (showManualLyricsDialog) {
    val initialDraft = lyricsEntity?.syncedLrc?.takeIf { it.isNotBlank() }
      ?: lyricsEntity?.plainLyrics.orEmpty()
    ManualLyricsEditorDialog(
      trackTitle = track.title,
      initialContent = initialDraft,
      onDismiss = { showManualLyricsDialog = false },
      onSave = { rawText ->
        showManualLyricsDialog = false
        scope.launch {
          val saved = lyricsRepository.saveManualLyrics(track.trackId, rawText)
          if (saved == null) {
            onShowMessage("Đã xóa lời bài hát đã lưu")
          } else if (!saved.syncedLrc.isNullOrBlank()) {
            onShowMessage("Đã lưu lời bài hát đồng bộ (.lrc)")
          } else {
            onShowMessage("Đã lưu lời bài hát thường")
          }
        }
      }
    )
  }

  if (showSignalPathDialog && signalPath != null) {
    SignalPathDialog(
      signalPath = signalPath,
      onDismiss = { showSignalPathDialog = false },
      onOpenEqualizer = onOpenEqualizer
    )
  }
}
