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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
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

private enum class TvAlbumFilter(val label: String) {
  DEFAULT("Mặc định"),
  A_TO_Z("A–Z"),
  RECENT("Mới nghe"),
  MOST_TRACKS("Nhiều bài"),
  LOSSLESS("Lossless FLAC")
}

@Composable
fun TvAlbumsGridScreen(
  albums: List<AlbumGroup>,
  lastOpenedAlbumKey: String? = null,
  onSelectAlbum: (AlbumGroup) -> Unit,
  onQuickPlayAlbum: (AlbumGroup) -> Unit = onSelectAlbum,
  onOpenSearch: () -> Unit = {},
  modifier: Modifier = Modifier
) {
  var activeFilter by rememberSaveable { mutableStateOf(TvAlbumFilter.DEFAULT) }
  val gridState = rememberLazyGridState()
  val restoreFocusRequester = remember { FocusRequester() }

  val displayedAlbums = remember(albums, activeFilter) {
    when (activeFilter) {
      TvAlbumFilter.DEFAULT -> albums
      TvAlbumFilter.A_TO_Z -> albums.sortedBy { it.name.lowercase() }
      TvAlbumFilter.RECENT -> albums.sortedByDescending { alb ->
        alb.tracks.maxOfOrNull { it.lastPlayedAtEpochMs ?: 0L } ?: 0L
      }
      TvAlbumFilter.MOST_TRACKS -> albums.sortedByDescending { it.trackCount }
      TvAlbumFilter.LOSSLESS -> albums.filter { alb ->
        alb.tracks.any { AudioFormatHelper.detectBadge(it.mimeType, it.remoteFileId)?.isLossless == true }
      }
    }
  }

  // Restore focus cleanly back to the exact Album card user just exited via BACK!
  LaunchedEffect(lastOpenedAlbumKey, displayedAlbums.size) {
    if (!lastOpenedAlbumKey.isNullOrBlank()) {
      val targetIdx = displayedAlbums.indexOfFirst { it.key == lastOpenedAlbumKey }
      if (targetIdx >= 0) {
        runCatching {
          gridState.scrollToItem(targetIdx)
          restoreFocusRequester.requestFocus()
        }
      }
    }
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column {
        Text(
          text = "Thư viện Album (${displayedAlbums.size})",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold
        )
        Text(
          text = "OK: Mở Album • Phím ▶ hoặc giữ OK: Phát ngay cả Album",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }

      TvActionButton(
        onClick = onOpenSearch,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
      ) {
        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("Tìm Album", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
      }
    }

    // Sort / Filter bar
    Row(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      TvAlbumFilter.entries.forEach { option ->
        TvActionButton(
          onClick = { activeFilter = option },
          selected = activeFilter == option,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
          Text(
            text = option.label,
            fontSize = 13.sp,
            fontWeight = if (activeFilter == option) FontWeight.Bold else FontWeight.Medium
          )
        }
      }
    }

    if (displayedAlbums.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
          text = if (albums.isEmpty()) {
            "Chưa có Album nào. Hãy vào mục Cài đặt để liên kết kho nhạc Cloud!"
          } else {
            "Không có Album nào khớp bộ lọc \"${activeFilter.label}\"."
          },
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    } else {
      LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 166.dp),
        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
      ) {
        items(displayedAlbums, key = { it.key }) { album ->
          val cardModifier = if (album.key == lastOpenedAlbumKey) {
            Modifier.focusRequester(restoreFocusRequester)
          } else {
            Modifier
          }
          TvAlbumCard(
            album = album,
            onClick = { onSelectAlbum(album) },
            onQuickPlay = { onQuickPlayAlbum(album) },
            modifier = cardModifier
          )
        }
      }
    }
  }
}

/**
 * Split 2-column 16:9 TV Album Detail Screen with rock-solid D-Pad focus wiring:
 * - Opens with immediate focus on the primary `▶ Phát tất cả` button (so `OK -> OK` plays the whole album!).
 * - Pressing `→` from any left action button jumps straight to Track #1 on the right.
 * - Pressing `←` from ANY track row on the right jumps cleanly back to `▶ Phát tất cả`
 *   (never overshooting straight into the Navigation Rail!).
 */
@OptIn(ExperimentalComposeUiApi::class)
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
  val playAllFocus = remember { FocusRequester() }
  val firstTrackFocus = remember { FocusRequester() }

  LaunchedEffect(album.key) {
    runCatching { playAllFocus.requestFocus() }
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
        .width(252.dp)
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
            cornerRadiusDp = 16,
            decodeSizePx = 320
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
            modifier = Modifier
              .fillMaxWidth()
              .focusRequester(playAllFocus)
              .focusProperties {
                if (album.tracks.isNotEmpty()) right = firstTrackFocus
              },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
          ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(21.dp))
            Text(
              text = "Phát tất cả (${album.trackCount})",
              color = MaterialTheme.colorScheme.onPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 14.sp,
              maxLines = 1
            )
          }
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            TvActionButton(
              onClick = onShufflePlay,
              modifier = Modifier
                .weight(1f)
                .focusProperties {
                  if (album.tracks.isNotEmpty() && album.savedSourceId == null && album.tracks.none { it.savedSourceId != null }) {
                    right = firstTrackFocus
                  }
                },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
            ) {
              Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(17.dp))
              Text("Trộn", fontSize = 13.sp, maxLines = 1)
            }
            if (album.savedSourceId != null || album.tracks.any { it.savedSourceId != null }) {
              TvActionButton(
                onClick = onRescanAlbum,
                enabled = !isRescanning,
                modifier = Modifier
                  .weight(1f)
                  .focusProperties {
                    if (album.tracks.isNotEmpty()) right = firstTrackFocus
                  },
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
            modifier = Modifier
              .fillMaxWidth()
              .focusProperties {
                if (album.tracks.isNotEmpty()) right = firstTrackFocus
              },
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
          text = "← Về nút Phát tất cả • OK phát từ bài chọn",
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
          val rowMod = Modifier
            .then(if (index == 0) Modifier.focusRequester(firstTrackFocus) else Modifier)
            .focusProperties { left = playAllFocus }
          TvTrackListRow(
            index = index + 1,
            track = track,
            isPlayingTrack = track.id == currentTrackId,
            onClick = { onPlayTrackAt(index) },
            modifier = rowMod
          )
        }
      }
    }
  }
}

@Composable
fun TvPlaylistsScreen(
  favoriteTracks: List<TrackEntity>,
  losslessTracksCount: Int = 0,
  recentTracksCount: Int = 0,
  topTracksCount: Int = 0,
  playlists: List<PlaylistSummary>,
  onOpenFavorites: () -> Unit,
  onOpenLosslessSmart: () -> Unit = {},
  onOpenRecentSmart: () -> Unit = {},
  onOpenTopSmart: () -> Unit = {},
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
      text = "Playlist & Bộ sưu tập Thông minh",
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
        TvSmartPlaylistCard(
          title = "Bài hát yêu thích",
          subtitle = "${favoriteTracks.size} bài hát đã thả tim",
          icon = Icons.Rounded.Favorite,
          accent = MaterialTheme.colorScheme.tertiary,
          onClick = onOpenFavorites
        )
      }

      if (losslessTracksCount > 0) {
        item(key = "smart_lossless") {
          TvSmartPlaylistCard(
            title = "Nhạc Lossless Hi-Res",
            subtitle = "$losslessTracksCount bài FLAC / WAV / ALAC",
            icon = Icons.Rounded.HighQuality,
            accent = MaterialTheme.colorScheme.primary,
            onClick = onOpenLosslessSmart
          )
        }
      }

      if (recentTracksCount > 0) {
        item(key = "smart_recent") {
          TvSmartPlaylistCard(
            title = "Nghe gần đây",
            subtitle = "$recentTracksCount bài mới phát",
            icon = Icons.Rounded.History,
            accent = MaterialTheme.colorScheme.secondary,
            onClick = onOpenRecentSmart
          )
        }
      }

      if (topTracksCount > 0) {
        item(key = "smart_top") {
          TvSmartPlaylistCard(
            title = "Top nghe nhiều nhất",
            subtitle = "$topTracksCount bài yêu thích nhất",
            icon = Icons.Rounded.Whatshot,
            accent = Color(0xFFFF8A50),
            onClick = onOpenTopSmart
          )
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
                cornerRadiusDp = 14,
                decodeSizePx = 192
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
private fun TvSmartPlaylistCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  accent: Color,
  onClick: () -> Unit
) {
  TvFocusableSurface(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .background(
          Brush.linearGradient(
            listOf(
              accent.copy(alpha = 0.26f),
              MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.20f)
            )
          )
        )
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Box(
        modifier = Modifier
          .size(60.dp)
          .clip(RoundedCornerShape(15.dp))
          .background(accent.copy(alpha = 0.24f)),
        contentAlignment = Alignment.Center
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = accent,
          modifier = Modifier.size(32.dp)
        )
      }
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

@OptIn(ExperimentalComposeUiApi::class)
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
  val playAllFocus = remember { FocusRequester() }
  val backFocus = remember { FocusRequester() }
  val firstTrackFocus = remember { FocusRequester() }

  LaunchedEffect(title, tracks.isNotEmpty()) {
    runCatching {
      if (tracks.isNotEmpty()) playAllFocus.requestFocus() else backFocus.requestFocus()
    }
  }

  Row(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(22.dp)
  ) {
    Surface(
      modifier = Modifier
        .width(244.dp)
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
            TvActionButton(
              onClick = onPlayAll,
              primary = true,
              modifier = Modifier
                .fillMaxWidth()
                .focusRequester(playAllFocus)
                .focusProperties { right = firstTrackFocus }
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
              Text("Phát tất cả (${tracks.size})", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            TvActionButton(
              onClick = onShufflePlay,
              modifier = Modifier
                .fillMaxWidth()
                .focusProperties { right = firstTrackFocus }
            ) {
              Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
              Text("Ngẫu nhiên", fontSize = 14.sp)
            }
          }
          TvActionButton(
            onClick = onBack,
            modifier = Modifier
              .fillMaxWidth()
              .focusRequester(backFocus)
              .focusProperties {
                if (tracks.isNotEmpty()) right = firstTrackFocus
              }
          ) {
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
            val rowMod = Modifier
              .then(if (index == 0) Modifier.focusRequester(firstTrackFocus) else Modifier)
              .focusProperties { left = playAllFocus }
            TvTrackListRow(
              index = index + 1,
              track = track,
              isPlayingTrack = track.id == currentTrackId,
              onClick = { onPlayTrackAt(index) },
              modifier = rowMod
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
        cornerRadiusDp = 8,
        decodeSizePx = 128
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
