package com.cloudpulse.music.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.audio.AudioSignalPath
import com.cloudpulse.music.audio.SignalPathStageKind

/** Compact tappable chip summarising the live signal path (e.g. `FLAC 44.1 kHz · Bypass → USB DAC`). */
@Composable
fun SignalPathBadge(
  signalPath: AudioSignalPath,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = if (signalPath.isBitTransparent) {
      MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f)
    } else {
      MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
    },
    modifier = modifier
      .widthIn(max = 320.dp)
      .clickable(onClick = onClick)
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
      Icon(
        imageVector = Icons.Rounded.GraphicEq,
        contentDescription = null,
        modifier = Modifier.size(14.dp),
        tint = if (signalPath.isBitTransparent) {
          MaterialTheme.colorScheme.onTertiaryContainer
        } else {
          MaterialTheme.colorScheme.onSecondaryContainer
        }
      )
      Spacer(Modifier.width(4.dp))
      Text(
        text = signalPath.badgeLabel,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = if (signalPath.isBitTransparent) {
          MaterialTheme.colorScheme.onTertiaryContainer
        } else {
          MaterialTheme.colorScheme.onSecondaryContainer
        }
      )
    }
  }
}

@Composable
fun SignalPathDialog(
  signalPath: AudioSignalPath,
  onDismiss: () -> Unit,
  onOpenEqualizer: (() -> Unit)? = null
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
    title = { Text("Đường truyền âm thanh") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        signalPath.stages.forEachIndexed { index, stage ->
          Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
            Icon(
              imageVector = stageIcon(stage.kind),
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stage.kind.title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Text(
                text = stage.summary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
              )
              stage.details.forEach { detail ->
                Text(
                  text = "• $detail",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }
          if (index < signalPath.stages.lastIndex) {
            Icon(
              imageVector = Icons.Rounded.ArrowDownward,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.outline,
              modifier = Modifier
                .padding(start = 2.dp)
                .size(16.dp)
            )
          }
        }
        Spacer(Modifier.width(4.dp))
        Text(
          text = if (signalPath.isBitTransparent) {
            "✓ Không có tầng DSP thay đổi mẫu âm thanh — tín hiệu đi nguyên bản."
          } else {
            "DSP 64-bit đang xử lý tín hiệu (độ chính xác Double, chống clipping)."
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary
        )
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Đóng") }
    },
    dismissButton = onOpenEqualizer?.let { open ->
      {
        TextButton(onClick = {
          onDismiss()
          open()
        }) { Text("Mở bộ tinh chỉnh") }
      }
    }
  )
}

private fun stageIcon(kind: SignalPathStageKind): ImageVector = when (kind) {
  SignalPathStageKind.SOURCE -> Icons.Rounded.MusicNote
  SignalPathStageKind.DECODER -> Icons.Rounded.Memory
  SignalPathStageKind.DSP -> Icons.Rounded.Tune
  SignalPathStageKind.OUTPUT -> Icons.Rounded.Speaker
}
