package com.cloudpulse.music.ui.tv

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudpulse.music.audio.EqState
import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.domain.lyrics.LrcParser
import com.cloudpulse.music.domain.lyrics.ParsedLyrics
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.domain.model.RepeatMode
import com.cloudpulse.music.playback.PlaybackUiState
import com.cloudpulse.music.playback.QueueTrackItem
import com.cloudpulse.music.playback.SleepTimerMode
import com.cloudpulse.music.ui.player.TrackArtworkBox
import com.cloudpulse.music.ui.player.formatDurationMs

private enum class TvPlayerRightTab {
  LYRICS,
  QUEUE
}

/**
 * Redesigned 16:9 Living-Room / Karaoke Player strictly sized for `960×540 dp` Android TV + Overscan:
 * - Left pane (~40%): Responsive `160.dp` cover art, title/artist, non-wrapping audio quality badge,
 *   progress bar, compact D-Pad transport + quick EQ/Sleep tools — zero top/bottom/right clipping!
 * - Right pane (~60%): Dual-tab header (`Lời bài hát` | `Danh sách bài`) + inline lyrics offset controls.
 *   Lyrics render as clean Apple/Spotify-style floating typography with ZERO box/shadow artifacts,
 *   smooth vertical auto-centering, top/bottom gradient fade, and AI/Fingerprint lyrics lookup support.
 */
@Composable
fun TvPlayerScreen(
  playbackState: PlaybackUiState,
  isFavorite: Boolean,
  parsedLyrics: ParsedLyrics,
  isLoadingLyrics: Boolean,
  lyricsLoadingMessage: String?,
  lyricsStatusMessage: String?,
  hasAiOrFingerprint: Boolean,
  eqState: EqState,
  eqPresets: List<EqPresetEntity>,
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
  onAdjustLyricsOffset: (Long) -> Unit,
  onSelectEqPreset: (EqPresetEntity) -> Unit,
  onToggleEqEnabled: (Boolean) -> Unit,
  onStartSleepTimerMinutes: (Int) -> Unit,
  onStartSleepTimerEndOfTrack: () -> Unit,
  onCancelSleepTimer: () -> Unit,
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  val activity = context as? Activity
  var rightTab by rememberSaveable { mutableStateOf(TvPlayerRightTab.LYRICS) }
  var showEqDialog by remember { mutableStateOf(false) }
  var showSleepDialog by remember { mutableStateOf(false) }

  // Keep TV screen awake only while actively playing inside Living-Room Player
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
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
            MaterialTheme.colorScheme.background
          ),
          radius = 1100f
        )
      )
      .padding(start = 18.dp, end = 24.dp, top = 16.dp, bottom = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(22.dp)
  ) {
    // ================= LEFT PANE (~40%): Artwork + Info + Compact Controls =================
    Column(
      modifier = Modifier
        .weight(0.40f)
        .fillMaxHeight(),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceBetween
    ) {
      // Top section: Artwork + Track Metadata + Non-wrapping Quality Pills
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        TrackArtworkBox(
          artworkUrl = track.artworkUrl,
          modifier = Modifier.size(162.dp),
          cornerRadiusDp = 18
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
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
          ) {
            Text(
              text = track.provider.displayName,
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

      // Middle section: Progress Bar + Timestamps
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        LinearProgressIndicator(
          progress = { playbackState.progressFraction },
          modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp)),
          color = MaterialTheme.colorScheme.primary,
          trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Text(
            text = formatDurationMs(playbackState.currentPositionMs),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          Text(
            text = formatDurationMs(playbackState.durationMs),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      // Bottom section: Compact Transport + Quick Tools (strictly sized to fit 100% without clipping)
      Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          TvActionButton(
            onClick = onToggleShuffle,
            selected = playbackState.shuffleEnabled,
            contentPadding = PaddingValues(9.dp)
          ) {
            Icon(
              Icons.Rounded.Shuffle,
              contentDescription = "Trộn bài",
              tint = if (playbackState.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp)
            )
          }
          TvActionButton(
            onClick = onSkipPrevious,
            contentPadding = PaddingValues(10.dp)
          ) {
            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Bài trước", modifier = Modifier.size(22.dp))
          }
          TvActionButton(
            onClick = onTogglePlayPause,
            primary = true,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
          ) {
            if (playbackState.isBuffering) {
              CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.onPrimary
              )
            } else {
              Icon(
                imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playbackState.isPlaying) "Tạm dừng" else "Phát",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(26.dp)
              )
            }
          }
          TvActionButton(
            onClick = onSkipNext,
            contentPadding = PaddingValues(10.dp)
          ) {
            Icon(Icons.Rounded.SkipNext, contentDescription = "Bài tiếp", modifier = Modifier.size(22.dp))
          }
          TvActionButton(
            onClick = onCycleRepeat,
            selected = playbackState.repeatMode != RepeatMode.OFF,
            contentPadding = PaddingValues(9.dp)
          ) {
            Icon(
              imageVector = if (playbackState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
              contentDescription = "Lặp lại",
              tint = if (playbackState.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp)
            )
          }
        }

        // Quick tools row (compact labels so nothing ever clips horizontally)
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          TvActionButton(
            onClick = { onSeekBy(-10_000L) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
          ) {
            Icon(Icons.Rounded.Replay10, contentDescription = "Lùi 10s", modifier = Modifier.size(17.dp))
          }
          TvActionButton(
            onClick = { onSeekBy(10_000L) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
          ) {
            Icon(Icons.Rounded.Forward10, contentDescription = "Tới 10s", modifier = Modifier.size(17.dp))
          }
          TvActionButton(
            onClick = onToggleFavorite,
            selected = isFavorite,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
          ) {
            Icon(
              imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
              contentDescription = "Yêu thích",
              tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(17.dp)
            )
          }
          TvActionButton(
            onClick = { showEqDialog = true },
            selected = eqState.enabled,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
          ) {
            Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("EQ", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
          }
          TvActionButton(
            onClick = { showSleepDialog = true },
            selected = playbackState.sleepTimer.isActive,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
          ) {
            Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
              text = if (playbackState.sleepTimer.isActive) {
                formatDurationMs(playbackState.sleepTimer.remainingMs)
              } else {
                "Ngủ"
              },
              fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              softWrap = false
            )
          }
        }
      }
    }

    // ================= RIGHT PANE (~60%): Dual-Tab (Karaoke Lyrics | Album Track Queue) =================
    val panelBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f)
    Surface(
      modifier = Modifier
        .weight(0.60f)
        .fillMaxHeight(),
      shape = RoundedCornerShape(22.dp),
      color = panelBg
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        // Compact Top Tab + Lyrics Timing Header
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
              TvActionButton(
                onClick = onFetchAutoLyrics,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Tìm lại lời", modifier = Modifier.size(16.dp))
              }
            }
          }
        }

        // Content Body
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
                currentPositionMs = playbackState.currentPositionMs,
                isLoading = isLoadingLyrics,
                loadingMessage = lyricsLoadingMessage,
                statusMessage = lyricsStatusMessage,
                hasAiOrFingerprint = hasAiOrFingerprint,
                backdropColor = MaterialTheme.colorScheme.background,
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
                onSelectTrackIndex = onSkipToQueueIndex
              )
            }
          }
        }
      }
    }
  }

  // Quick EQ Preset Picker Dialog
  if (showEqDialog) {
    AlertDialog(
      onDismissRequest = { showEqDialog = false },
      title = { Text("Chọn nhanh Preset EQ phòng khách", fontWeight = FontWeight.Bold) },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          TvActionButton(
            onClick = { onToggleEqEnabled(!eqState.enabled) },
            selected = eqState.enabled,
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = if (eqState.enabled) "EQ đang BẬT (bấm để Tắt)" else "EQ đang TẮT (bấm để Bật)",
              fontWeight = FontWeight.SemiBold
            )
          }
          eqPresets.forEach { preset ->
            val isSelected = eqState.enabled && eqState.activePresetId == preset.id
            TvActionButton(
              onClick = {
                onSelectEqPreset(preset)
                showEqDialog = false
              },
              selected = isSelected,
              modifier = Modifier.fillMaxWidth()
            ) {
              Text(
                text = if (isSelected) "✓ ${preset.name}" else preset.name,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
              )
            }
          }
        }
      },
      confirmButton = {
        TvActionButton(onClick = { showEqDialog = false }) { Text("Đóng") }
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

/**
 * Clean Apple-Music / Spotify-TV style Karaoke Lyrics viewport:
 * - Floating borderless typography with zero hollow box/shadow artifacts on inactive lines.
 * - Soft luminous glow highlight ONLY on the single active singing line, centered smoothly in viewport.
 * - Gentle top & bottom gradient fade masks so lyrics flow cinematically.
 */
@Composable
private fun TvCleanKaraokeLyricsPane(
  trackId: String,
  parsedLyrics: ParsedLyrics,
  currentPositionMs: Long,
  isLoading: Boolean,
  loadingMessage: String?,
  statusMessage: String?,
  hasAiOrFingerprint: Boolean,
  backdropColor: Color,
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
            text = statusMessage ?: "Bấm OK để tự động đọc lời nhúng hoặc tải lời Karaoke (.lrc) từ LRCLIB.",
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
            if (hasAiOrFingerprint) {
              TvActionButton(onClick = onRecognizeLyricsWithAi) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Nhận diện AI / Sóng âm", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
              }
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
            start = 24.dp,
            end = 24.dp,
            top = maxHeight * 0.28f,
            bottom = maxHeight * 0.42f
          ),
          verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
          itemsIndexed(parsedLyrics.lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { index, line ->
            TvFloatingLyricLine(
              text = line.text,
              isActive = index == activeIndex,
              isPast = activeIndex >= 0 && index < activeIndex,
              onClick = { onSeekTo(line.timeMs) }
            )
          }
        }

        // Top & bottom subtle gradient fades for cinematic Karaoke feel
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
          .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = parsedLyrics.plainText,
          fontSize = 19.sp,
          lineHeight = 30.sp,
          color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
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
    animationSpec = tween(durationMillis = 180),
    label = "lyricScale"
  )
  val textColor by animateColorAsState(
    targetValue = when {
      isActive -> Color.White
      isFocused -> MaterialTheme.colorScheme.primary
      isPast -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f)
      else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    },
    animationSpec = tween(durationMillis = 200),
    label = "lyricColor"
  )
  val pillBg by animateColorAsState(
    targetValue = when {
      isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
      isFocused -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f)
      else -> Color.Transparent
    },
    animationSpec = tween(durationMillis = 180),
    label = "lyricBg"
  )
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
      fontSize = if (isActive) 25.sp else 19.sp,
      lineHeight = if (isActive) 34.sp else 27.sp,
      fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
      color = textColor,
      modifier = Modifier.fillMaxWidth()
    )
  }
}

@Composable
private fun TvPlayerQueuePane(
  queue: List<QueueTrackItem>,
  currentIndex: Int,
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
        modifier = Modifier.fillMaxWidth()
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
            cornerRadiusDp = 8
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
