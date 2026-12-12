package com.cloudpulse.music.ui.cloud

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.cloud.CloudItem
import com.cloudpulse.music.cloud.FolderAlbumPlanner
import com.cloudpulse.music.cloud.GoogleDriveProvider
import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.repository.LibraryRepository
import kotlinx.coroutines.launch

private data class FolderBreadcrumb(
  val id: String,
  val name: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleDriveBrowserScreen(
  account: CloudAccountEntity,
  googleDriveProvider: GoogleDriveProvider,
  libraryRepository: LibraryRepository,
  onPlayTracks: (List<TrackEntity>, Int) -> Unit,
  onFolderSaved: (firstAlbumName: String, albumCount: Int, trackCount: Int) -> Unit,
  onShowMessage: (String) -> Unit,
  onClose: () -> Unit
) {
  val scope = rememberCoroutineScope()
  val stack = remember(account.id) {
    mutableStateListOf(FolderBreadcrumb(id = "root", name = "Google Drive"))
  }

  var items by remember { mutableStateOf<List<CloudItem>>(emptyList()) }
  var nextPageToken by remember { mutableStateOf<String?>(null) }
  var isLoading by remember { mutableStateOf(true) }
  var isLoadingMore by remember { mutableStateOf(false) }
  var isSavingFolder by remember { mutableStateOf(false) }
  var showSaveAlbumDialog by remember { mutableStateOf(false) }
  var albumNameInput by remember { mutableStateOf("") }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  val currentFolder = stack.last()
  val breadcrumbPath = stack.joinToString(" / ") { it.name }

  fun loadFolder(folderId: String, append: Boolean = false, token: String? = null) {
    scope.launch {
      if (append) {
        isLoadingMore = true
      } else {
        isLoading = true
        errorMessage = null
      }
      googleDriveProvider.listFolder(account.id, folderId, token)
        .onSuccess { page ->
          items = if (append) items + page.items else page.items
          nextPageToken = page.nextPageToken
        }
        .onFailure { err ->
          errorMessage = err.localizedMessage ?: "Không thể tải thư mục Google Drive"
        }
      isLoading = false
      isLoadingMore = false
    }
  }

  LaunchedEffect(currentFolder.id) {
    loadFolder(currentFolder.id, append = false, token = null)
  }

  fun navigateUp() {
    if (stack.size > 1) {
      stack.removeAt(stack.lastIndex)
    } else {
      onClose()
    }
  }

  BackHandler { navigateUp() }

  Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Column {
              Text(
                text = currentFolder.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = account.accountEmail ?: account.accountLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          },
          navigationIcon = {
            IconButton(onClick = ::navigateUp) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
            }
          },
          actions = {
            IconButton(
              onClick = { loadFolder(currentFolder.id, append = false, token = null) },
              enabled = !isLoading
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = "Làm mới")
            }
          }
        )
      }
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
      ) {
        // Breadcrumb & Save Folder action header
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
          )
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Text(
              text = breadcrumbPath,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis
            )
            Button(
              onClick = {
                albumNameInput = currentFolder.name
                showSaveAlbumDialog = true
              },
              enabled = !isSavingFolder && !isLoading,
              modifier = Modifier.fillMaxWidth()
            ) {
              if (isSavingFolder) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Đang quét & lưu Album...")
              } else {
                Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Lưu thư mục này thành Album")
              }
            }
          }
        }

        when {
          isLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
              ) {
                CircularProgressIndicator()
                Text(
                  text = "Đang tải danh sách từ Google Drive...",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }

          errorMessage != null -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
              ) {
                Text(
                  text = errorMessage.orEmpty(),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.error
                )
                FilledTonalButton(onClick = { loadFolder(currentFolder.id) }) {
                  Text("Thử lại")
                }
              }
            }
          }

          items.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              Text(
                text = "Thư mục trống hoặc không có file nhạc hỗ trợ.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
              )
            }
          }

          else -> {
            val audioItems = remember(items) { items.filterNot { it.isFolder } }

            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              items(items, key = { it.remoteId }) { item ->
                DriveItemRow(
                  item = item,
                  onClick = {
                    if (item.isFolder) {
                      stack.add(FolderBreadcrumb(id = item.remoteId, name = item.name))
                    } else {
                      val previewTracks = audioItems.map { audio ->
                        libraryRepository.buildCloudTrackEntity(
                          account = account,
                          item = audio,
                          folderName = currentFolder.name
                        )
                      }
                      val startIdx = audioItems.indexOfFirst { it.remoteId == item.remoteId }.coerceAtLeast(0)
                      onPlayTracks(previewTracks, startIdx)
                    }
                  }
                )
              }

              if (!nextPageToken.isNullOrBlank()) {
                item {
                  OutlinedButton(
                    onClick = { loadFolder(currentFolder.id, append = true, token = nextPageToken) },
                    enabled = !isLoadingMore,
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(vertical = 8.dp)
                  ) {
                    if (isLoadingMore) {
                      CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                      Spacer(Modifier.width(8.dp))
                      Text("Đang tải thêm...")
                    } else {
                      Text("Tải thêm mục")
                    }
                  }
                }
              }

              item { Spacer(Modifier.height(16.dp)) }
            }
          }
        }
      }
    }

    if (showSaveAlbumDialog) {
      AlertDialog(
        onDismissRequest = { if (!isSavingFolder) showSaveAlbumDialog = false },
        title = { Text("Lưu thư mục thành Album") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = "Mỗi thư mục chứa nhạc sẽ được tạo thành 1 Album riêng (nếu có nhiều thư mục con sẽ tự tách thành nhiều Album).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              OutlinedTextField(
                value = albumNameInput,
                onValueChange = { albumNameInput = it },
                label = { Text("Tên Album (khi chỉ có 1 thư mục)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
              )
            }
          },
          confirmButton = {
            Button(
              onClick = {
                val customName = albumNameInput.trim()
                showSaveAlbumDialog = false
                scope.launch {
                  isSavingFolder = true
                  googleDriveProvider.listFolderAlbumsRecursive(
                    accountId = account.id,
                    rootFolderId = currentFolder.id,
                    rootFolderName = currentFolder.name,
                    rootPath = breadcrumbPath
                  )
                    .onSuccess { scannedAlbums ->
                      if (scannedAlbums.isEmpty()) {
                        onShowMessage("Thư mục này chưa có file âm thanh nào (mp3/flac/m4a/ogg/wav/opus/aac).")
                      } else {
                        val resolved = FolderAlbumPlanner.resolveDisplayNames(scannedAlbums, customName)
                        libraryRepository.saveCloudFolderAlbums(
                          account = account,
                          folderAlbums = resolved,
                          cueDownloader = { cueItem ->
                            googleDriveProvider.downloadSmallFileBytes(cueItem.remoteId, accountId = account.id)
                          }
                        ).onSuccess { savedTracks ->
                          onFolderSaved(resolved.first().folderName, resolved.size, savedTracks.size)
                        }.onFailure { err ->
                          onShowMessage("Lỗi lưu Album: ${err.localizedMessage}")
                        }
                      }
                    }
                    .onFailure { err ->
                      onShowMessage("Không thể quét thư mục: ${err.localizedMessage}")
                    }
                  isSavingFolder = false
                }
              }
            ) {
              Text("Lưu Album")
            }
        },
        dismissButton = {
          TextButton(onClick = { showSaveAlbumDialog = false }) { Text("Hủy") }
        }
      )
    }
  }
}

@Composable
private fun DriveItemRow(
  item: CloudItem,
  onClick: () -> Unit
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    )
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Icon(
        imageVector = if (item.isFolder) Icons.Rounded.Folder else Icons.Rounded.AudioFile,
        contentDescription = null,
        tint = if (item.isFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
        modifier = Modifier.size(28.dp)
      )
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = item.name,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        val subtitle = if (item.isFolder) {
          "Thư mục"
        } else {
          val ext = item.name.substringAfterLast('.', "").uppercase().ifBlank { "AUDIO" }
          val sizeText = formatFileSize(item.sizeBytes)
          if (sizeText.isNotEmpty()) "$ext • $sizeText" else ext
        }
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
      Icon(
        imageVector = if (item.isFolder) Icons.Rounded.ChevronRight else Icons.Rounded.PlayArrow,
        contentDescription = if (item.isFolder) "Mở thư mục" else "Phát thử",
        tint = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}

private fun formatFileSize(bytes: Long): String {
  if (bytes <= 0L) return ""
  val kb = bytes / 1024.0
  val mb = kb / 1024.0
  return when {
    mb >= 1.0 -> "%.1f MB".format(mb)
    kb >= 1.0 -> "%.0f KB".format(kb)
    else -> "$bytes B"
  }
}
