package com.cloudpulse.music.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.AlbumDuplicateFinder
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.DuplicateTrackGroup
import com.cloudpulse.music.domain.model.LibraryDuplicateSummary

/**
 * Interactive batch duplicate-track review & cleanup dialog.
 * Automatically recommends keeping the highest audio quality track in each duplicate group
 * while letting the user override individual selections before confirming deletion.
 */
@Composable
fun AlbumDuplicateCleanupDialog(
  summary: LibraryDuplicateSummary,
  singleAlbumTitle: String? = null,
  onDismiss: () -> Unit,
  onConfirmDelete: (Set<String>) -> Unit
) {
  var selectedDeleteIds by remember(summary) {
    mutableStateOf(summary.recommendedDeleteIds)
  }

  val allTracksById = remember(summary) {
    summary.albumReports
      .flatMap { it.groups }
      .flatMap { it.tracks }
      .associateBy { it.id }
  }

  val selectedDeleteBytes = remember(selectedDeleteIds, allTracksById) {
    selectedDeleteIds.sumOf { id -> allTracksById[id]?.fileSizeBytes?.coerceAtLeast(0L) ?: 0L }
  }

  val isModifiedFromDefault = selectedDeleteIds != summary.recommendedDeleteIds

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Icon(
          imageVector = Icons.Rounded.HighQuality,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Text(
          text = if (singleAlbumTitle != null) "Lọc bài trùng trong Album" else "Lọc bài trùng hàng loạt",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            val headline = if (singleAlbumTitle != null) {
              "\"$singleAlbumTitle\": ${summary.totalDuplicateTrackCount} bài trùng (${summary.totalGroupCount} nhóm)"
            } else {
              "Tìm thấy ${summary.totalDuplicateTrackCount} bài trùng trong ${summary.affectedAlbumCount} Album"
            }
            Text(
              text = headline,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            val sizeLabel = AudioFormatHelper.formatFileSize(selectedDeleteBytes)
            val subtitle = buildString {
              append("Tự động giữ bản chất lượng cao hơn (Lossless > Bitrate/Dung lượng cao).")
              if (sizeLabel != null) {
                append(" Dự kiến gọn ~$sizeLabel.")
              }
            }
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (isModifiedFromDefault) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
              ) {
                TextButton(
                  onClick = { selectedDeleteIds = summary.recommendedDeleteIds },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                  Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                  )
                  Spacer(Modifier.width(4.dp))
                  Text("Chọn lại tốt nhất", style = MaterialTheme.typography.labelMedium)
                }
              }
            }
          }
        }

        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          summary.albumReports.forEach { report ->
            if (singleAlbumTitle == null) {
              item(key = "dup_album_header_${report.albumKey}") {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween
                ) {
                  Text(
                    text = report.albumName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                  )
                  Spacer(Modifier.width(8.dp))
                  Text(
                    text = "${report.duplicateTrackCount} trùng",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
            }

            items(
              items = report.groups,
              key = { group -> "dup_group_${group.albumKey}_${group.normalizedTitleKey}" }
            ) { group ->
              DuplicateGroupCard(
                group = group,
                selectedDeleteIds = selectedDeleteIds,
                onToggleTrackDelete = { track ->
                  val isCurrentlyMarkedDelete = track.id in selectedDeleteIds
                  selectedDeleteIds = if (isCurrentlyMarkedDelete) {
                    selectedDeleteIds - track.id
                  } else {
                    // Never allow deleting every single copy in a group; keep at least 1 track.
                    val keptCountInGroup = group.tracks.count { it.id !in selectedDeleteIds }
                    if (keptCountInGroup > 1) {
                      selectedDeleteIds + track.id
                    } else {
                      selectedDeleteIds
                    }
                  }
                },
                onSelectOnlyToKeep = { trackToKeep ->
                  val groupIds = group.tracks.map { it.id }.toSet()
                  selectedDeleteIds = (selectedDeleteIds - groupIds) + (groupIds - trackToKeep.id)
                }
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirmDelete(selectedDeleteIds) },
        enabled = selectedDeleteIds.isNotEmpty(),
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.error,
          contentColor = MaterialTheme.colorScheme.onError
        )
      ) {
        Icon(
          imageVector = Icons.Rounded.DeleteOutline,
          contentDescription = null,
          modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text("Xóa (${selectedDeleteIds.size} bài)")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Hủy")
      }
    }
  )
}

@Composable
private fun DuplicateGroupCard(
  group: DuplicateTrackGroup,
  selectedDeleteIds: Set<String>,
  onToggleTrackDelete: (TrackEntity) -> Unit,
  onSelectOnlyToKeep: (TrackEntity) -> Unit
) {
  val keptCountInGroup = group.tracks.count { it.id !in selectedDeleteIds }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    )
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(
          text = group.displayTitle,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(6.dp))
        Text(
          text = "${group.tracks.size} bản",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

      group.tracks.forEach { track ->
        val isMarkedDelete = track.id in selectedDeleteIds
        val isRecommendedKeep = track.id == group.recommendedKeep.id
        val canToggleDelete = isMarkedDelete || keptCountInGroup > 1
        val qualitySpec = remember(track.id, track.mimeType, track.fileSizeBytes, track.bitrateKbps, track.sampleRateHz) {
          AlbumDuplicateFinder.formatQualitySummary(track)
        }
        val extraFlags = remember(track.id, track.downloadState, track.isFavorite) {
          buildList {
            if (track.downloadState == DownloadState.DOWNLOADED.name) add("Offline")
            if (track.isFavorite) add("Yêu thích")
          }.joinToString(" • ")
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clickable {
              if (isMarkedDelete) {
                onSelectOnlyToKeep(track)
              } else {
                onToggleTrackDelete(track)
              }
            }
            .padding(vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Checkbox(
            checked = isMarkedDelete,
            enabled = canToggleDelete,
            onCheckedChange = { onToggleTrackDelete(track) },
            modifier = Modifier.size(32.dp)
          )
          Spacer(Modifier.width(6.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = track.title,
              style = MaterialTheme.typography.bodySmall,
              fontWeight = if (!isMarkedDelete) FontWeight.SemiBold else FontWeight.Normal,
              color = if (isMarkedDelete) {
                MaterialTheme.colorScheme.onSurfaceVariant
              } else {
                MaterialTheme.colorScheme.onSurface
              },
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            val metaLine = if (extraFlags.isNotBlank()) "$qualitySpec • $extraFlags" else qualitySpec
            Text(
              text = metaLine,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
          Spacer(Modifier.width(6.dp))
          if (isMarkedDelete) {
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = MaterialTheme.colorScheme.errorContainer
            ) {
              Text(
                text = "Xóa",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
              )
            }
          } else {
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = MaterialTheme.colorScheme.primaryContainer
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
              ) {
                Icon(
                  imageVector = Icons.Rounded.CheckCircle,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(12.dp)
                )
                Text(
                  text = if (isRecommendedKeep) "Giữ • Tốt nhất" else "Giữ lại",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer
                )
              }
            }
          }
        }
      }
    }
  }
}
