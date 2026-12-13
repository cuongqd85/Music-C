package com.cloudpulse.music.ui.player

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudpulse.music.data.local.TrackLyricsEntity
import com.cloudpulse.music.data.repository.LyricsRepository
import com.cloudpulse.music.data.repository.LyricsSearchCandidate
import com.cloudpulse.music.domain.lyrics.AiLyricsService
import com.cloudpulse.music.domain.lyrics.AiSongIdentification
import com.cloudpulse.music.domain.lyrics.LrcParser
import com.cloudpulse.music.domain.lyrics.LyricsLanguageHint
import com.cloudpulse.music.domain.lyrics.LyricsMatcher
import com.cloudpulse.music.domain.lyrics.LyricsSourceMeta
import com.cloudpulse.music.domain.lyrics.ParsedLyrics
import kotlinx.coroutines.launch

data class AudioRecognitionRequest(
  val trackId: String,
  val positionMs: Long,
  val durationMs: Long,
  val attemptIndex: Int = 0,
  val previousHeardLyrics: List<String> = emptyList(),
  val excludedGuesses: List<String> = emptyList(),
  val languageHint: LyricsLanguageHint = LyricsLanguageHint.AUTO
)

@Composable
fun LyricsPanel(
  trackId: String,
  currentTrackTitle: String,
  currentTrackArtist: String,
  lyricsEntity: TrackLyricsEntity?,
  parsedLyrics: ParsedLyrics,
  currentPositionMs: Long,
  isLoading: Boolean,
  loadingMessage: String? = null,
  statusMessage: String?,
  onSeekTo: (Long) -> Unit,
  onFetchAutoLyrics: () -> Unit,
  onOpenSearchLyrics: () -> Unit,
  onOpenManualEditor: () -> Unit,
  onApplyLyricsTrackMetadata: (newTitle: String, newArtist: String) -> Unit,
  hideRenameSuggestion: Boolean = false,
  onHideRenameSuggestionForever: (() -> Unit)? = null,
  selectedLanguageHint: LyricsLanguageHint = LyricsLanguageHint.AUTO,
  onSelectLanguageHint: (LyricsLanguageHint) -> Unit = {},
  onRecognizeByAudio: (() -> Unit)? = null,
  onAdjustLyricsOffset: ((newOffsetMs: Long) -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  var showSyncAdjustBar by remember(trackId) { mutableStateOf(false) }
  var dismissedRenameForTrack by remember(trackId) { mutableStateOf(false) }
  Surface(
    modifier = modifier
      .fillMaxSize()
      .clip(RoundedCornerShape(24.dp)),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
  ) {
    when {
      isLoading -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center
        ) {
          CircularProgressIndicator(modifier = Modifier.size(32.dp))
          Spacer(modifier = Modifier.height(14.dp))
          Text(
            text = loadingMessage ?: "Đang tìm lời bài hát trên LRCLIB...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
          )
        }
      }

      parsedLyrics.isEmpty -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center
        ) {
          Icon(
            imageVector = Icons.Rounded.Lyrics,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(40.dp)
          )
          Spacer(modifier = Modifier.height(10.dp))
          Text(
            text = "Chưa có lời bài hát",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
          )
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = statusMessage
              ?: "Tìm lời theo tên bài hát từ LRCLIB, nhận diện bằng AI theo đoạn lời nhớ được, hoặc tự dán lời (.lrc).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
          )
          Spacer(modifier = Modifier.height(14.dp))
          Button(
            onClick = onOpenSearchLyrics,
            modifier = Modifier.fillMaxWidth()
          ) {
            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Tìm lời (LRCLIB / AI)")
          }
          if (onRecognizeByAudio != null) {
            Spacer(modifier = Modifier.height(8.dp))
            LanguageHintSelectorRow(
              selected = selectedLanguageHint,
              onSelect = onSelectLanguageHint
            )
            Spacer(modifier = Modifier.height(6.dp))
            FilledTonalButton(
              onClick = onRecognizeByAudio,
              modifier = Modifier.fillMaxWidth()
            ) {
              Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(
                if (selectedLanguageHint == LyricsLanguageHint.AUTO) {
                  "AI tự nghe nhiều đoạn & chọn lời"
                } else {
                  "AI nghe (${selectedLanguageHint.shortLabel}) & chọn lời"
                }
              )
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            FilledTonalButton(
              onClick = onFetchAutoLyrics,
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Tìm tự động", maxLines = 1)
            }
            OutlinedButton(
              onClick = onOpenManualEditor,
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Dán .lrc", maxLines = 1)
            }
          }
        }
      }

      else -> {
        Column(modifier = Modifier.fillMaxSize()) {
          // Lyrics source header & clear "Sai lời? Tìm lại" action
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            val sourceInfo = remember(lyricsEntity) {
              LyricsSourceMeta.decode(lyricsEntity?.source, lyricsEntity?.syncedLrc)
            }
            val modeLabel = if (parsedLyrics.isSynced) "Đồng bộ" else "Lời thường"
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              if (sourceInfo.isStudioLocked) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = MaterialTheme.colorScheme.primaryContainer
                ) {
                  Text(
                    text = "🔒 Studio",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    maxLines = 1
                  )
                }
                Text(
                  text = modeLabel,
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              } else {
                Text(
                  text = "${sourceInfo.displayOrigin} • $modeLabel",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
              if (parsedLyrics.isSynced && onAdjustLyricsOffset != null) {
                val hasOffset = parsedLyrics.offsetMs != 0L
                FilterChip(
                  selected = showSyncAdjustBar || hasOffset,
                  onClick = { showSyncAdjustBar = !showSyncAdjustBar },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Rounded.Tune,
                      contentDescription = "Căn chỉnh nhịp lời",
                      modifier = Modifier.size(15.dp)
                    )
                  },
                  label = {
                    Text(
                      text = if (hasOffset) LrcParser.formatOffsetSeconds(parsedLyrics.offsetMs) else "Nhịp",
                      style = MaterialTheme.typography.labelSmall,
                      maxLines = 1
                    )
                  }
                )
                Spacer(Modifier.width(4.dp))
              }
              AssistChip(
                onClick = onOpenSearchLyrics,
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                  )
                },
                label = { Text("Đổi lời", style = MaterialTheme.typography.labelSmall, maxLines = 1) }
              )
              if (onRecognizeByAudio != null) {
                IconButton(onClick = onRecognizeByAudio, modifier = Modifier.size(32.dp)) {
                  Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "AI nghe lại & chọn lời khác",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                  )
                }
              }
              IconButton(onClick = onFetchAutoLyrics, modifier = Modifier.size(32.dp)) {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = "Tìm lại tự động",
                  modifier = Modifier.size(17.dp)
                )
              }
              IconButton(onClick = onOpenManualEditor, modifier = Modifier.size(32.dp)) {
                Icon(
                  imageVector = Icons.Rounded.EditNote,
                  contentDescription = "Chỉnh sửa lời",
                  modifier = Modifier.size(17.dp)
                )
              }
            }
          }

          // Collapsible Lyrics Timing Offset Bar (persisted per track via LRC [offset:+/-ms])
          AnimatedVisibility(visible = parsedLyrics.isSynced && showSyncAdjustBar && onAdjustLyricsOffset != null) {
            val offsetMs = parsedLyrics.offsetMs
            val offsetStatus = when {
              offsetMs > 0L -> "Sớm hơn ${LrcParser.formatOffsetSeconds(offsetMs)}"
              offsetMs < 0L -> "Trễ hơn ${LrcParser.formatOffsetSeconds(offsetMs)}"
              else -> "Mặc định (0.0s)"
            }
            Card(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
              colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
              )
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Căn chỉnh nhịp lời",
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.SemiBold
                    )
                    Text(
                      text = offsetStatus,
                      style = MaterialTheme.typography.labelSmall,
                      color = if (offsetMs != 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                      fontWeight = if (offsetMs != 0L) FontWeight.SemiBold else FontWeight.Normal
                    )
                  }
                  if (offsetMs != 0L) {
                    TextButton(
                      onClick = { onAdjustLyricsOffset?.invoke(0L) },
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                      )
                      Spacer(Modifier.width(3.dp))
                      Text("Đặt lại", style = MaterialTheme.typography.labelSmall)
                    }
                  }
                }

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  OutlinedButton(
                    onClick = { onAdjustLyricsOffset?.invoke((offsetMs - 1_000L).coerceIn(-LrcParser.MAX_OFFSET_MS, LrcParser.MAX_OFFSET_MS)) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                  ) {
                    Text("−1.0s", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                  }
                  FilledTonalButton(
                    onClick = { onAdjustLyricsOffset?.invoke((offsetMs - 200L).coerceIn(-LrcParser.MAX_OFFSET_MS, LrcParser.MAX_OFFSET_MS)) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                  ) {
                    Text("−0.2s", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                  }
                  FilledTonalButton(
                    onClick = { onAdjustLyricsOffset?.invoke((offsetMs + 200L).coerceIn(-LrcParser.MAX_OFFSET_MS, LrcParser.MAX_OFFSET_MS)) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                  ) {
                    Text("+0.2s", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                  }
                  OutlinedButton(
                    onClick = { onAdjustLyricsOffset?.invoke((offsetMs + 1_000L).coerceIn(-LrcParser.MAX_OFFSET_MS, LrcParser.MAX_OFFSET_MS)) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                  ) {
                    Text("+1.0s", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                  }
                }

                Text(
                  text = "Lời chậm hơn giọng hát → bấm + (Sớm) • Lời nhanh hơn → bấm − (Trễ). Tự lưu riêng từng bài.",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }

          val renameSourceInfo = remember(lyricsEntity) {
            LyricsSourceMeta.decode(lyricsEntity?.source, lyricsEntity?.syncedLrc)
          }
          if (!hideRenameSuggestion && !dismissedRenameForTrack && renameSourceInfo.differsFrom(currentTrackTitle, currentTrackArtist)) {
            val matchedTitle = renameSourceInfo.matchedTitle.orEmpty()
            val matchedArtist = renameSourceInfo.matchedArtist.orEmpty()
            Card(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
              colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
              )
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                  )
                  Spacer(Modifier.width(6.dp))
                  Text(
                    text = "Khớp lời? Đổi tên theo lời này",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                  IconButton(
                    onClick = { dismissedRenameForTrack = true },
                    modifier = Modifier.size(26.dp)
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Close,
                      contentDescription = "Ẩn gợi ý đổi tên",
                      modifier = Modifier.size(16.dp),
                      tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                    )
                  }
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  val subtitle = if (matchedArtist.isNotBlank()) "$matchedTitle — $matchedArtist" else matchedTitle
                  Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                  )
                  if (onHideRenameSuggestionForever != null) {
                    TextButton(
                      onClick = {
                        dismissedRenameForTrack = true
                        onHideRenameSuggestionForever()
                      },
                      contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                      Text("Ẩn luôn", style = MaterialTheme.typography.labelSmall)
                    }
                  }
                  Spacer(Modifier.width(2.dp))
                  FilledTonalButton(
                    onClick = { onApplyLyricsTrackMetadata(matchedTitle, matchedArtist) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                  ) {
                    Text("Đổi tên", style = MaterialTheme.typography.labelSmall)
                  }
                }
              }
            }
          }

          if (parsedLyrics.isSynced) {
            SyncedLyricsList(
              trackId = trackId,
              parsedLyrics = parsedLyrics,
              currentPositionMs = currentPositionMs,
              onSeekTo = onSeekTo,
              modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
            )
          } else {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
              Text(
                text = parsedLyrics.plainText,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
                color = MaterialTheme.colorScheme.onSurface
              )
              Spacer(modifier = Modifier.height(24.dp))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SyncedLyricsList(
  trackId: String,
  parsedLyrics: ParsedLyrics,
  currentPositionMs: Long,
  onSeekTo: (Long) -> Unit,
  modifier: Modifier = Modifier
) {
  val listState = rememberLazyListState()
  val activeIndex = remember(parsedLyrics.lines, currentPositionMs) {
    LrcParser.findActiveLineIndex(parsedLyrics.lines, currentPositionMs)
  }

  LaunchedEffect(trackId, activeIndex) {
    if (activeIndex >= 0 && !listState.isScrollInProgress) {
      val scrollTarget = (activeIndex - 2).coerceAtLeast(0)
      listState.animateScrollToItem(scrollTarget)
    }
  }

  LazyColumn(
    state = listState,
    modifier = modifier,
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 18.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    itemsIndexed(
      items = parsedLyrics.lines,
      key = { index, line -> "${line.timeMs}_$index" }
    ) { index, line ->
      val isActive = index == activeIndex
      val isPast = activeIndex >= 0 && index < activeIndex

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .background(
            if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.surface.copy(alpha = 0f)
          )
          .clickable { onSeekTo(line.timeMs) }
          .padding(horizontal = 12.dp, vertical = 8.dp)
      ) {
        Text(
          text = line.text,
          style = if (isActive) {
            MaterialTheme.typography.titleMedium.copy(
              fontWeight = FontWeight.Bold,
              lineHeight = 26.sp
            )
          } else {
            MaterialTheme.typography.bodyLarge.copy(
              fontWeight = FontWeight.Normal,
              lineHeight = 24.sp
            )
          },
          color = when {
            isActive -> MaterialTheme.colorScheme.primary
            isPast -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.onSurfaceVariant
          }
        )
      }
    }
  }
}

@Composable
private fun LanguageHintSelectorRow(
  selected: LyricsLanguageHint,
  onSelect: (LyricsLanguageHint) -> Unit
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(6.dp)
  ) {
    LyricsLanguageHint.entries.forEach { lang ->
      FilterChip(
        selected = selected == lang,
        onClick = { onSelect(lang) },
        label = { Text(lang.shortLabel, style = MaterialTheme.typography.labelSmall) }
      )
    }
  }
}

private enum class LyricsSearchMode {
  TITLE_LRCLIB,
  AI_SNIPPET
}

@Composable
fun LyricsSearchDialog(
  initialTitle: String,
  initialArtist: String,
  durationMs: Long,
  lyricsRepository: LyricsRepository,
  aiLyricsService: AiLyricsService,
  aiKeyConfigured: Boolean,
  selectedLanguageHint: LyricsLanguageHint = LyricsLanguageHint.AUTO,
  onSelectLanguageHint: (LyricsLanguageHint) -> Unit = {},
  startWithAudioRecognition: Boolean = false,
  onOpenAiConfig: () -> Unit,
  onRecognizeByAudioClip: (suspend (attemptIndex: Int, previousHeard: List<String>, excludedGuesses: List<String>, languageHint: LyricsLanguageHint) -> Result<AiSongIdentification>)? = null,
  onDismiss: () -> Unit,
  onSelectCandidate: (candidate: LyricsSearchCandidate, updateTrackInfo: Boolean) -> Unit
) {
  val isGeneric = remember(initialTitle) { LyricsMatcher.isGenericTrackTitle(initialTitle) }
  val initialSplit = remember(initialTitle, initialArtist) {
    LyricsMatcher.extractTitleAndArtistCandidates(initialTitle, initialArtist).firstOrNull()
  }
  var searchMode by rememberSaveable(startWithAudioRecognition) {
    mutableStateOf(if (startWithAudioRecognition) LyricsSearchMode.AI_SNIPPET else LyricsSearchMode.TITLE_LRCLIB)
  }
  var titleQuery by rememberSaveable(initialTitle) {
    mutableStateOf(
      if (isGeneric) ""
      else initialSplit?.first ?: LyricsMatcher.cleanTrackTitleForSearch(initialTitle)
    )
  }
  var artistQuery by rememberSaveable(initialArtist) {
    mutableStateOf(
      initialSplit?.second?.takeIf { it.isNotBlank() }
        ?: if (initialArtist.lowercase() in setOf(
            "nghệ sĩ chưa rõ", "unknown artist", "google drive (chia sẻ)", "google drive", "nguồn trực tuyến"
          )
        ) "" else initialArtist
    )
  }
  var snippetQuery by rememberSaveable { mutableStateOf("") }
  var aiResult by remember { mutableStateOf<AiSongIdentification?>(null) }
  var updateTrackInfo by rememberSaveable(initialTitle) { mutableStateOf(isGeneric) }
  var isSearching by remember { mutableStateOf(false) }
  var activeAiAction by remember { mutableStateOf<String?>(null) }
  var audioAttemptCount by remember { mutableStateOf(0) }
  var accumulatedHeardLyrics by remember { mutableStateOf<List<String>>(emptyList()) }
  var excludedGuesses by remember { mutableStateOf<List<String>>(emptyList()) }
  var autoAudioTriggered by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }
  var results by remember { mutableStateOf<List<LyricsSearchCandidate>>(emptyList()) }
  var hasSearched by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  val voiceInputLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult()
  ) { res ->
    if (res.resultCode == Activity.RESULT_OK) {
      val spoken = res.data
        ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        ?.firstOrNull()
        ?.trim()
      if (!spoken.isNullOrBlank()) {
        snippetQuery = spoken
      }
    }
  }

  fun runTitleSearch(customTitle: String = titleQuery, customArtist: String = artistQuery) {
    if (customTitle.isBlank() || isSearching) return
    scope.launch {
      isSearching = true
      errorText = null
      lyricsRepository.searchCandidates(customTitle, customArtist, durationMs, selectedLanguageHint)
        .onSuccess { list ->
          results = list
          hasSearched = true
        }
        .onFailure { err ->
          errorText = err.localizedMessage ?: "Lỗi kết nối LRCLIB"
        }
      isSearching = false
    }
  }

  fun runAiAudioRecognition(retryMoreSegments: Boolean = false) {
    val recognizer = onRecognizeByAudioClip ?: return
    if (isSearching) return
    val nextAttempt = if (retryMoreSegments) audioAttemptCount else 0
    val nextExcluded = if (retryMoreSegments && aiResult != null) {
      val prevLabel = listOf(aiResult!!.title, aiResult!!.artist)
        .filter { it.isNotBlank() }
        .joinToString(" - ")
      if (prevLabel.isNotBlank() && prevLabel !in excludedGuesses) excludedGuesses + prevLabel
      else excludedGuesses
    } else if (!retryMoreSegments) {
      emptyList()
    } else {
      excludedGuesses
    }
    val nextHeardHistory = if (retryMoreSegments) accumulatedHeardLyrics else emptyList()

    scope.launch {
      isSearching = true
      activeAiAction = "audio"
      errorText = null
      if (!retryMoreSegments) aiResult = null
      recognizer(nextAttempt, nextHeardHistory, nextExcluded, selectedLanguageHint).onSuccess { identified ->
        audioAttemptCount = nextAttempt + 1
        excludedGuesses = nextExcluded
        if (identified.heardLyrics.isNotBlank() && identified.heardLyrics !in nextHeardHistory) {
          accumulatedHeardLyrics = (nextHeardHistory + identified.heardLyrics).takeLast(4)
        } else {
          accumulatedHeardLyrics = nextHeardHistory
        }
        aiResult = identified
        titleQuery = identified.title
        artistQuery = identified.artist
        if (identified.heardLyrics.isNotBlank() && snippetQuery.isBlank()) {
          snippetQuery = identified.heardLyrics
        }
        lyricsRepository.searchCandidates(identified.title, identified.artist, durationMs, selectedLanguageHint)
          .onSuccess { list ->
            results = list
            hasSearched = true
          }
          .onFailure { err ->
            errorText = "AI nghe & nhận diện \"${identified.title}\" nhưng lỗi tra LRCLIB: ${err.localizedMessage}"
          }
      }.onFailure { err ->
        audioAttemptCount = nextAttempt + 1
        excludedGuesses = nextExcluded
        errorText = err.localizedMessage ?: "Không nhận diện được đoạn nhạc này. Hãy bấm \"Nghe thêm đoạn khác\" hoặc tua tới đoạn có lời hát."
      }
      activeAiAction = null
      isSearching = false
    }
  }

  LaunchedEffect(startWithAudioRecognition, aiKeyConfigured) {
    if (startWithAudioRecognition && aiKeyConfigured && !autoAudioTriggered && onRecognizeByAudioClip != null) {
      autoAudioTriggered = true
      runAiAudioRecognition(retryMoreSegments = false)
    }
  }

  fun runAiTitleLookup() {
    if (isGeneric || isSearching) return
    scope.launch {
      isSearching = true
      activeAiAction = "title"
      errorText = null
      aiResult = null
      aiLyricsService.identifySongFromTitle(
        rawTitle = initialTitle,
        rawArtist = initialArtist,
        languageHint = selectedLanguageHint
      ).onSuccess { identified ->
        aiResult = identified
        titleQuery = identified.title
        artistQuery = identified.artist
        lyricsRepository.searchCandidates(identified.title, identified.artist, durationMs, selectedLanguageHint)
          .onSuccess { list ->
            results = list
            hasSearched = true
          }
          .onFailure { err ->
            errorText = "AI đã tách \"${identified.title}\" nhưng lỗi tra LRCLIB: ${err.localizedMessage}"
          }
      }.onFailure { err ->
        errorText = err.localizedMessage ?: "AI chưa nhận diện được từ tên bài — hãy gõ thêm câu hát hoặc ca sĩ."
      }
      activeAiAction = null
      isSearching = false
    }
  }

  fun runAiSnippetLookup() {
    if (snippetQuery.trim().length < 2 || isSearching) return
    scope.launch {
      isSearching = true
      activeAiAction = "snippet"
      errorText = null
      aiResult = null
      aiLyricsService.identifySongFromSnippet(
        lyricSnippet = snippetQuery,
        hintTitle = initialTitle,
        hintArtist = initialArtist,
        languageHint = selectedLanguageHint
      ).onSuccess { identified ->
        aiResult = identified
        titleQuery = identified.title
        artistQuery = identified.artist
        lyricsRepository.searchCandidates(identified.title, identified.artist, durationMs, selectedLanguageHint)
          .onSuccess { list ->
            results = list
            hasSearched = true
          }
          .onFailure { err ->
            errorText = "AI đã nhận diện \"${identified.title}\" nhưng lỗi tra LRCLIB: ${err.localizedMessage}"
          }
      }.onFailure { err ->
        errorText = err.localizedMessage ?: "Không thể nhận diện bài hát bằng AI"
      }
      activeAiAction = null
      isSearching = false
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tìm lời bài hát") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Mode switcher: LRCLIB by title vs AI by remembered lyric snippet
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(
            selected = searchMode == LyricsSearchMode.TITLE_LRCLIB,
            onClick = { searchMode = LyricsSearchMode.TITLE_LRCLIB },
            label = { Text("Theo tên bài") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp)) }
          )
          FilterChip(
            selected = searchMode == LyricsSearchMode.AI_SNIPPET,
            onClick = { searchMode = LyricsSearchMode.AI_SNIPPET },
            label = { Text("AI thông minh") },
            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
          )
        }

        // Language hint chips (boosts both AI transcription accuracy and LRCLIB ranking)
        LanguageHintSelectorRow(
          selected = selectedLanguageHint,
          onSelect = onSelectLanguageHint
        )

        if (searchMode == LyricsSearchMode.TITLE_LRCLIB) {
          if (isGeneric) {
            Text(
              text = "File có tên chung \"$initialTitle\". Nhập tên bài hát thật hoặc chuyển sang tab AI (Câu hát).",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary
            )
          }
          OutlinedTextField(
            value = titleQuery,
            onValueChange = { titleQuery = it },
            label = { Text("Tên bài hát") },
            placeholder = { Text("VD: Rhythm of the Rain") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
          OutlinedTextField(
            value = artistQuery,
            onValueChange = { artistQuery = it },
            label = { Text("Ca sĩ / Ban nhạc (tùy chọn)") },
            placeholder = { Text("VD: The Cascades") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
          Button(
            onClick = { runTitleSearch() },
            enabled = titleQuery.isNotBlank() && !isSearching,
            modifier = Modifier.fillMaxWidth()
          ) {
            if (isSearching) {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
              )
              Spacer(Modifier.width(8.dp))
              Text("Đang tìm trên LRCLIB...")
            } else {
              Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Tìm kiếm LRCLIB")
            }
          }
        } else {
          if (!aiKeyConfigured) {
            Card(
              modifier = Modifier.fillMaxWidth(),
              colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
              )
            ) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Text(
                  text = "Chưa nạp AI API Key. Bạn có thể nạp 1 hoặc nhiều Key (Gemini, OpenAI, Groq, OpenRouter) để AI nhận diện bài hát từ 1–2 câu lời nhớ được.",
                  style = MaterialTheme.typography.bodySmall
                )
                FilledTonalButton(
                  onClick = onOpenAiConfig,
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Nạp AI API Key ngay")
                }
              }
            }
          } else {
            if (!isGeneric) {
              FilledTonalButton(
                onClick = ::runAiTitleLookup,
                enabled = !isSearching,
                modifier = Modifier.fillMaxWidth()
              ) {
                if (isSearching && activeAiAction == "title") {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                  Spacer(Modifier.width(8.dp))
                  Text("AI đang tách tên & tra lời...")
                } else {
                  Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("AI tự tìm theo tên bài hiện tại")
                }
              }
            }
            if (onRecognizeByAudioClip != null) {
              FilledTonalButton(
                onClick = { runAiAudioRecognition(retryMoreSegments = audioAttemptCount > 0) },
                enabled = !isSearching,
                modifier = Modifier.fillMaxWidth()
              ) {
                if (isSearching && activeAiAction == "audio") {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                  Spacer(Modifier.width(8.dp))
                  Text(
                    if (audioAttemptCount > 0) "Đang nghe thêm 2 đoạn mới..."
                    else "Đang trích 2 đoạn (16s) & nghe lời..."
                  )
                } else {
                  Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text(
                    if (audioAttemptCount > 0) "Sai bài? Nghe thêm đoạn khác (Lần ${audioAttemptCount + 1})"
                    else "AI tự nghe 2 đoạn nhạc (16s)"
                  )
                }
              }
            }
            OutlinedTextField(
              value = snippetQuery,
              onValueChange = { snippetQuery = it },
              label = { Text("Chưa khớp? Gõ hoặc bấm Mic nói câu lời") },
              placeholder = { Text("VD: Khánh Ly hoặc nói 1 câu hát bạn nghe...") },
              minLines = 2,
              maxLines = 3,
              trailingIcon = {
                IconButton(
                  onClick = {
                    val langLocale = when (selectedLanguageHint) {
                      LyricsLanguageHint.VIETNAMESE -> "vi-VN"
                      LyricsLanguageHint.ENGLISH -> "en-US"
                      LyricsLanguageHint.CHINESE -> "zh-CN"
                      LyricsLanguageHint.KOREAN -> "ko-KR"
                      LyricsLanguageHint.JAPANESE -> "ja-JP"
                      LyricsLanguageHint.AUTO -> "vi-VN"
                    }
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                      putExtra(RecognizerIntent.EXTRA_LANGUAGE, langLocale)
                      putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói hoặc hát 1 câu lời bài hát...")
                    }
                    runCatching { voiceInputLauncher.launch(intent) }.onFailure {
                      errorText = "Thiết bị chưa bật nhận diện giọng nói Google."
                    }
                  },
                  enabled = !isSearching
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Nói câu hát bằng giọng nói",
                    tint = MaterialTheme.colorScheme.primary
                  )
                }
              },
              modifier = Modifier.fillMaxWidth()
            )
            Button(
              onClick = ::runAiSnippetLookup,
              enabled = snippetQuery.trim().length >= 2 && !isSearching,
              modifier = Modifier.fillMaxWidth()
            ) {
              if (isSearching && activeAiAction == "snippet") {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("AI đang nhận diện & tra lời...")
              } else {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("AI nhận diện theo gợi ý")
              }
            }
          }

          aiResult?.let { id ->
            Card(
              modifier = Modifier.fillMaxWidth(),
              colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
              )
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text(
                  text = "AI nhận diện: ${id.title}",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary
                )
                val langSuffix = if (id.language.isNotBlank()) " • ${id.language}" else ""
                Text(
                  text = "${id.artist.ifBlank { "Nghệ sĩ chưa rõ" }}$langSuffix",
                  style = MaterialTheme.typography.bodySmall
                )
                if (id.heardLyrics.isNotBlank()) {
                  Text(
                    text = "Nghe được: \"${id.heardLyrics}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                  )
                }
                if (id.note.isNotBlank()) {
                  Text(
                    text = id.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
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
            .clickable { updateTrackInfo = !updateTrackInfo }
        ) {
          Checkbox(checked = updateTrackInfo, onCheckedChange = { updateTrackInfo = it })
          Text(
            text = "Cập nhật tên bài, nghệ sĩ & ảnh bìa vào thư viện",
            style = MaterialTheme.typography.bodySmall
          )
        }

        if (errorText != null) {
          Text(
            text = errorText!!,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
          )
        }

        if (hasSearched && results.isEmpty() && errorText == null) {
          Text(
            text = "Không tìm thấy kết quả phù hợp trên LRCLIB. Thử bỏ tên ca sĩ hoặc gõ ngắn hơn.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }

        if (results.isNotEmpty()) {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 210.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            items(results, key = { "${it.id}_${it.trackName}_${it.artistName}" }) { candidate ->
              Card(
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { onSelectCandidate(candidate, updateTrackInfo) },
                colors = CardDefaults.cardColors(
                  containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = candidate.trackName,
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                      text = if (candidate.hasSyncedLyrics) "LRC" else "Text",
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.Bold,
                      color = if (candidate.hasSyncedLyrics) {
                        MaterialTheme.colorScheme.primary
                      } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                      }
                    )
                  }
                  val durPart = if (candidate.durationSec > 0) {
                    " • ${formatDurationMs(candidate.durationSec * 1000L)}"
                  } else ""
                  Text(
                    text = "${candidate.artistName}$durPart",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Đóng") }
    }
  )
}

@Composable
fun ManualLyricsEditorDialog(
  trackTitle: String,
  initialContent: String,
  onDismiss: () -> Unit,
  onSave: (String) -> Unit
) {
  var content by rememberSaveable(trackTitle, initialContent) { mutableStateOf(initialContent) }
  val previewParsed = remember(content) { LrcParser.parse(content) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Lời bài hát • $trackTitle", maxLines = 1) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = when {
            content.isBlank() -> "Dán lời chuẩn .lrc (ví dụ: [00:12.00] Câu hát) hoặc lời thường. Để trống để xóa lời."
            previewParsed.isSynced -> "✓ Đã nhận diện ${previewParsed.lines.size} dòng LRC đồng bộ theo thời gian."
            else -> "✓ Sẽ lưu ở chế độ lời thường (Plain Lyrics)."
          },
          style = MaterialTheme.typography.bodySmall,
          color = if (previewParsed.isSynced) {
            MaterialTheme.colorScheme.primary
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          }
        )
        OutlinedTextField(
          value = content,
          onValueChange = { content = it },
          placeholder = { Text("[00:15.20] Dòng lời đầu tiên...\n[00:20.50] Dòng lời tiếp theo...") },
          minLines = 6,
          maxLines = 12,
          modifier = Modifier.fillMaxWidth()
        )
      }
    },
    confirmButton = {
      Button(onClick = { onSave(content) }) {
        Text("Lưu lời")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Hủy")
      }
    }
  )
}
