package com.cloudpulse.music.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloudpulse.music.playback.PlaybackUiState
import kotlinx.coroutines.flow.StateFlow

@Composable
fun MiniPlayerBar(
  state: PlaybackUiState,
  onExpandClick: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSkipNext: () -> Unit,
  onSkipPrevious: (() -> Unit)? = null,
  positionMsFlow: StateFlow<Long>? = null,
  modifier: Modifier = Modifier
) {
  val track = state.currentTrack ?: return
  val swipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
  var cumulativeDragX by remember(track.trackId) { mutableFloatStateOf(0f) }

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 10.dp, vertical = 4.dp)
      .clip(RoundedCornerShape(16.dp))
      .pointerInput(track.trackId, onSkipPrevious) {
        detectHorizontalDragGestures(
          onDragStart = { cumulativeDragX = 0f },
          onHorizontalDrag = { _, dragAmount -> cumulativeDragX += dragAmount },
          onDragEnd = {
            if (cumulativeDragX <= -swipeThresholdPx) {
              onSkipNext()
            } else if (cumulativeDragX >= swipeThresholdPx) {
              onSkipPrevious?.invoke()
            }
            cumulativeDragX = 0f
          },
          onDragCancel = { cumulativeDragX = 0f }
        )
      }
      .clickable(onClick = onExpandClick),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f),
    border = BorderStroke(
      width = 1.dp,
      color = if (state.isPlaying) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
      } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
      }
    ),
    tonalElevation = 8.dp,
    shadowElevation = 6.dp
  ) {
    Column {
      MiniPlayerLeafProgressBar(
        durationMs = state.durationMs,
        fallbackFraction = state.progressFraction,
        positionMsFlow = positionMsFlow
      )

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        TrackArtworkBox(
          artworkUrl = track.artworkUrl,
          modifier = Modifier.size(44.dp),
          cornerRadiusDp = 10,
          decodeSizePx = 144
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "${track.artist} • ${track.provider.displayName}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }

        Spacer(modifier = Modifier.width(6.dp))

        if (state.isBuffering) {
          CircularProgressIndicator(
            modifier = Modifier
              .padding(horizontal = 12.dp)
              .size(24.dp),
            strokeWidth = 2.5.dp
          )
        } else {
          FilledTonalIconButton(
            onClick = onTogglePlayPause,
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
              containerColor = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
          ) {
            Icon(
              imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
              modifier = Modifier.size(24.dp)
            )
          }
        }

        Spacer(modifier = Modifier.width(2.dp))

        IconButton(
          onClick = onSkipNext,
          modifier = Modifier.size(48.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = "Bài tiếp theo",
            modifier = Modifier.size(24.dp)
          )
        }
      }
    }
  }
}

@Composable
private fun MiniPlayerLeafProgressBar(
  durationMs: Long,
  fallbackFraction: Float,
  positionMsFlow: StateFlow<Long>?
) {
  val fraction = if (positionMsFlow != null) {
    val pos by positionMsFlow.collectAsStateWithLifecycle()
    if (durationMs > 0L) (pos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
  } else {
    fallbackFraction
  }
  LinearProgressIndicator(
    progress = { fraction },
    modifier = Modifier
      .fillMaxWidth()
      .height(3.dp),
    color = MaterialTheme.colorScheme.primary,
    trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
  )
}

@Composable
fun TrackArtworkBox(
  artworkUrl: String?,
  modifier: Modifier = Modifier,
  cornerRadiusDp: Int = 12,
  decodeSizePx: Int = 288
) {
  val context = LocalContext.current
  val imageRequest = remember(artworkUrl, decodeSizePx, context) {
    if (artworkUrl.isNullOrBlank()) null
    else ImageRequest.Builder(context)
      .data(artworkUrl)
      .size(decodeSizePx)
      .allowRgb565(true)
      .build()
  }

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(cornerRadiusDp.dp))
      .background(MaterialTheme.colorScheme.primaryContainer),
    contentAlignment = Alignment.Center
  ) {
    Icon(
      imageVector = Icons.Rounded.MusicNote,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onPrimaryContainer
    )
    if (imageRequest != null) {
      AsyncImage(
        model = imageRequest,
        contentDescription = "Ảnh bìa",
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize()
      )
    }
  }
}
