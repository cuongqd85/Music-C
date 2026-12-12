package com.cloudpulse.music.ui.tv

import android.app.Activity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.audio.AudioEqDefaults
import com.cloudpulse.music.audio.AudioOutputMode
import com.cloudpulse.music.audio.EqState
import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.domain.lyrics.LrcParser
import com.cloudpulse.music.domain.lyrics.ParsedLyrics
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.domain.model.RepeatMode
import com.cloudpulse.music.playback.PlaybackUiState
import com.cloudpulse.music.playback.QueueTrackItem
import com.cloudpulse.music.sync.LyricsSyncCodec
import com.cloudpulse.music.playback.SleepTimerMode
import com.cloudpulse.music.ui.player.TrackArtworkBox
import com.cloudpulse.music.ui.player.formatDurationMs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private enum class TvPlayerRightTab {
  LYRICS,
  QUEUE
}

/**
 * 10-foot Android TV Living-Room & Karaoke Player (`v1.8.0`):
 * - Zero root recomposition: playback position is collected ONLY inside leaf [TvSeekBar] and
 *   [TvCleanKaraokeLyricsPane] via [positionMsFlow].
 * - Auto-focuses the central Play/Pause button immediately when opened (never drops focus to Sidebar!).
 * - D-Pad focusable [TvSeekBar] (`← / →` seeks ±10s, removing cluttered -10s/+10s buttons).
 * - Clean 2-row transport: Row 1 = 3 large Transport buttons; Row 2 = 5 clear utility tools.
 * - Fullscreen Karaoke mode (32sp floating centered lyrics) + Quick Adaptive Audio/EQ dialog.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvPlayerScreen(
  playbackState: PlaybackUiState,
  positionMsFlow: StateFlow<Long> = remember { MutableStateFlow(playbackState.currentPositionMs) },
  isFavorite: Boolean,
  parsedLyrics: ParsedLyrics,
  lyricsSource: String? = null,
  isLoadingLyrics: Boolean,
  lyricsLoadingMessage: String?,
  lyricsStatusMessage: String?,
  hasAiOrFingerprint: Boolean,
  eqState: EqState,
  eqPresets: List<EqPresetEntity>,
  isFullscreenKaraoke: Boolean = false,
  onToggleFullscreenKaraoke: (Boolean) -> Unit = {},
  onTogglePlayPause: () -> Unit,
  onSkipNext: () -> Unit,
  onSkipPrevious: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onSeekBy: (Long) -> Unit,
  onSkipToQueueIndex: (Int) -> Unit,
  onToggleShuffle: () -> Unit,
  onCycleRepeat: () -> Unit,
  onToggleFavorite: () -> Unit,
  onFetchAutoLyrics: () -> Unit,
  onRecognizeLyricsWithAi: () -> Unit,
  isScanningQueueLyrics: Boolean = false,
  onScanQueueLyricsWithAi: () -> Unit = {},
  onAdjustLyricsOffset: (Long) -> Unit,
  onSelectEqPreset: (EqPresetEntity) -> Unit,
  onToggleEqEnabled: (Boolean) -> Unit,
  onSelectOutputMode: (AudioOutputMode) -> Unit = {},
  onAdjustPreamp: (Float) -> Unit = {},
  onAdjustBass: (Float) -> Unit = {},
  onAdjustTreble: (Float) -> Unit = {},
  onStartSleepTimerMinutes: (Int) -> Unit,
  onStartSleepTimerEndOfTrack: () -> Unit,
  onCancelSleepTimer: () -> Unit,
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  val activity = context as? Activity
  var rightTab by rememberSaveable { mutableStateOf(TvPlayerRightTab.LYRICS) }
  var showAudioDialog by remember { mutableStateOf(false) }
  var showSleepDialog by remember { mutableStateOf(false) }

  val playPauseFocus = remember { FocusRequester() }
  val seekBarFocus = remember { FocusRequester() }
  val rightTabFocus = remember { FocusRequester() }
  val exitFullscreenFocus = remember { FocusRequester() }

  // Keep TV screen awake while playing inside Living-Room Player
  DisposableEffect(activity, playbackState.isPlaying) {
    val window = activity?.window
    if (playbackState.isPlaying) {
      window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  BackHandler(enabled = isFullscreenKaraoke) {
    onToggleFullscreenKaraoke(false)
  }

  val track = playbackState.currentTrack
  if (track == null) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(
          imageVector = Icons.Rounded.Lyrics,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(48.dp)
        )
        Text(
          text = "Chưa có bài hát nào đang phát",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold
        )
        Text(
          text = "Hãy chọn một Album hoặc Bài hát ở Trang chủ / Album để phát.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
    return
  }

  // Always place initial focus right on Play/Pause when entering Now Playing or exiting Fullscreen!
  LaunchedEffect(track.trackId, isFullscreenKaraoke) {
    if (isFullscreenKaraoke) {
      runCatching { exitFullscreenFocus.requestFocus() }
    } else {
      runCatching { playPauseFocus.requestFocus() }
    }
  }

  // ================= FULLSCREEN KARAOKE / LIVING ROOM MODE =================
  if (isFullscreenKaraoke) {
    Box(
      modifier = modifier
        .fillMaxSize()
        .background(
          Brush.radialGradient(
            colors = listOf(
              MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
              MaterialTheme.colorScheme.background
            ),
            radius = 1200f
          )
        )
        .padding(horizontal = 32.dp, vertical = 20.dp)
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
          ) {
            TrackArtworkBox(
              artworkUrl = track.artworkUrl,
              modifier = Modifier.size(46.dp),
              cornerRadiusDp = 10,
              decodeSizePx = 144
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = track.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = "${track.artist} • ${eqState.activeDevice.displayName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }
          TvActionButton(
            onClick = { onToggleFullscreenKaraoke(false) },
            modifier = Modifier.focusRequester(exitFullscreenFocus),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
          ) {
            Icon(Icons.Rounded.FullscreenExit, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Thoát (BACK)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
          }
        }

        Spacer(Modifier.height(10.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
          TvCleanKaraokeLyricsPane(
            trackId = track.trackId,
            parsedLyrics = parsedLyrics,
            positionMsFlow = positionMsFlow,
            isLoading = isLoadingLyrics,
            loadingMessage = lyricsLoadingMessage,
            statusMessage = lyricsStatusMessage,
            hasAiOrFingerprint = hasAiOrFingerprint,
            backdropColor = MaterialTheme.colorScheme.background,
            largeKaraokeMode = true,
            onSeekTo = onSeekTo,
            onFetchAutoLyrics = onFetchAutoLyrics,
            onRecognizeLyricsWithAi = onRecognizeLyricsWithAi,
            onSwitchToQueue = {
              onToggleFullscreenKaraoke(false)
              rightTab = TvPlayerRightTab.QUEUE
            }
          )
        }
      }
    }
    return
  }

  val qualitySpec = remember(track.mimeType, track.bitrateKbps, track.sampleRateHz) {
    AudioFormatHelper.formatSpecLine(
      mimeType = track.mimeType,
      fileSizeBytes = 0L,
      bitrateKbps = track.bitrateKbps,
      sampleRateHz = track.sampleRateHz,
      includeLosslessTag = true
    )
  }
  val isLossless = remember(track.mimeType) {
    AudioFormatHelper.detectBadge(track.mimeType)?.isLossless == true
  }

  Row(
    modifier = modifier
      .fillMaxSize()
      .background(
        Brush.radialGradient(
          colors = listOf(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
            MaterialTheme.colorScheme.background
          ),
          radius = 1100f
        )
      )
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(22.dp)
  ) {
    // ================= LEFT PANE (~41%): Artwork + Info + SeekBar + 10-foot Controls =================
    Column(
      modifier = Modifier
        .weight(0.41f)
        .fillMaxHeight(),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceBetween
    ) {
      // Top section: Artwork + Track Metadata + Quality & Signal Path Badge
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        TrackArtworkBox(
          artworkUrl = track.artworkUrl,
          modifier = Modifier.size(164.dp),
          cornerRadiusDp = 18,
          decodeSizePx = 360
        )

        Spacer(Modifier.height(2.dp))

        Text(
          text = track.title,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          textAlign = TextAlign.Center
        )

        Text(
          text = "${track.artist} • ${track.album}",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          textAlign = TextAlign.Center
        )

        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          if (!qualitySpec.isNullOrBlank()) {
            Surface(
              shape = RoundedCornerShape(999.dp),
              color = if (isLossless) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
              } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.68f)
              }
            ) {
              Text(
                text = qualitySpec,
                style = MaterialTheme.typography.labelMedium,
                color = if (isLossless) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
              )
            }
          }
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f)
          ) {
            Text(
              text = "${eqState.signalPath.decoderLabel.substringBefore(" (")} → ${eqState.activeDevice.routeType.label}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
            )
          }
        }
      }

      // Middle section: D-Pad Focusable SeekBar (← / → seeks ±10s!)
      TvLeafSeekBar(
        positionMsFlow = positionMsFlow,
        durationMs = playbackState.durationMs,
        onSeekBy = onSeekBy,
        modifier = Modifier
          .fillMaxWidth()
          .focusRequester(seekBarFocus)
          .focusProperties {
            down = playPauseFocus
          }
      )

      // Bottom section: Clean 2-Row 10-foot Controls
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
      ) {
        // Row 1: 3 Large Transport Buttons (Previous — Play/Pause — Next)
        Row(
          horizontalArrangement = Arrangement.spacedBy(14.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          TvActionButton(
            onClick = onSkipPrevious,
            modifier = Modifier.focusProperties { up = seekBarFocus },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
          ) {
            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Bài trước", modifier = Modifier.size(26.dp))
          }
          TvActionButton(
            onClick = onTogglePlayPause,
            primary = true,
            modifier = Modifier
              .focusRequester(playPauseFocus)
              .focusProperties { up = seekBarFocus },
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)
          ) {
            if (playbackState.isBuffering) {
              CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.8.dp,
                color = MaterialTheme.colorScheme.onPrimary
              )
            } else {
              Icon(
                imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playbackState.isPlaying) "Tạm dừng" else "Phát",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(30.dp)
              )
            }
          }
          TvActionButton(
            onClick = onSkipNext,
            modifier = Modifier.focusProperties {
              up = seekBarFocus
              right = rightTabFocus
            },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
          ) {
            Icon(Icons.Rounded.SkipNext, contentDescription = "Bài tiếp", modifier = Modifier.size(26.dp))
          }
        }

        // Row 2: 5 Clear Utility Tools (Favorite, Shuffle/Repeat, Audio/EQ, Sleep, Fullscreen Karaoke)
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          TvActionButton(
            onClick = onToggleFavorite,
            selected = isFavorite,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
          ) {
            Icon(
              imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
              contentDescription = "Yêu thích",
              tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(17.dp)
            )
          }
          TvActionButton(
            onClick = {
              if (!playbackState.shuffleEnabled && playbackState.repeatMode == RepeatMode.OFF) {
                onToggleShuffle()
              } else if (playbackState.shuffleEnabled) {
                onToggleShuffle()
                onCycleRepeat()
              } else {
                onCycleRepeat()
              }
            },
            selected = playbackState.shuffleEnabled || playbackState.repeatMode != RepeatMode.OFF,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
          ) {
            val icon = when {
              playbackState.shuffleEnabled -> Icons.Rounded.Shuffle
              playbackState.repeatMode == RepeatMode.ONE -> Icons.Rounded.RepeatOne
              else -> Icons.Rounded.Repeat
            }
            val label = when {
              playbackState.shuffleEnabled -> "Trộn"
              playbackState.repeatMode == RepeatMode.ONE -> "Lặp 1"
              playbackState.repeatMode == RepeatMode.ALL -> "Lặp"
              else -> "Thứ tự"
            }
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
          }
          TvActionButton(
            onClick = { showAudioDialog = true },
            selected = eqState.enabled,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
          ) {
            Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("Âm thanh", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
          }
          TvActionButton(
            onClick = { showSleepDialog = true },
            selected = playbackState.sleepTimer.isActive,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
          ) {
            Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
              text = if (playbackState.sleepTimer.isActive) formatDurationMs(playbackState.sleepTimer.remainingMs) else "Ngủ",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              softWrap = false
            )
          }
          TvActionButton(
            onClick = { onToggleFullscreenKaraoke(true) },
            modifier = Modifier.focusProperties { right = rightTabFocus },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
          ) {
            Icon(Icons.Rounded.Fullscreen, contentDescription = "Toàn màn hình Karaoke", modifier = Modifier.size(17.dp))
          }
        }
      }
    }

    // ================= RIGHT PANE (~59%): Dual-Tab (Karaoke Lyrics | Album Track Queue) =================
    val panelBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f)
    Surface(
      modifier = Modifier
        .weight(0.59f)
        .fillMaxHeight(),
      shape = RoundedCornerShape(22.dp),
      color = panelBg
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvActionButton(
              onClick = { rightTab = TvPlayerRightTab.LYRICS },
              selected = rightTab == TvPlayerRightTab.LYRICS,
              modifier = Modifier
                .focusRequester(rightTabFocus)
                .focusProperties { left = playPauseFocus },
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
            ) {
              Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(16.dp))
              Text("Lời bài hát", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            TvActionButton(
              onClick = { rightTab = TvPlayerRightTab.QUEUE },
              selected = rightTab == TvPlayerRightTab.QUEUE,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
            ) {
              Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp))
              Text(
                text = "Danh sách (${playbackState.queue.size})",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
              )
            }
          }

          if (rightTab == TvPlayerRightTab.LYRICS && !isLoadingLyrics) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              if (LyricsSyncCodec.isStudioLocked(lyricsSource)) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = MaterialTheme.colorScheme.primaryContainer
                ) {
                  Text(
                    text = "🔒 Studio",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    maxLines = 1
                  )
                }
              }
              if (parsedLyrics.isSynced) {
                TvActionButton(
                  onClick = { onAdjustLyricsOffset(parsedLyrics.offsetMs - 200L) },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                  Text("−0.2s", fontSize = 12.sp, maxLines = 1)
                }
                Text(
                  text = LrcParser.formatOffsetSeconds(parsedLyrics.offsetMs),
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold
                )
                TvActionButton(
                  onClick = { onAdjustLyricsOffset(parsedLyrics.offsetMs + 200L) },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                  Text("+0.2s", fontSize = 12.sp, maxLines = 1)
                }
              }
              if (hasAiOrFingerprint && playbackState.queue.size > 1) {
                TvActionButton(
                  onClick = onScanQueueLyricsWithAi,
                  enabled = !isScanningQueueLyrics,
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                  if (isScanningQueueLyrics) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                  } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                  }
                  Text(
                    text = if (isScanningQueueLyrics) "Đang rà..." else "AI rà list",
                    fontSize = 11.5.sp,
                    maxLines = 1
                  )
                }
              }
              TvActionButton(
                onClick = onFetchAutoLyrics,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Tìm lại lời", modifier = Modifier.size(16.dp))
              }
            }
          }
        }

        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
        ) {
          when (rightTab) {
            TvPlayerRightTab.LYRICS -> {
              TvCleanKaraokeLyricsPane(
                trackId = track.trackId,
                parsedLyrics = parsedLyrics,
                positionMsFlow = positionMsFlow,
                isLoading = isLoadingLyrics,
                loadingMessage = lyricsLoadingMessage,
                statusMessage = lyricsStatusMessage,
                hasAiOrFingerprint = hasAiOrFingerprint,
                backdropColor = MaterialTheme.colorScheme.background,
                largeKaraokeMode = false,
                onSeekTo = onSeekTo,
                onFetchAutoLyrics = onFetchAutoLyrics,
                onRecognizeLyricsWithAi = onRecognizeLyricsWithAi,
                onSwitchToQueue = { rightTab = TvPlayerRightTab.QUEUE }
              )
            }

            TvPlayerRightTab.QUEUE -> {
              TvPlayerQueuePane(
                queue = playbackState.queue,
                currentIndex = playbackState.currentIndex,
                leftFocusTarget = playPauseFocus,
                onSelectTrackIndex = onSkipToQueueIndex
              )
            }
          }
        }
      }
    }
  }

  // Quick Adaptive Audio, Signal Path & Tone Control Dialog
  if (showAudioDialog) {
    AlertDialog(
      onDismissRequest = { showAudioDialog = false },
      title = { Text("Âm thanh Thích ứng & EQ (${eqState.activeDevice.routeType.label})", fontWeight = FontWeight.Bold) },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "Đường tín hiệu thật:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = eqState.signalPath.compactLine(),
                style = MaterialTheme.typography.bodySmall
              )
            }
          }

          Text("Chế độ xuất âm thanh:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          AudioOutputMode.entries.forEach { mode ->
            val selected = eqState.outputMode == mode
            TvActionButton(
              onClick = { onSelectOutputMode(mode) },
              selected = selected,
              modifier = Modifier.fillMaxWidth(),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
            ) {
              Text(
                text = if (selected) "✓ ${mode.shortLabel}" else mode.shortLabel,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
              )
            }
          }

          Text("Tinh chỉnh nhanh (64-bit Software DSP):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          TvToneStepRow("Preamp", eqState.preampDb, { onAdjustPreamp(eqState.preampDb - 1f) }, { onAdjustPreamp(eqState.preampDb + 1f) })
          TvToneStepRow("Bass", eqState.bassBoostDb, { onAdjustBass(eqState.bassBoostDb - 1f) }, { onAdjustBass(eqState.bassBoostDb + 1f) })
          TvToneStepRow("Treble", eqState.trebleDb, { onAdjustTreble(eqState.trebleDb - 1f) }, { onAdjustTreble(eqState.trebleDb + 1f) })

          TvActionButton(
            onClick = { onToggleEqEnabled(!eqState.enabled) },
            selected = eqState.enabled,
            modifier = Modifier.fillMaxWidth()
          ) {
            val eqModeLabel = if (eqState.peqBands.isNotEmpty()) {
              "PEQ (${eqState.peqBands.count { it.enabled }} filter)"
            } else {
              "EQ 10-band"
            }
            Text(
              text = if (eqState.enabled) "$eqModeLabel: ĐANG BẬT (bấm để Tắt)" else "$eqModeLabel: ĐANG TẮT (bấm để Bật)",
              fontWeight = FontWeight.SemiBold,
              fontSize = 13.sp
            )
          }
          eqPresets.forEach { preset ->
            val isSelected = eqState.enabled && eqState.activePresetId == preset.id
            val label = if (!preset.peqBandsJson.isNullOrBlank()) "PEQ • ${preset.name}" else preset.name
            TvActionButton(
              onClick = {
                onSelectEqPreset(preset)
                showAudioDialog = false
              },
              selected = isSelected,
              modifier = Modifier.fillMaxWidth(),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
            ) {
              Text(
                text = if (isSelected) "✓ $label" else label,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
              )
            }
          }
        }
      },
      confirmButton = {
        TvActionButton(onClick = { showAudioDialog = false }) { Text("Đóng") }
      }
    )
  }

  // Quick Sleep Timer Picker Dialog
  if (showSleepDialog) {
    AlertDialog(
      onDismissRequest = { showSleepDialog = false },
      title = { Text("Hẹn giờ tắt nhạc", fontWeight = FontWeight.Bold) },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          listOf(15, 30, 45, 60, 90).forEach { minutes ->
            TvActionButton(
              onClick = {
                onStartSleepTimerMinutes(minutes)
                showSleepDialog = false
              },
              modifier = Modifier.fillMaxWidth()
            ) {
              Text("Tắt sau $minutes phút", fontSize = 15.sp)
            }
          }
          TvActionButton(
            onClick = {
              onStartSleepTimerEndOfTrack()
              showSleepDialog = false
            },
            selected = playbackState.sleepTimer.mode == SleepTimerMode.END_OF_TRACK,
            modifier = Modifier.fillMaxWidth()
          ) {
            Text("Hết bài hiện tại", fontSize = 15.sp)
          }
          if (playbackState.sleepTimer.isActive) {
            TvActionButton(
              onClick = {
                onCancelSleepTimer()
                showSleepDialog = false
              },
              modifier = Modifier.fillMaxWidth()
            ) {
              Text("Hủy hẹn giờ", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
          }
        }
      },
      confirmButton = {
        TvActionButton(onClick = { showSleepDialog = false }) { Text("Đóng") }
      }
    )
  }
}

@Composable
fun TvToneStepRow(
  label: String,
  valueDb: Float,
  onMinus: () -> Unit,
  onPlus: () -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(
      text = "$label: ${AudioEqDefaults.formatDb(valueDb)}",
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.Medium,
      modifier = Modifier.weight(1f)
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      TvActionButton(onClick = onMinus, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)) {
        Text("−1 dB", fontSize = 12.sp, fontWeight = FontWeight.Bold)
      }
      TvActionButton(onClick = onPlus, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)) {
        Text("+1 dB", fontSize = 12.sp, fontWeight = FontWeight.Bold)
      }
    }
  }
}

/**
 * Leaf D-Pad focusable seek bar: collects [positionMsFlow] locally so updating progress NEVER
 * recomposes the parent Player screen. Pressing `←` / `→` while focused seeks ±10s immediately.
 */
@Composable
private fun TvLeafSeekBar(
  positionMsFlow: StateFlow<Long>,
  durationMs: Long,
  onSeekBy: (Long) -> Unit,
  modifier: Modifier = Modifier
) {
  val currentPos by positionMsFlow.collectAsStateWithLifecycle()
  val fraction = if (durationMs > 0L) (currentPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()

  Column(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(if (isFocused) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else Color.Transparent)
      .then(if (isFocused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)
      .onPreviewKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action == KeyEvent.ACTION_DOWN) {
          when (native.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
              onSeekBy(-10_000L)
              true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
              onSeekBy(10_000L)
              true
            }
            else -> false
          }
        } else {
          false
        }
      }
      .focusable(interactionSource = interactionSource)
      .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(5.dp)
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxWidth()
        .height(if (isFocused) 14.dp else 8.dp),
      contentAlignment = Alignment.CenterStart
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(if (isFocused) 7.dp else 5.dp)
          .clip(RoundedCornerShape(4.dp))
          .background(MaterialTheme.colorScheme.surfaceVariant)
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(fraction)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.primary)
        )
      }
      if (isFocused) {
        val thumbOffset = (maxWidth - 14.dp) * fraction
        Box(
          modifier = Modifier
            .padding(start = thumbOffset.coerceAtLeast(0.dp))
            .size(14.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
        )
      }
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = formatDurationMs(currentPos),
        style = MaterialTheme.typography.labelMedium,
        color = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
      )
      if (isFocused) {
        Text(
          text = "← / → Tua ±10s",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.SemiBold
        )
      }
      Text(
        text = formatDurationMs(durationMs),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}

@Composable
private fun TvCleanKaraokeLyricsPane(
  trackId: String,
  parsedLyrics: ParsedLyrics,
  positionMsFlow: StateFlow<Long>,
  isLoading: Boolean,
  loadingMessage: String?,
  statusMessage: String?,
  hasAiOrFingerprint: Boolean,
  backdropColor: Color,
  largeKaraokeMode: Boolean,
  onSeekTo: (Long) -> Unit,
  onFetchAutoLyrics: () -> Unit,
  onRecognizeLyricsWithAi: () -> Unit,
  onSwitchToQueue: () -> Unit
) {
  when {
    isLoading -> {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          CircularProgressIndicator(modifier = Modifier.size(36.dp))
          Text(
            text = loadingMessage ?: "Đang tìm lời bài hát đồng bộ (.lrc)...",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
          )
        }
      }
    }

    parsedLyrics.isEmpty -> {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
          modifier = Modifier.padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.Lyrics,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp)
          )
          Text(
            text = "Chưa có lời bài hát",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = statusMessage ?: "Lời đã tìm trên Điện thoại sẽ tự đồng bộ sang TV. Bấm tìm tự động hoặc Nhận diện AI / Sóng âm.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
          )
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvActionButton(onClick = onFetchAutoLyrics, primary = true) {
              Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
              Text(
                text = "Tìm lời tự động",
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
              )
            }
            TvActionButton(onClick = onRecognizeLyricsWithAi) {
              Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
              Text(
                text = if (hasAiOrFingerprint) "Nhận diện AI / Sóng âm" else "Nhận diện AI",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
              )
            }
          }
          TvActionButton(
            onClick = onSwitchToQueue,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
          ) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(17.dp))
            Text("Xem danh sách bài trong Album", fontSize = 13.sp)
          }
        }
      }
    }

    parsedLyrics.isSynced -> {
      val currentPositionMs by positionMsFlow.collectAsStateWithLifecycle()
      val listState = rememberLazyListState()
      val activeIndex = remember(parsedLyrics.lines, currentPositionMs) {
        LrcParser.findActiveLineIndex(parsedLyrics.lines, currentPositionMs)
      }

      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val viewportHeightPx = with(density) { maxHeight.toPx() }
        val centerOffsetPx = -(viewportHeightPx * 0.34f).toInt()

        LaunchedEffect(trackId, activeIndex) {
          if (activeIndex >= 0) {
            runCatching {
              listState.animateScrollToItem(
                index = activeIndex,
                scrollOffset = centerOffsetPx
              )
            }
          }
        }

        LazyColumn(
          state = listState,
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(
            start = if (largeKaraokeMode) 48.dp else 24.dp,
            end = if (largeKaraokeMode) 48.dp else 24.dp,
            top = maxHeight * 0.28f,
            bottom = maxHeight * 0.42f
          ),
          verticalArrangement = Arrangement.spacedBy(if (largeKaraokeMode) 22.dp else 16.dp)
        ) {
          itemsIndexed(parsedLyrics.lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { index, line ->
            TvFloatingLyricLine(
              text = line.text,
              isActive = index == activeIndex,
              isPast = activeIndex >= 0 && index < activeIndex,
              largeKaraokeMode = largeKaraokeMode,
              onClick = { onSeekTo(line.timeMs) }
            )
          }
        }

        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .align(Alignment.TopCenter)
            .background(
              Brush.verticalGradient(
                listOf(backdropColor.copy(alpha = 0.72f), Color.Transparent)
              )
            )
        )
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .align(Alignment.BottomCenter)
            .background(
              Brush.verticalGradient(
                listOf(Color.Transparent, backdropColor.copy(alpha = 0.80f))
              )
            )
        )
      }
    }

    else -> {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = if (largeKaraokeMode) 48.dp else 24.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = parsedLyrics.plainText,
          fontSize = if (largeKaraokeMode) 26.sp else 19.sp,
          lineHeight = if (largeKaraokeMode) 38.sp else 30.sp,
          textAlign = if (largeKaraokeMode) TextAlign.Center else TextAlign.Start,
          color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
          modifier = Modifier.fillMaxWidth()
        )
      }
    }
  }
}

@Composable
private fun TvFloatingLyricLine(
  text: String,
  isActive: Boolean,
  isPast: Boolean,
  largeKaraokeMode: Boolean,
  onClick: () -> Unit
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val scale by animateFloatAsState(
    targetValue = when {
      isFocused -> 1.03f
      isActive -> 1.02f
      else -> 1.0f
    },
    animationSpec = tween(durationMillis = 120),
    label = "lyricScale"
  )
  val textColor by animateColorAsState(
    targetValue = when {
      isActive -> Color.White
      isFocused -> MaterialTheme.colorScheme.primary
      isPast -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f)
      else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    },
    animationSpec = tween(durationMillis = 150),
    label = "lyricColor"
  )
  val pillBg = when {
    isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    isFocused -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f)
    else -> Color.Transparent
  }
  val shape = RoundedCornerShape(14.dp)

  Box(
    modifier = Modifier
      .fillMaxWidth()
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .clip(shape)
      .background(pillBg)
      .then(
        if (isFocused) {
          Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
        } else {
          Modifier
        }
      )
      .clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        role = Role.Button,
        onClick = onClick
      )
      .padding(horizontal = 14.dp, vertical = if (isActive) 10.dp else 4.dp)
  ) {
    Text(
      text = text,
      fontSize = when {
        largeKaraokeMode && isActive -> 33.sp
        largeKaraokeMode -> 24.sp
        isActive -> 25.sp
        else -> 19.sp
      },
      lineHeight = when {
        largeKaraokeMode && isActive -> 44.sp
        largeKaraokeMode -> 34.sp
        isActive -> 34.sp
        else -> 27.sp
      },
      textAlign = if (largeKaraokeMode) TextAlign.Center else TextAlign.Start,
      fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
      color = textColor,
      modifier = Modifier.fillMaxWidth()
    )
  }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvPlayerQueuePane(
  queue: List<QueueTrackItem>,
  currentIndex: Int,
  leftFocusTarget: FocusRequester,
  onSelectTrackIndex: (Int) -> Unit
) {
  if (queue.isEmpty()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Text(
        text = "Hàng đợi phát đang trống.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
    return
  }

  val listState = rememberLazyListState()
  LaunchedEffect(currentIndex) {
    if (currentIndex in queue.indices) {
      runCatching { listState.animateScrollToItem((currentIndex - 1).coerceAtLeast(0)) }
    }
  }

  LazyColumn(
    state = listState,
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    itemsIndexed(queue, key = { idx, item -> "${idx}_${item.trackId}" }) { index, item ->
      val isPlayingThis = index == currentIndex
      TvFocusableSurface(
        onClick = { onSelectTrackIndex(index) },
        focusedScale = 1.012f,
        containerColor = if (isPlayingThis) {
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.40f)
        } else {
          MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
        },
        modifier = Modifier
          .fillMaxWidth()
          .focusProperties { left = leftFocusTarget }
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (isPlayingThis) {
              Icon(
                Icons.Rounded.GraphicEq,
                contentDescription = "Đang phát",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
              )
            } else {
              Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
          TrackArtworkBox(
            artworkUrl = item.artworkUrl,
            modifier = Modifier.size(38.dp),
            cornerRadiusDp = 8,
            decodeSizePx = 120
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = item.title,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.Medium,
              color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = item.artist,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
          if (item.durationMs > 0L) {
            Text(
              text = formatDurationMs(item.durationMs),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }
  }
}
