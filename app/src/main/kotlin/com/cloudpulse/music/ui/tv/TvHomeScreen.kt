package com.cloudpulse.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.AlbumGroup
import com.cloudpulse.music.domain.model.ListeningStats
import com.cloudpulse.music.playback.HandoffCandidate
import com.cloudpulse.music.sync.CloudSyncUiState
import com.cloudpulse.music.ui.player.TrackArtworkBox
import com.cloudpulse.music.ui.player.formatDurationMs
import kotlin.math.abs

@Composable
fun TvHomeScreen(
  handoffCandidate: HandoffCandidate?,
  albums: List<AlbumGroup>,
  recentTracks: List<TrackEntity>,
  listeningStats: ListeningStats,
  allTracksCount: Int,
  syncState: CloudSyncUiState,
  isRescanning: Boolean,
  onPlayHandoff: (HandoffCandidate) -> Unit,
  onOpenAlbum: (AlbumGroup) -> Unit,
  onQuickPlayAlbum: (AlbumGroup) -> Unit = onOpenAlbum,
  onOpenAllAlbums: () -> Unit = {},
  onOpenSearch: () -> Unit = {},
  onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
  onShuffleAll: () -> Unit,
  onSyncNow: () -> Unit,
  onRescanAllSources: () -> Unit,
  onOpenPairing: () -> Unit,
  modifier: Modifier = Modifier
) {
  // Prioritize recently played & artwork-rich albums on the Home row
  val featuredAlbums = remember(albums) {
    albums.sortedWith(
      compareByDescending<AlbumGroup> { alb -> alb.tracks.maxOfOrNull { it.lastPlayedAtEpochMs ?: 0L } ?: 0L }
        .thenByDescending { !it.artworkUrl.isNullOrBlank() }
        .thenByDescending { it.trackCount }
    ).take(16)
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(22.dp)
  ) {
    // Top Header + Quick TV Actions
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Music-C Phòng Khách",
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = if (allTracksCount > 0) {
              "${albums.size} Album • $allTracksCount bài hát" +
                if (syncState.isSignedIn) " • ${syncState.userEmail ?: "Đã đồng bộ"}" else ""
            } else {
              "Liên kết với Điện thoại / Web Companion để đồng bộ kho nhạc Lossless lên TV"
            },
            fontSize = 18.sp,
            lineHeight = 24.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          if (allTracksCount > 0) {
            TvActionButton(
              onClick = onOpenSearch,
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
              Icon(Icons.Rounded.Search, contentDescription = "Tìm kiếm", modifier = Modifier.size(20.dp))
              Text("Tìm", fontWeight = FontWeight.SemiBold, fontSize = 18.sp, maxLines = 1)
            }

            TvActionButton(
              onClick = onShuffleAll,
              primary = true,
              contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
            ) {
              Icon(
                Icons.Rounded.Shuffle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(20.dp)
              )
              Text(
                text = "Ngẫu nhiên",
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                maxLines = 1
              )
            }
          }

          if (syncState.isSignedIn) {
            TvActionButton(
              onClick = onSyncNow,
              enabled = !syncState.isSyncing,
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
              if (syncState.isSyncing) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              } else {
                Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(20.dp))
              }
              Text(
                text = if (syncState.isSyncing) "Đang đồng bộ..." else "Đồng bộ",
                fontWeight = FontWeight.Medium,
                fontSize = 18.sp,
                maxLines = 1
              )
            }

            TvActionButton(
              onClick = onRescanAllSources,
              enabled = !isRescanning,
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
              if (isRescanning) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
              }
              Text(
                text = if (isRescanning) "Đang quét..." else "Quét nguồn",
                fontWeight = FontWeight.Medium,
                fontSize = 18.sp,
                maxLines = 1
              )
            }
          } else {
            TvActionButton(
              onClick = onOpenPairing,
              primary = allTracksCount == 0,
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
              Icon(
                Icons.Rounded.QrCode2,
                contentDescription = null,
                tint = if (allTracksCount == 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
              )
              Text(
                text = "Liên kết TV",
                color = if (allTracksCount == 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                maxLines = 1
              )
            }
          }
        }
      }
    }

    // Empty onboarding hero when TV has no tracks yet
    if (allTracksCount == 0) {
      item {
        TvFocusableSurface(
          onClick = onOpenPairing,
          modifier = Modifier.fillMaxWidth(),
          containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
          focusedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
          ) {
            Box(
              modifier = Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Rounded.Tv,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(42.dp)
              )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "Kết nối kho nhạc từ Điện thoại hoặc PC trong 5 giây",
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = "Bấm OK để hiện Mã QR & Mã 8 ký tự trên TV — không cần gõ mật khẩu bằng Remote. Toàn bộ Album Cloud, EQ, Lyrics & API Keys sẽ tự đồng bộ về TV.",
                fontSize = 18.sp,
                lineHeight = 24.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.primary
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                Text(
                  text = "Mở Mã QR",
                  color = MaterialTheme.colorScheme.onPrimary,
                  fontWeight = FontWeight.Bold,
                  fontSize = 18.sp
                )
              }
            }
          }
        }
      }
    }

    // Row 1: Handoff "Tiếp tục nghe (từ Điện thoại / TV)"
    if (handoffCandidate != null) {
      item {
        val track = handoffCandidate.track
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Tiếp tục nghe (từ Điện thoại / TV)",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
          )
          TvFocusableSurface(
            onClick = { onPlayHandoff(handoffCandidate) },
            modifier = Modifier.fillMaxWidth(),
            focusedScale = 1.015f
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .background(
                  Brush.horizontalGradient(
                    listOf(
                      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                      MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                    )
                  )
                )
                .padding(16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
              TrackArtworkBox(
                artworkUrl = track.artworkUrl,
                modifier = Modifier.size(80.dp),
                cornerRadiusDp = 14,
                decodeSizePx = 220
              )
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                  text = if (handoffCandidate.hasResumePosition) {
                    "TIẾP TỤC TỪ ${formatDurationMs(handoffCandidate.resumePositionMs)}"
                  } else {
                    "NGHE GẦN NHẤT"
                  },
                  fontSize = 16.sp,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.Bold
                )
                Text(
                  text = track.title,
                  fontSize = 22.sp,
                  lineHeight = 28.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = "${track.artist} • ${track.album}",
                  fontSize = 18.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                  )
                  Text(
                    text = "Nghe tiếp",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                  )
                }
              }
            }
          }
        }
      }
    }

    // Row 2: Featured Albums (OK: Open Album Detail focused on Play All | Play key / Long-OK: Instant Play!)
    if (featuredAlbums.isNotEmpty()) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Album nổi bật (${albums.size}) — OK: Mở • ▶: Phát ngay",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
          )
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)
          ) {
            items(featuredAlbums, key = { it.key }) { album ->
              TvAlbumCard(
                album = album,
                onClick = { onOpenAlbum(album) },
                onQuickPlay = { onQuickPlayAlbum(album) }
              )
            }
            if (albums.size > featuredAlbums.size) {
              item(key = "see_all_albums") {
                TvFocusableSurface(
                  onClick = onOpenAllAlbums,
                  modifier = Modifier.width(192.dp)
                ) {
                  Column(
                    modifier = Modifier
                      .padding(12.dp)
                      .height(240.dp)
                      .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                  ) {
                    Box(
                      modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)),
                      contentAlignment = Alignment.Center
                    ) {
                      Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                      )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                      text = "Xem tất cả",
                      fontSize = 20.sp,
                      fontWeight = FontWeight.Bold
                    )
                    Text(
                      text = "${albums.size} Album",
                      fontSize = 18.sp,
                      color = MaterialTheme.colorScheme.primary
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    // Row 3: Recently Played
    if (recentTracks.isNotEmpty()) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Nghe gần đây",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
          )
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)
          ) {
            items(recentTracks.take(14), key = { "recent_${it.id}" }) { track ->
              TvTrackCard(
                track = track,
                badgeText = null,
                onClick = { onPlayTrack(track, recentTracks) }
              )
            }
          }
        }
      }
    }

    // Row 4: Top Most Played
    if (listeningStats.topTracks.isNotEmpty()) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Top nghe nhiều nhất",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
          )
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)
          ) {
            items(listeningStats.topTracks, key = { "top_${it.id}" }) { track ->
              TvTrackCard(
                track = track,
                badgeText = "${track.playCount} lượt nghe",
                onClick = { onPlayTrack(track, listeningStats.topTracks) }
              )
            }
          }
        }
      }
    }
  }
}

@Composable
fun TvAlbumCard(
  album: AlbumGroup,
  onClick: () -> Unit,
  onQuickPlay: (() -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  TvFocusableSurface(
    onClick = onClick,
    onLongClick = onQuickPlay,
    onPlayKeyPressed = onQuickPlay,
    modifier = modifier.width(192.dp)
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Box {
        if (!album.artworkUrl.isNullOrBlank()) {
          TrackArtworkBox(
            artworkUrl = album.artworkUrl,
            modifier = Modifier.size(168.dp),
            cornerRadiusDp = 12,
            decodeSizePx = 320
          )
        } else {
          TvAlbumPlaceholderArt(
            albumName = album.name,
            modifier = Modifier.size(168.dp)
          )
        }
        Surface(
          modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(6.dp),
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            Icon(
              Icons.Rounded.Album,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(14.dp)
            )
            Text(
              text = "${album.trackCount} bài",
              fontSize = 15.sp,
              fontWeight = FontWeight.SemiBold
            )
          }
        }
      }
      Text(
        text = album.name,
        fontSize = 18.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        minLines = 2
      )
      Text(
        text = album.subtitle,
        fontSize = 16.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

@Composable
private fun TvAlbumPlaceholderArt(
  albumName: String,
  modifier: Modifier = Modifier
) {
  val paletteIndex = remember(albumName) { abs(albumName.hashCode()) % PLACEHOLDER_GRADIENTS.size }
  val initials = remember(albumName) {
    albumName.trim()
      .split(Regex("""[\s\-_]+"""))
      .filter { it.isNotBlank() }
      .take(2)
      .joinToString("") { it.first().uppercase() }
      .ifBlank { "♪" }
  }
  val colors = PLACEHOLDER_GRADIENTS[paletteIndex]
  Box(
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .background(Brush.linearGradient(colors)),
    contentAlignment = Alignment.Center
  ) {
    Text(
      text = initials,
      fontSize = 36.sp,
      fontWeight = FontWeight.ExtraBold,
      color = Color.White.copy(alpha = 0.88f)
    )
  }
}

private val PLACEHOLDER_GRADIENTS = listOf(
  listOf(Color(0xFF0E4D64), Color(0xFF137177)),
  listOf(Color(0xFF2B2D6E), Color(0xFF543884)),
  listOf(Color(0xFF1F4E3D), Color(0xFF2D7A5E)),
  listOf(Color(0xFF5B2C3E), Color(0xFF8C3B55)),
  listOf(Color(0xFF3E3A5E), Color(0xFF1E4C7A))
)

@Composable
private fun TvTrackCard(
  track: TrackEntity,
  badgeText: String?,
  onClick: () -> Unit
) {
  TvFocusableSurface(
    onClick = onClick,
    modifier = Modifier.width(180.dp)
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      TrackArtworkBox(
        artworkUrl = track.artworkUrl,
        modifier = Modifier.size(156.dp),
        cornerRadiusDp = 12,
        decodeSizePx = 288
      )
      Text(
        text = track.title,
        fontSize = 18.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        minLines = 2
      )
      Text(
        text = badgeText ?: track.artist,
        fontSize = 16.sp,
        color = if (badgeText != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}
