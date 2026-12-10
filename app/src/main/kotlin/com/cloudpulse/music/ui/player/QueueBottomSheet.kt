package com.cloudpulse.music.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import com.cloudpulse.music.playback.PlaybackUiState
import com.cloudpulse.music.playback.QueueManagerHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
  state: PlaybackUiState,
  onDismiss: () -> Unit,
  onSelectIndex: (Int) -> Unit,
  onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
  onRemoveItem: (Int) -> Unit,
  onClearQueue: () -> Unit = {}
) {
  var confirmClear by remember { mutableStateOf(false) }
  val upcoming = QueueManagerHelper.upcomingCount(state.queue.size, state.currentIndex)
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(bottom = 24.dp)
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Hàng đợi phát (${state.queue.size})",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = if (upcoming > 0) "$upcoming bài sắp phát" else "Không còn bài kế tiếp",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        if (state.queue.size > 1) {
          TextButton(onClick = { confirmClear = true }) {
            Icon(Icons.Rounded.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Xóa hàng đợi")
          }
        }
      }

      if (confirmClear) {
        AlertDialog(
          onDismissRequest = { confirmClear = false },
          title = { Text("Xóa hàng đợi?") },
          text = { Text("Tất cả bài trong hàng đợi sẽ bị xóa, chỉ giữ lại bài đang phát.") },
          confirmButton = {
            TextButton(onClick = {
              confirmClear = false
              onClearQueue()
            }) { Text("Xóa") }
          },
          dismissButton = {
            TextButton(onClick = { confirmClear = false }) { Text("Hủy") }
          }
        )
      }

      HorizontalDivider()

      if (state.queue.isEmpty()) {
        Text(
          text = "Hàng đợi đang trống. Hãy chọn một bài hát để bắt đầu phát.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(20.dp)
        )
      } else {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
          itemsIndexed(
            items = state.queue,
            key = { index, item -> "${item.trackId}_$index" }
          ) { index, item ->
            val isCurrent = index == state.currentIndex
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelectIndex(index) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              if (isCurrent) {
                Icon(
                  imageVector = Icons.Rounded.GraphicEq,
                  contentDescription = "Đang phát",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(22.dp)
                )
              } else {
                Text(
                  text = "${index + 1}",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.width(22.dp)
                )
              }

              Spacer(modifier = Modifier.width(12.dp))

              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.title,
                  style = MaterialTheme.typography.bodyLarge,
                  fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                  color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = item.artist,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }

              IconButton(
                onClick = { onMoveItem(index, index - 1) },
                enabled = index > 0
              ) {
                Icon(
                  imageVector = Icons.Rounded.ArrowUpward,
                  contentDescription = "Đưa lên",
                  modifier = Modifier.size(18.dp)
                )
              }

              IconButton(
                onClick = { onMoveItem(index, index + 1) },
                enabled = index < state.queue.lastIndex
              ) {
                Icon(
                  imageVector = Icons.Rounded.ArrowDownward,
                  contentDescription = "Đưa xuống",
                  modifier = Modifier.size(18.dp)
                )
              }

              IconButton(onClick = { onRemoveItem(index) }) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "Xóa khỏi hàng đợi",
                  modifier = Modifier.size(18.dp)
                )
              }
            }
          }
        }
        Spacer(modifier = Modifier.height(12.dp))
      }
    }
  }
}
