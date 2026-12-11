package com.cloudpulse.music.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.sync.TvRemoteCommandType

/**
 * Compact Phone-side TV Cast & Remote Control dialog displayed after pushing the current song to Android TV.
 */
@Composable
fun TvRemoteControlDialog(
  castedTrackTitle: String,
  isBusy: Boolean,
  statusMessage: String?,
  onPushCurrentAgain: () -> Unit,
  onSendRemoteCommand: (TvRemoteCommandType, Long) -> Unit,
  onGrantDriveToTv: (() -> Unit)? = null,
  onDismiss: () -> Unit
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.CastConnected,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(30.dp)
      )
    },
    title = {
      Text(
        text = "Đang điều khiển Android TV",
        fontWeight = FontWeight.Bold
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Text(
          text = castedTrackTitle,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis
        )

        if (!statusMessage.isNullOrBlank()) {
          Text(
            text = statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = if (statusMessage.startsWith("⚠")) {
              MaterialTheme.colorScheme.error
            } else {
              MaterialTheme.colorScheme.primary
            }
          )
        }

        // Main TV Transport Row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically
        ) {
          FilledTonalIconButton(
            onClick = { onSendRemoteCommand(TvRemoteCommandType.PREVIOUS, 0L) },
            enabled = !isBusy,
            modifier = Modifier.size(48.dp)
          ) {
            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Bài trước trên TV")
          }

          Button(
            onClick = { onSendRemoteCommand(TvRemoteCommandType.PLAY_PAUSE, 0L) },
            enabled = !isBusy
          ) {
            if (isBusy) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
              )
            } else {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null)
              Spacer(Modifier.width(4.dp))
              Text("Phát / Dừng")
            }
          }

          FilledTonalIconButton(
            onClick = { onSendRemoteCommand(TvRemoteCommandType.NEXT, 0L) },
            enabled = !isBusy,
            modifier = Modifier.size(48.dp)
          ) {
            Icon(Icons.Rounded.SkipNext, contentDescription = "Bài tiếp trên TV")
          }
        }

        // Seek -10s / +10s Row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          OutlinedButton(
            onClick = { onSendRemoteCommand(TvRemoteCommandType.SEEK_BY, -10_000L) },
            enabled = !isBusy,
            modifier = Modifier.weight(1f)
          ) {
            Icon(Icons.Rounded.Replay10, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Lùi 10s")
          }
          OutlinedButton(
            onClick = { onSendRemoteCommand(TvRemoteCommandType.SEEK_BY, 10_000L) },
            enabled = !isBusy,
            modifier = Modifier.weight(1f)
          ) {
            Icon(Icons.Rounded.Forward10, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Tới 10s")
          }
        }

        FilledTonalButton(
          onClick = onPushCurrentAgain,
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Đẩy lại bài đang chọn lên TV")
        }

        if (onGrantDriveToTv != null) {
          OutlinedButton(
            onClick = onGrantDriveToTv,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth()
          ) {
            Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Cấp / Gia hạn Google Drive cho TV")
          }
        }

        Text(
          text = "Mở ứng dụng Music-C trên Android TV (cùng tài khoản đồng bộ) để TV tự nhận bài và phát trong 1–2 giây.",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Đóng") }
    }
  )
}
