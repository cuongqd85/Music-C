package com.cloudpulse.music.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.data.local.PlaylistEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.repository.PlaylistSummary
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.ui.player.TrackArtworkBox

@Composable
fun PlaylistCollectionView(
  favoritesCount: Int,
  playlists: List<PlaylistSummary>,
  onOpenFavorites: () -> Unit,
  onPlayFavorites: () -> Unit,
  onCreatePlaylist: () -> Unit,
  onOpenPlaylist: (PlaylistSummary) -> Unit,
  onPlayPlaylist: (PlaylistSummary) -> Unit,
  onRenamePlaylist: (PlaylistEntity) -> Unit,
  onDeletePlaylist: (PlaylistEntity) -> Unit
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    // Smart Playlist: Favorites
    item(key = "smart_favorites_card") {
      Card(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(onClick = onOpenFavorites),
        colors = CardDefaults.cardColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        )
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Box(
            modifier = Modifier
              .size(54.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
          ) {
            Icon(
              imageVector = Icons.Rounded.Favorite,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(28.dp)
            )
          }
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Bài hát yêu thích",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold
            )
            Text(
              text = "Playlist thông minh • $favoritesCount bài hát",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          if (favoritesCount > 0) {
            IconButton(onClick = onPlayFavorites) {
              Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Phát yêu thích",
                tint = MaterialTheme.colorScheme.primary
              )
            }
          }
        }
      }
    }

    item(key = "create_playlist_btn") {
      Button(
        onClick = onCreatePlaylist,
        modifier = Modifier.fillMaxWidth()
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Tạo Playlist mới")
      }
    }

    if (playlists.isEmpty()) {
      item(key = "empty_playlists") {
        Text(
          text = "Chưa có Playlist tự tạo nào. Hãy tạo Playlist mới hoặc bấm ⋮ ở bất kỳ bài hát nào để chọn \"Thêm vào Playlist\".",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(top = 8.dp)
        )
      }
    } else {
      items(playlists, key = { it.playlist.id }) { summary ->
        var menuExpanded by remember { mutableStateOf(false) }
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenPlaylist(summary) },
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
          )
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            TrackArtworkBox(
              artworkUrl = summary.coverUrl,
              modifier = Modifier.size(54.dp),
              cornerRadiusDp = 12
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = summary.playlist.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              val descPart = summary.playlist.description?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
              Text(
                text = "${summary.trackCount} bài hát$descPart",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
            if (summary.trackCount > 0) {
              IconButton(onClick = { onPlayPlaylist(summary) }) {
                Icon(
                  imageVector = Icons.Rounded.PlayArrow,
                  contentDescription = "Phát Playlist",
                  tint = MaterialTheme.colorScheme.primary
                )
              }
            }
            Box {
              IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Tùy chọn Playlist")
              }
              DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                  text = { Text("Đổi tên / Mô tả") },
                  leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                  onClick = {
                    menuExpanded = false
                    onRenamePlaylist(summary.playlist)
                  }
                )
                DropdownMenuItem(
                  text = { Text("Xóa Playlist") },
                  leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                  onClick = {
                    menuExpanded = false
                    onDeletePlaylist(summary.playlist)
                  }
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun PlaylistDetailContent(
  innerPadding: PaddingValues,
  title: String,
  subtitle: String,
  coverUrl: String?,
  isSmartFavorites: Boolean,
  tracks: List<TrackEntity>,
  activeTrackId: String?,
  onBack: () -> Unit,
  onRename: (() -> Unit)?,
  onDelete: (() -> Unit)?,
  onDownloadAll: () -> Unit,
  onPlayTracks: (List<TrackEntity>, Int) -> Unit,
  onMoveTrack: ((fromIndex: Int, toIndex: Int) -> Unit)?,
  onRemoveTrack: (TrackEntity) -> Unit
) {
  val hasCloudTracks = remember(tracks) {
    tracks.any { it.provider != CloudProviderType.LOCAL.dbValue }
  }
  val hasDownloadableTracks = remember(tracks) {
    tracks.any {
      it.provider != CloudProviderType.LOCAL.dbValue &&
        it.downloadState != DownloadState.DOWNLOADED.name
    }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(innerPadding),
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        IconButton(onClick = onBack) {
          Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại Playlist")
        }
        Text(
          text = if (isSmartFavorites) "Yêu thích" else "Playlist",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f)
        )
        if (onRename != null) {
          IconButton(onClick = onRename) {
            Icon(Icons.Rounded.Edit, contentDescription = "Đổi tên Playlist")
          }
        }
        if (onDelete != null) {
          IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Xóa Playlist")
          }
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
            if (isSmartFavorites) {
              Box(
                modifier = Modifier
                  .size(84.dp)
                  .clip(RoundedCornerShape(16.dp))
                  .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
              ) {
                Icon(
                  imageVector = Icons.Rounded.Favorite,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.tertiary,
                  modifier = Modifier.size(40.dp)
                )
              }
            } else {
              TrackArtworkBox(
                artworkUrl = coverUrl,
                modifier = Modifier.size(84.dp),
                cornerRadiusDp = 16
              )
            }
            Spacer(Modifier.width(14.dp))
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { onPlayTracks(tracks, 0) },
              enabled = tracks.isNotEmpty(),
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Phát tất cả")
            }
            FilledTonalButton(
              onClick = { onPlayTracks(tracks.shuffled(), 0) },
              enabled = tracks.isNotEmpty(),
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Ngẫu nhiên")
            }
          }

          if (hasCloudTracks) {
            OutlinedButton(
              onClick = onDownloadAll,
              enabled = hasDownloadableTracks,
              modifier = Modifier.fillMaxWidth()
            ) {
              Icon(
                imageVector = if (hasDownloadableTracks) Icons.Rounded.Download else Icons.Rounded.OfflinePin,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
              )
              Spacer(Modifier.width(6.dp))
              Text(if (hasDownloadableTracks) "Tải Offline cả Playlist" else "Đã tải Offline cả Playlist")
            }
          }
        }
      }
    }

    if (tracks.isEmpty()) {
      item {
        Text(
          text = if (isSmartFavorites) {
            "Chưa có bài hát yêu thích nào. Chạm biểu tượng trái tim trên bài hát để thêm vào đây."
          } else {
            "Playlist đang trống. Bấm ⋮ ở bất kỳ bài hát nào trong Thư viện rồi chọn \"Thêm vào Playlist\"."
          },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 12.dp)
        )
      }
    } else {
      itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
        val isPlaying = track.id == activeTrackId
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .clickable { onPlayTracks(tracks, index) },
          colors = CardDefaults.cardColors(
            containerColor = if (isPlaying) {
              MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
              MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            }
          )
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            TrackArtworkBox(
              artworkUrl = track.artworkUrl,
              modifier = Modifier.size(44.dp),
              cornerRadiusDp = 10
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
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
            if (onMoveTrack != null) {
              IconButton(
                onClick = { onMoveTrack(index, index - 1) },
                enabled = index > 0,
                modifier = Modifier.size(32.dp)
              ) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Đưa lên", modifier = Modifier.size(18.dp))
              }
              IconButton(
                onClick = { onMoveTrack(index, index + 1) },
                enabled = index < tracks.lastIndex,
                modifier = Modifier.size(32.dp)
              ) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Đưa xuống", modifier = Modifier.size(18.dp))
              }
            }
            IconButton(
              onClick = { onRemoveTrack(track) },
              modifier = Modifier.size(32.dp)
            ) {
              Icon(
                imageVector = Icons.Rounded.RemoveCircleOutline,
                contentDescription = if (isSmartFavorites) "Bỏ yêu thích" else "Xóa khỏi Playlist",
                modifier = Modifier.size(18.dp)
              )
            }
          }
        }
      }
    }
  }
}

@Composable
fun PlaylistEditorDialog(
  dialogTitle: String,
  initialName: String = "",
  initialDescription: String = "",
  confirmLabel: String = "Lưu",
  onDismiss: () -> Unit,
  onConfirm: (name: String, description: String) -> Unit
) {
  var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
  var description by rememberSaveable(initialDescription) { mutableStateOf(initialDescription) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(dialogTitle) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Tên Playlist") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Mô tả ngắn (tùy chọn)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name, description) },
        enabled = name.isNotBlank()
      ) {
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Hủy") }
    }
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistBottomSheet(
  trackTitle: String,
  playlists: List<PlaylistSummary>,
  onCreateNewAndAdd: (playlistName: String) -> Unit,
  onSelectPlaylist: (PlaylistSummary) -> Unit,
  onDismiss: () -> Unit
) {
  var newPlaylistName by rememberSaveable { mutableStateOf("") }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Text(
        text = "Thêm vào Playlist",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
      )
      Text(
        text = trackTitle,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedTextField(
          value = newPlaylistName,
          onValueChange = { newPlaylistName = it },
          label = { Text("Tạo Playlist mới & thêm luôn") },
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
        Button(
          onClick = {
            if (newPlaylistName.isNotBlank()) {
              onCreateNewAndAdd(newPlaylistName.trim())
            }
          },
          enabled = newPlaylistName.isNotBlank()
        ) {
          Text("Tạo")
        }
      }

      HorizontalDivider()

      if (playlists.isEmpty()) {
        Text(
          text = "Chưa có Playlist nào. Hãy nhập tên ở trên để tạo nhanh.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          items(playlists, key = { it.playlist.id }) { summary ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onSelectPlaylist(summary) }
                .padding(horizontal = 10.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
              )
              Spacer(Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = summary.playlist.name,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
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
      Spacer(Modifier.height(4.dp))
    }
  }
}
