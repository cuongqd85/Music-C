package com.cloudpulse.music.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.AlbumDuplicateFinder
import com.cloudpulse.music.domain.model.AlbumGroup
import com.cloudpulse.music.domain.model.AlbumSortOption
import com.cloudpulse.music.domain.model.AlbumSorter
import com.cloudpulse.music.domain.model.ArtistGroup
import com.cloudpulse.music.domain.model.ArtistGrouper
import com.cloudpulse.music.download.AlbumDownloadSummary
import com.cloudpulse.music.ui.player.TrackArtworkBox
import kotlinx.coroutines.launch

@Composable
fun AlbumCollectionView(
  albums: List<AlbumGroup>,
  sortOption: AlbumSortOption,
  onSortOptionChange: (AlbumSortOption) -> Unit,
  isGridView: Boolean,
  onToggleGridView: () -> Unit,
  onSelectAlbum: (AlbumGroup) -> Unit,
  onPlayAlbum: (AlbumGroup) -> Unit,
  onRenameAlbum: (AlbumGroup) -> Unit,
  onDownloadAlbum: (AlbumGroup) -> Unit,
  onCancelDownloadAlbum: (AlbumGroup) -> Unit = {},
  onRemoveOfflineAlbum: (AlbumGroup) -> Unit = {},
  onDeleteAlbum: (AlbumGroup) -> Unit,
  onDeleteAlbumsBatch: (List<AlbumGroup>) -> Unit = {},
  onCleanupAlbumDuplicates: (AlbumGroup) -> Unit = {},
  onCleanupAllAlbumDuplicates: () -> Unit = {},
  hideDuplicateBanner: Boolean = false,
  onDismissDuplicateBanner: (() -> Unit)? = null
) {
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()
  var isSelectionMode by remember { mutableStateOf(false) }
  var selectedAlbumKeys by remember { mutableStateOf(emptySet<String>()) }
  var dismissedDuplicateBannerSession by remember { mutableStateOf(false) }
  val libraryDuplicates = remember(albums) {
    AlbumDuplicateFinder.findDuplicatesAcrossAlbums(albums)
  }
  val duplicateCountByAlbumKey = remember(libraryDuplicates) {
    libraryDuplicates.albumReports.associate { it.albumKey to it.duplicateTrackCount }
  }
  val toggleAlbumSelection: (AlbumGroup) -> Unit = { album ->
    selectedAlbumKeys = if (album.key in selectedAlbumKeys) {
      selectedAlbumKeys - album.key
    } else {
      selectedAlbumKeys + album.key
    }
  }

  val isAlphabetSort = sortOption == AlbumSortOption.NAME_ASC || sortOption == AlbumSortOption.NAME_DESC
  val sortedAlbums = remember(albums, sortOption) { AlbumSorter.sort(albums, sortOption) }
  val alphabetSections = remember(albums, sortOption) {
    if (isAlphabetSort) {
      AlbumSorter.groupIntoAlphabetSections(albums, descending = sortOption == AlbumSortOption.NAME_DESC)
    } else {
      emptyList()
    }
  }

  // Compute exact LazyColumn item index for each section letter so A–Z jump lands accurately
  val letterToItemIndex = remember(alphabetSections, isGridView) {
    val map = LinkedHashMap<String, Int>()
    var cursor = 0
    for (section in alphabetSections) {
      map[section.letter] = cursor
      cursor += 1 // Section header item
      cursor += if (isGridView) {
        (section.items.size + 1) / 2
      } else {
        section.items.size
      }
    }
    map
  }

  Column(modifier = Modifier.fillMaxSize()) {
    // Sort chips + Grid/List toggle bar
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(
        modifier = Modifier
          .weight(1f)
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        AlbumSortOption.entries.forEach { option ->
          FilterChip(
            selected = sortOption == option,
            onClick = { onSortOptionChange(option) },
            label = { Text(option.label, style = MaterialTheme.typography.labelMedium) }
          )
        }
      }
      IconButton(
        onClick = {
          isSelectionMode = !isSelectionMode
          if (!isSelectionMode) selectedAlbumKeys = emptySet()
        }
      ) {
        Icon(
          imageVector = Icons.Rounded.CheckBox,
          contentDescription = if (isSelectionMode) "Thoát chọn nhiều" else "Chọn nhiều Album để xóa",
          tint = if (isSelectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
      IconButton(onClick = onToggleGridView) {
        Icon(
          imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
          contentDescription = if (isGridView) "Chuyển sang danh sách" else "Chuyển sang lưới ảnh"
        )
      }
    }

    if (!hideDuplicateBanner && !dismissedDuplicateBannerSession && libraryDuplicates.hasDuplicates && !isSelectionMode) {
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 4.dp)
          .clickable(onClick = onCleanupAllAlbumDuplicates),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.HighQuality,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp)
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Phát hiện ${libraryDuplicates.totalDuplicateTrackCount} bài trùng trong ${libraryDuplicates.affectedAlbumCount} Album",
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = "Xóa hàng loạt • tự giữ lại bản chất lượng cao hơn",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
          FilledTonalButton(
            onClick = onCleanupAllAlbumDuplicates,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
          ) {
            Text("Lọc trùng", style = MaterialTheme.typography.labelMedium)
          }
          IconButton(
            onClick = {
              dismissedDuplicateBannerSession = true
              onDismissDuplicateBanner?.invoke()
            },
            modifier = Modifier.size(28.dp)
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = "Ẩn thanh gợi ý lọc trùng",
              modifier = Modifier.size(16.dp),
              tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
            )
          }
        }
      }
    }

    if (isSelectionMode) {
      val selectedList = remember(albums, selectedAlbumKeys) {
        albums.filter { it.key in selectedAlbumKeys }
      }
      val tinyAlbumsCount = remember(albums) { albums.count { it.trackCount <= 2 } }
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          modifier = Modifier
            .weight(1f)
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          FilterChip(
            selected = false,
            onClick = {
              selectedAlbumKeys = albums.filter { it.trackCount <= 2 }.map { it.key }.toSet()
            },
            label = { Text("Album ≤ 2 bài ($tinyAlbumsCount)", style = MaterialTheme.typography.labelMedium) }
          )
          FilterChip(
            selected = false,
            onClick = { selectedAlbumKeys = emptySet() },
            label = { Text("Bỏ chọn", style = MaterialTheme.typography.labelMedium) }
          )
        }
        Button(
          onClick = {
            if (selectedList.isNotEmpty()) {
              onDeleteAlbumsBatch(selectedList)
              selectedAlbumKeys = emptySet()
              isSelectionMode = false
            }
          },
          enabled = selectedList.isNotEmpty(),
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
          ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
          Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Xóa (${selectedList.size})", style = MaterialTheme.typography.labelMedium)
        }
      }
    }

    Box(modifier = Modifier.fillMaxSize()) {
      val rightPadding = if (isAlphabetSort && alphabetSections.size > 1) 34.dp else 16.dp
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = rightPadding, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        if (isAlphabetSort) {
          alphabetSections.forEach { section ->
            item(key = "album_header_${section.letter}") {
              AlphabetSectionHeader(letter = section.letter, count = section.items.size)
            }
            if (isGridView) {
              val rows = section.items.chunked(2)
              itemsIndexed(rows, key = { idx, row -> "grid_${section.letter}_${idx}_${row.first().key}" }) { _, pair ->
                AlbumGridRow(
                  pair = pair,
                  isSelectionMode = isSelectionMode,
                  selectedAlbumKeys = selectedAlbumKeys,
                  duplicateCountByAlbumKey = duplicateCountByAlbumKey,
                  onToggleSelectAlbum = toggleAlbumSelection,
                  onSelectAlbum = onSelectAlbum,
                  onPlayAlbum = onPlayAlbum,
                  onRenameAlbum = onRenameAlbum,
                  onDownloadAlbum = onDownloadAlbum,
                  onCancelDownloadAlbum = onCancelDownloadAlbum,
                  onRemoveOfflineAlbum = onRemoveOfflineAlbum,
                  onCleanupDuplicates = onCleanupAlbumDuplicates,
                  onDeleteAlbum = onDeleteAlbum
                )
              }
            } else {
              items(section.items, key = { "list_${it.key}" }) { album ->
                AlbumListCard(
                  album = album,
                  isSelectionMode = isSelectionMode,
                  isSelected = album.key in selectedAlbumKeys,
                  duplicateCount = duplicateCountByAlbumKey[album.key] ?: 0,
                  onClick = { if (isSelectionMode) toggleAlbumSelection(album) else onSelectAlbum(album) },
                  onPlayAlbum = { onPlayAlbum(album) },
                  onRename = { onRenameAlbum(album) },
                  onDownload = { onDownloadAlbum(album) },
                  onCancelDownload = { onCancelDownloadAlbum(album) },
                  onRemoveOffline = { onRemoveOfflineAlbum(album) },
                  onCleanupDuplicates = { onCleanupAlbumDuplicates(album) },
                  onDelete = { onDeleteAlbum(album) }
                )
              }
            }
          }
        } else {
          if (isGridView) {
            val rows = sortedAlbums.chunked(2)
            itemsIndexed(rows, key = { idx, row -> "flat_grid_${idx}_${row.first().key}" }) { _, pair ->
              AlbumGridRow(
                pair = pair,
                isSelectionMode = isSelectionMode,
                selectedAlbumKeys = selectedAlbumKeys,
                duplicateCountByAlbumKey = duplicateCountByAlbumKey,
                onToggleSelectAlbum = toggleAlbumSelection,
                onSelectAlbum = onSelectAlbum,
                onPlayAlbum = onPlayAlbum,
                onRenameAlbum = onRenameAlbum,
                onDownloadAlbum = onDownloadAlbum,
                onCancelDownloadAlbum = onCancelDownloadAlbum,
                onRemoveOfflineAlbum = onRemoveOfflineAlbum,
                onCleanupDuplicates = onCleanupAlbumDuplicates,
                onDeleteAlbum = onDeleteAlbum
              )
            }
          } else {
            items(sortedAlbums, key = { "flat_list_${it.key}" }) { album ->
              AlbumListCard(
                album = album,
                isSelectionMode = isSelectionMode,
                isSelected = album.key in selectedAlbumKeys,
                duplicateCount = duplicateCountByAlbumKey[album.key] ?: 0,
                onClick = { if (isSelectionMode) toggleAlbumSelection(album) else onSelectAlbum(album) },
                onPlayAlbum = { onPlayAlbum(album) },
                onRename = { onRenameAlbum(album) },
                onDownload = { onDownloadAlbum(album) },
                onCancelDownload = { onCancelDownloadAlbum(album) },
                onRemoveOffline = { onRemoveOfflineAlbum(album) },
                onCleanupDuplicates = { onCleanupAlbumDuplicates(album) },
                onDelete = { onDeleteAlbum(album) }
              )
            }
          }
        }
      }

      if (isAlphabetSort && alphabetSections.size > 1) {
        AlphabetQuickJumpRail(
          letters = alphabetSections.map { it.letter },
          onSelectLetter = { letter ->
            letterToItemIndex[letter]?.let { targetIdx ->
              scope.launch { listState.animateScrollToItem(targetIdx) }
            }
          },
          modifier = Modifier
            .align(Alignment.CenterEnd)
            .padding(end = 4.dp)
        )
      }
    }
  }
}

@Composable
private fun AlbumGridRow(
  pair: List<AlbumGroup>,
  isSelectionMode: Boolean = false,
  selectedAlbumKeys: Set<String> = emptySet(),
  duplicateCountByAlbumKey: Map<String, Int> = emptyMap(),
  onToggleSelectAlbum: (AlbumGroup) -> Unit = {},
  onSelectAlbum: (AlbumGroup) -> Unit,
  onPlayAlbum: (AlbumGroup) -> Unit,
  onRenameAlbum: (AlbumGroup) -> Unit,
  onDownloadAlbum: (AlbumGroup) -> Unit,
  onCancelDownloadAlbum: (AlbumGroup) -> Unit,
  onRemoveOfflineAlbum: (AlbumGroup) -> Unit,
  onCleanupDuplicates: (AlbumGroup) -> Unit,
  onDeleteAlbum: (AlbumGroup) -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    pair.forEach { album ->
      AlbumGridCard(
        album = album,
        isSelectionMode = isSelectionMode,
        isSelected = album.key in selectedAlbumKeys,
        duplicateCount = duplicateCountByAlbumKey[album.key] ?: 0,
        onClick = { if (isSelectionMode) onToggleSelectAlbum(album) else onSelectAlbum(album) },
        onPlayAlbum = { onPlayAlbum(album) },
        onRename = { onRenameAlbum(album) },
        onDownload = { onDownloadAlbum(album) },
        onCancelDownload = { onCancelDownloadAlbum(album) },
        onRemoveOffline = { onRemoveOfflineAlbum(album) },
        onCleanupDuplicates = { onCleanupDuplicates(album) },
        onDelete = { onDeleteAlbum(album) },
        modifier = Modifier.weight(1f)
      )
    }
    if (pair.size == 1) {
      Spacer(modifier = Modifier.weight(1f))
    }
  }
}

@Composable
private fun AlbumGridCard(
  album: AlbumGroup,
  isSelectionMode: Boolean = false,
  isSelected: Boolean = false,
  duplicateCount: Int = 0,
  onClick: () -> Unit,
  onPlayAlbum: () -> Unit,
  onRename: () -> Unit,
  onDownload: () -> Unit,
  onCancelDownload: () -> Unit,
  onRemoveOffline: () -> Unit,
  onCleanupDuplicates: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Card(
    modifier = modifier.clickable(onClick = onClick),
    colors = CardDefaults.cardColors(
      containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
      } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
      }
    )
  ) {
    Column(modifier = Modifier.padding(10.dp)) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(1f)
      ) {
        TrackArtworkBox(
          artworkUrl = album.artworkUrl,
          modifier = Modifier.fillMaxSize(),
          cornerRadiusDp = 14
        )
        if (isSelectionMode) {
          Checkbox(
            checked = isSelected,
            onCheckedChange = { onClick() },
            modifier = Modifier
              .align(Alignment.TopStart)
              .padding(4.dp)
          )
        }
        FilledIconButton(
          onClick = onPlayAlbum,
          modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(8.dp)
            .size(36.dp),
          shape = CircleShape,
          colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
            contentColor = MaterialTheme.colorScheme.onPrimary
          )
        ) {
          Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = "Phát Album",
            modifier = Modifier.size(20.dp)
          )
        }
      }

      Spacer(Modifier.height(8.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = album.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "${album.trackCount} bài • ${album.subtitle}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
        Box {
          IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.size(28.dp)
          ) {
            Icon(
              imageVector = Icons.Rounded.MoreVert,
              contentDescription = "Tùy chọn Album",
              modifier = Modifier.size(18.dp)
            )
          }
          AlbumOptionsMenu(
            album = album,
            duplicateCount = duplicateCount,
            expanded = menuExpanded,
            onDismiss = { menuExpanded = false },
            onRename = onRename,
            onDownload = onDownload,
            onCancelDownload = onCancelDownload,
            onRemoveOffline = onRemoveOffline,
            onCleanupDuplicates = onCleanupDuplicates,
            onDelete = onDelete
          )
        }
      }
    }
  }
}

@Composable
private fun AlbumListCard(
  album: AlbumGroup,
  isSelectionMode: Boolean = false,
  isSelected: Boolean = false,
  duplicateCount: Int = 0,
  onClick: () -> Unit,
  onPlayAlbum: () -> Unit,
  onRename: () -> Unit,
  onDownload: () -> Unit,
  onCancelDownload: () -> Unit,
  onRemoveOffline: () -> Unit,
  onCleanupDuplicates: () -> Unit,
  onDelete: () -> Unit
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    colors = CardDefaults.cardColors(
      containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
      } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
      }
    )
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      if (isSelectionMode) {
        Checkbox(
          checked = isSelected,
          onCheckedChange = { onClick() }
        )
        Spacer(Modifier.width(4.dp))
      }
      TrackArtworkBox(
        artworkUrl = album.artworkUrl,
        modifier = Modifier.size(56.dp),
        cornerRadiusDp = 12
      )
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = album.name,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = "${album.trackCount} bài hát • ${album.subtitle}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
      IconButton(onClick = onPlayAlbum) {
        Icon(
          imageVector = Icons.Rounded.PlayArrow,
          contentDescription = "Phát Album",
          tint = MaterialTheme.colorScheme.primary
        )
      }
      Box {
        IconButton(onClick = { menuExpanded = true }) {
          Icon(Icons.Rounded.MoreVert, contentDescription = "Tùy chọn Album")
        }
        AlbumOptionsMenu(
          album = album,
          duplicateCount = duplicateCount,
          expanded = menuExpanded,
          onDismiss = { menuExpanded = false },
          onRename = onRename,
          onDownload = onDownload,
          onCancelDownload = onCancelDownload,
          onRemoveOffline = onRemoveOffline,
          onCleanupDuplicates = onCleanupDuplicates,
          onDelete = onDelete
        )
      }
    }
  }
}

@Composable
private fun AlbumOptionsMenu(
  album: AlbumGroup,
  duplicateCount: Int = 0,
  expanded: Boolean,
  onDismiss: () -> Unit,
  onRename: () -> Unit,
  onDownload: () -> Unit,
  onCancelDownload: () -> Unit,
  onRemoveOffline: () -> Unit,
  onCleanupDuplicates: () -> Unit = {},
  onDelete: () -> Unit
) {
  val dl = remember(album.tracks) { AlbumDownloadSummary.fromTracks(album.tracks) }
  DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
    DropdownMenuItem(
      text = { Text("Đổi tên Album") },
      leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
      onClick = {
        onDismiss()
        onRename()
      }
    )
    if (duplicateCount > 0) {
      DropdownMenuItem(
        text = { Text("Lọc bài trùng ($duplicateCount bài)") },
        leadingIcon = { Icon(Icons.Rounded.FilterNone, contentDescription = null) },
        onClick = {
          onDismiss()
          onCleanupDuplicates()
        }
      )
    }
    if (dl.hasCloudTracks) {
      if (dl.isDownloading) {
        DropdownMenuItem(
          text = { Text("Dừng tải Offline (${dl.downloadedCount}/${dl.cloudTrackCount})") },
          leadingIcon = { Icon(Icons.Rounded.StopCircle, contentDescription = null) },
          onClick = {
            onDismiss()
            onCancelDownload()
          }
        )
      } else if (!dl.isFullyDownloaded) {
        DropdownMenuItem(
          text = {
            Text(if (dl.hasDownloadedFiles) "Tải tiếp Offline (${dl.remainingCount} bài)" else "Tải Offline cả Album")
          },
          leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
          onClick = {
            onDismiss()
            onDownload()
          }
        )
      }
      if (dl.hasDownloadedFiles) {
        DropdownMenuItem(
          text = { Text("Xóa file đã tải (${dl.downloadedCount} bài)") },
          leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
          onClick = {
            onDismiss()
            onRemoveOffline()
          }
        )
      }
    }
    DropdownMenuItem(
      text = { Text("Xóa Album") },
      leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
      onClick = {
        onDismiss()
        onDelete()
      }
    )
  }
}

@Composable
fun ArtistCollectionView(
  artists: List<ArtistGroup>,
  onSelectArtist: (ArtistGroup) -> Unit,
  onPlayArtist: (ArtistGroup) -> Unit
) {
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()
  val sections = remember(artists) { ArtistGrouper.groupIntoAlphabetSections(artists) }

  val letterToIndex = remember(sections) {
    val map = LinkedHashMap<String, Int>()
    var cursor = 0
    for (section in sections) {
      map[section.letter] = cursor
      cursor += 1 + section.items.size
    }
    map
  }

  Box(modifier = Modifier.fillMaxSize()) {
    val rightPadding = if (sections.size > 1) 34.dp else 16.dp
    LazyColumn(
      state = listState,
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 16.dp, end = rightPadding, top = 6.dp, bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      sections.forEach { section ->
        item(key = "artist_header_${section.letter}") {
          AlphabetSectionHeader(letter = section.letter, count = section.items.size)
        }
        items(section.items, key = { "artist_${it.key}" }) { artist ->
          Card(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { onSelectArtist(artist) },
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
              ArtistAvatar(artworkUrl = artist.artworkUrl, sizeDp = 50)
              Spacer(Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = artist.name,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = "${artist.albumCount} Album • ${artist.trackCount} bài hát",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              IconButton(onClick = { onPlayArtist(artist) }) {
                Icon(
                  imageVector = Icons.Rounded.PlayArrow,
                  contentDescription = "Phát nhạc của ${artist.name}",
                  tint = MaterialTheme.colorScheme.primary
                )
              }
            }
          }
        }
      }
    }

    if (sections.size > 1) {
      AlphabetQuickJumpRail(
        letters = sections.map { it.letter },
        onSelectLetter = { letter ->
          letterToIndex[letter]?.let { idx ->
            scope.launch { listState.animateScrollToItem(idx) }
          }
        },
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .padding(end = 4.dp)
      )
    }
  }
}

@Composable
fun ArtistDetailContent(
  innerPadding: PaddingValues,
  artist: ArtistGroup,
  onBack: () -> Unit,
  onSelectAlbum: (AlbumGroup) -> Unit,
  onPlayTracks: (List<TrackEntity>, Int) -> Unit,
  trackRowContent: @Composable (track: TrackEntity, index: Int) -> Unit
) {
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
          Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại danh sách Ca sĩ")
        }
        Text(
          text = "Ca sĩ",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
            ArtistAvatar(artworkUrl = artist.artworkUrl, sizeDp = 80)
            Spacer(Modifier.width(14.dp))
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Text(
                text = artist.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = "${artist.albumCount} Album • ${artist.trackCount} bài hát",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { onPlayTracks(artist.tracks, 0) },
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Phát tất cả")
            }
            FilledTonalButton(
              onClick = { onPlayTracks(artist.tracks.shuffled(), 0) },
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Ngẫu nhiên")
            }
          }
        }
      }
    }

    if (artist.albums.isNotEmpty()) {
      item {
        Text(
          text = "Album (${artist.albumCount})",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold
        )
      }
      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          items(artist.albums, key = { it.key }) { album ->
            Card(
              modifier = Modifier
                .width(136.dp)
                .clickable { onSelectAlbum(album) },
              colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
              )
            ) {
              Column(modifier = Modifier.padding(8.dp)) {
                TrackArtworkBox(
                  artworkUrl = album.artworkUrl,
                  modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                  cornerRadiusDp = 10
                )
                Spacer(Modifier.height(6.dp))
                Text(
                  text = album.name,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = "${album.trackCount} bài",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }
        }
      }
    }

    item {
      Text(
        text = "Bài hát (${artist.trackCount})",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
      )
    }

    itemsIndexed(artist.tracks, key = { _, t -> t.id }) { index, track ->
      trackRowContent(track, index)
    }
  }
}

@Composable
private fun ArtistAvatar(artworkUrl: String?, sizeDp: Int) {
  Box(
    modifier = Modifier
      .size(sizeDp.dp)
      .clip(CircleShape)
      .background(MaterialTheme.colorScheme.primaryContainer),
    contentAlignment = Alignment.Center
  ) {
    Icon(
      imageVector = Icons.Rounded.Person,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onPrimaryContainer,
      modifier = Modifier.size((sizeDp * 0.55f).dp)
    )
    if (!artworkUrl.isNullOrBlank()) {
      AsyncImage(
        model = artworkUrl,
        contentDescription = "Ảnh nghệ sĩ",
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize()
      )
    }
  }
}

@Composable
private fun AlphabetSectionHeader(letter: String, count: Int) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 4.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    Surface(
      shape = RoundedCornerShape(8.dp),
      color = MaterialTheme.colorScheme.primaryContainer
    ) {
      Text(
        text = letter,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
      )
    }
    Text(
      text = "$count mục",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
  }
}

@Composable
private fun AlphabetQuickJumpRail(
  letters: List<String>,
  onSelectLetter: (String) -> Unit,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier.fillMaxHeight(0.82f),
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
    tonalElevation = 2.dp
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceEvenly
    ) {
      letters.forEach { letter ->
        Text(
          text = letter,
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier
            .clip(CircleShape)
            .clickable { onSelectLetter(letter) }
            .padding(horizontal = 5.dp, vertical = 1.dp)
        )
      }
    }
  }
}
