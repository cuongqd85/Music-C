package com.cloudpulse.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.repository.PlaylistSummary
import com.cloudpulse.music.domain.model.AlbumGroup
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.ui.player.TrackArtworkBox
import com.cloudpulse.music.ui.player.formatDurationMs

@Composable
fun TvAlbumsGridScreen(
  albums: List<AlbumGroup>,
  onSelectAlbum: (AlbumGroup) -> Unit,
  modifier: Modifier = Modifier
) {
  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    Text(
      text = "Thư viện Album (${albums.size})",
      style = MaterialTheme.typography.headlineSmall,
      fontWeight = FontWeight.Bold
    )

    if (albums.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
          text = "Chưa có Album nào. Hãy vào mục Đồng bộ & Cài đặt để liên kết kho nhạc Cloud!",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    } else {
      LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 166.dp),
        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
      ) {
        items(albums, key = { it.key }) { album ->
          TvAlbumCard(
            album = album,
            onClick = { onSelectAlbum(album) }
          )
        }
      }
    }
  }
}

/**
 * Split 2-column 16:9 TV Album Detail Screen:
 * - Left pane (fixed `250.dp`): Album artwork, title, metadata & big D-Pad action buttons.
 * - Right pane (`weight(1f)`, full height): Spacious scrollable track list showing 7-8 songs at once
 *   so users can browse and pick any specific song effortlessly with their TV remote.
 */
@Composable
fun TvAlbumDetailScreen(
  album: AlbumGroup,
  currentTrackId: String?,
  isRescanning: Boolean,
  onBack: () -> Unit,
  onPlayAll: () -> Unit,
  onShufflePlay: () -> Unit,
  onRescanAlbum: () -> Unit,
  onPlayTrackAt: (Int) -> Unit,
  modifier: Modifier = Modifier
) {
  val firstTrackFocus = remember { FocusRequester() }
  LaunchedEffect(album.key) {
    if (album.tracks.isNotEmpty()) {
      runCatching { firstTrackFocus.requestFocus() }
    }
  }

  Row(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(22.dp)
  ) {
    // ================= LEFT PANE: Cover Art + Album Info + Actions =================
    Surface(
      modifier = Modifier
        .width(248.dp)
        .fillMaxHeight(),
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f)
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          TrackArtworkBox(
            artworkUrl = album.artworkUrl,
            modifier = Modifier.size(144.dp),
            cornerRadiusDp = 16
          )
          Text(
            text = album.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "${album.subtitle} • ${album.trackCount} bài",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
          ) {
            Text(
              text = album.provider.displayName,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
              maxLines = 1
            )
          }
        }

        Column(
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          TvActionButton(
            onClick = onPlayAll,
            primary = true,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
          ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
            Text(
              text = "Phát tất cả",
              color = MaterialTheme.colorScheme.onPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 14.sp
            )
          }
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            TvActionButton(
              onClick = onShufflePlay,
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
            ) {
              Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(17.dp))
              Text("Trộn", fontSize = 13.sp, maxLines = 1)
            }
            if (album.savedSourceId != null || album.tracks.any { it.savedSourceId != null }) {
              TvActionButton(
                onClick = onRescanAlbum,
                enabled = !isRescanning,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
              ) {
                if (isRescanning) {
                  CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                } else {
                  Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                }
                Text("Quét lại", fontSize = 13.sp, maxLines = 1)
              }
            }
          }
          TvActionButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(17.dp))
            Text("Quay lại Album", fontSize = 13.sp)
          }
        }
      }
    }

    // ================= RIGHT PANE: Full-Height Track List =================
    Column(
      modifier = Modifier
        .weight(1f)
        .fillMaxHeight(),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = "Danh sách bài hát (${album.trackCount})",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold
        )
        Text(
          text = "Bấm OK để chọn phát bài bất kỳ",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }

      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        itemsIndexed(album.tracks, key = { _, track -> track.id }) { index, track ->
          TvTrackListRow(
            index = index + 1,
            track = track,
            isPlayingTrack = track.id == currentTrackId,
            onClick = { onPlayTrackAt(index) },
            modifier = if (index == 0) Modifier.focusRequester(firstTrackFocus) else Modifier
          )
        }
      }
    }
  }
}

@Composable
fun TvPlaylistsScreen(
  favoriteTracks: List<TrackEntity>,
  playlists: List<PlaylistSummary>,
  onOpenFavorites: () -> Unit,
  onOpenPlaylist: (PlaylistSummary) -> Unit,
  modifier: Modifier = Modifier
) {
  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    Text(
      text = "Playlist & Yêu thích",
      style = MaterialTheme.typography.headlineSmall,
      fontWeight = FontWeight.Bold
    )

    LazyVerticalGrid(
      columns = GridCells.Adaptive(minSize = 196.dp),
      contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
      modifier = Modifier.fillMaxSize()
    ) {
      item(key = "smart_favorites") {
        TvFocusableSurface(
          onClick = onOpenFavorites,
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .background(
                Brush.linearGradient(
                  listOf(
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f),
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                  )
                )
              )
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Box(
              modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.24f)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(34.dp)
              )
            }
            Text(
              text = "Bài hát yêu thích",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = "${favoriteTracks.size} bài hát đã thả tim",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }

      items(playlists, key = { it.playlist.id }) { summary ->
        TvFocusableSurface(
          onClick = { onOpenPlaylist(summary) },
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            if (!summary.coverUrl.isNullOrBlank()) {
              TrackArtworkBox(
                artworkUrl = summary.coverUrl,
                modifier = Modifier.size(64.dp),
                cornerRadiusDp = 14
              )
            } else {
              Box(
                modifier = Modifier
                  .size(64.dp)
                  .clip(RoundedCornerShape(14.dp))
                  .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(32.dp)
                )
              }
            }
            Text(
              text = summary.playlist.name,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = "${summary.trackCount} bài hát",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }
  }
}

@Composable
fun TvPlaylistDetailScreen(
  title: String,
  subtitle: String,
  tracks: List<TrackEntity>,
  currentTrackId: String?,
  onBack: () -> Unit,
  onPlayAll: () -> Unit,
  onShufflePlay: () -> Unit,
  onPlayTrackAt: (Int) -> Unit,
  modifier: Modifier = Modifier
) {
  Row(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(22.dp)
  ) {
    Surface(
      modifier = Modifier
        .width(240.dp)
        .fillMaxHeight(),
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f)
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (tracks.isNotEmpty()) {
            TvActionButton(onClick = onPlayAll, primary = true, modifier = Modifier.fillMaxWidth()) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
              Text("Phát tất cả", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            TvActionButton(onClick = onShufflePlay, modifier = Modifier.fillMaxWidth()) {
              Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
              Text("Ngẫu nhiên", fontSize = 14.sp)
            }
          }
          TvActionButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Quay lại", fontSize = 14.sp)
          }
        }
      }
    }

    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxHeight()
    ) {
      if (tracks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(
            text = "Danh sách này chưa có bài hát nào.",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            TvTrackListRow(
              index = index + 1,
              track = track,
              isPlayingTrack = track.id == currentTrackId,
              onClick = { onPlayTrackAt(index) }
            )
          }
        }
      }
    }
  }
}

@Composable
fun TvTrackListRow(
  index: Int,
  track: TrackEntity,
  isPlayingTrack: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  val formatBadge = AudioFormatHelper.detectBadge(track.mimeType, track.remoteFileId)
  TvFocusableSurface(
    onClick = onClick,
    modifier = modifier.fillMaxWidth(),
    focusedScale = 1.012f,
    containerColor = if (isPlayingTrack) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
    } else {
      MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f)
    }
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.Center) {
        if (isPlayingTrack) {
          Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = "Đang phát",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
          )
        } else {
          Text(
            text = index.toString(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      TrackArtworkBox(
        artworkUrl = track.artworkUrl,
        modifier = Modifier.size(40.dp),
        cornerRadiusDp = 8
      )

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = track.title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = if (isPlayingTrack) FontWeight.Bold else FontWeight.Medium,
          color = if (isPlayingTrack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = track.artist,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }

      if (track.isFavorite) {
        Icon(
          imageVector = Icons.Rounded.Favorite,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.size(16.dp)
        )
      }

      if (formatBadge != null) {
        Surface(
          shape = RoundedCornerShape(6.dp),
          color = if (formatBadge.isLossless) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
          } else {
            MaterialTheme.colorScheme.surfaceVariant
          }
        ) {
          Text(
            text = formatBadge.codecLabel,
            style = MaterialTheme.typography.labelSmall,
            color = if (formatBadge.isLossless) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            maxLines = 1
          )
        }
      }

      if (track.durationMs > 0L) {
        Text(
          text = formatDurationMs(track.durationMs),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
  }
}
