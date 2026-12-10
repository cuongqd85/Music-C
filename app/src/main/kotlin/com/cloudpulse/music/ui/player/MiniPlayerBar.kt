package com.cloudpulse.music.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudpulse.music.playback.PlaybackUiState

@Composable
fun MiniPlayerBar(
  state: PlaybackUiState,
  onExpandClick: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSkipNext: () -> Unit,
  modifier: Modifier = Modifier
) {
  val track = state.currentTrack ?: return

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 10.dp, vertical = 4.dp)
      .clip(RoundedCornerShape(16.dp))
      .clickable(onClick = onExpandClick),
    color = MaterialTheme.colorScheme.surfaceVariant,
    border = BorderStroke(
      width = 1.dp,
      color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    ),
    tonalElevation = 6.dp,
    shadowElevation = 4.dp
  ) {
    Column {
      LinearProgressIndicator(
        progress = { state.progressFraction },
        modifier = Modifier
          .fillMaxWidth()
          .height(2.5.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f)
      )

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        TrackArtworkBox(
          artworkUrl = track.artworkUrl,
          modifier = Modifier.size(42.dp),
          cornerRadiusDp = 10
        )

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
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
              .padding(horizontal = 10.dp)
              .size(22.dp),
            strokeWidth = 2.5.dp
          )
        } else {
          FilledTonalIconButton(
            onClick = onTogglePlayPause,
            modifier = Modifier.size(40.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
              containerColor = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
          ) {
            Icon(
              imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
              modifier = Modifier.size(22.dp)
            )
          }
        }

        Spacer(modifier = Modifier.width(2.dp))

        IconButton(
          onClick = onSkipNext,
          modifier = Modifier.size(38.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = "Bài tiếp theo",
            modifier = Modifier.size(22.dp)
          )
        }
      }
    }
  }
}

@Composable
fun TrackArtworkBox(
  artworkUrl: String?,
  modifier: Modifier = Modifier,
  cornerRadiusDp: Int = 12
) {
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
    if (!artworkUrl.isNullOrBlank()) {
      AsyncImage(
        model = artworkUrl,
        contentDescription = "Ảnh bìa",
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize()
      )
    }
  }
}
