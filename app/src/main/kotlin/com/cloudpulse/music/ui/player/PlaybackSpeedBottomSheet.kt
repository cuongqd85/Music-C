package com.cloudpulse.music.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.playback.PlaybackSpeedHelper
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaybackSpeedBottomSheet(
  currentSpeed: Float,
  onSelectSpeed: (Float) -> Unit,
  onDismiss: () -> Unit
) {
  val snappedSpeed = PlaybackSpeedHelper.snapToStep(currentSpeed)

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp)
        .padding(bottom = 28.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Text(
        text = "Tốc độ phát",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
      )

      Spacer(modifier = Modifier.height(6.dp))

      Text(
        text = String.format(Locale.US, "%.2fx", snappedSpeed),
        style = MaterialTheme.typography.displaySmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary
      )

      Spacer(modifier = Modifier.height(14.dp))

      // Fine-tune -0.05x / Slider / +0.05x
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        FilledTonalIconButton(
          onClick = { onSelectSpeed(PlaybackSpeedHelper.stepBy(snappedSpeed, -1)) },
          enabled = snappedSpeed > PlaybackSpeedHelper.MIN_SPEED + 0.001f
        ) {
          Icon(Icons.Rounded.Remove, contentDescription = "Giảm 0.05x")
        }

        Slider(
          value = snappedSpeed,
          onValueChange = { raw -> onSelectSpeed(PlaybackSpeedHelper.snapToStep(raw)) },
          valueRange = PlaybackSpeedHelper.MIN_SPEED..PlaybackSpeedHelper.MAX_SPEED,
          steps = 29, // (2.00 - 0.50) / 0.05 = 30 intervals -> 29 intermediate stops
          modifier = Modifier.weight(1f)
        )

        FilledTonalIconButton(
          onClick = { onSelectSpeed(PlaybackSpeedHelper.stepBy(snappedSpeed, +1)) },
          enabled = snappedSpeed < PlaybackSpeedHelper.MAX_SPEED - 0.001f
        ) {
          Icon(Icons.Rounded.Add, contentDescription = "Tăng 0.05x")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(
          text = "0.50x (-0.05x)",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
          text = "2.00x (+0.05x)",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }

      Spacer(modifier = Modifier.height(16.dp))

      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        PlaybackSpeedHelper.PRESETS.forEach { preset ->
          val selected = abs(snappedSpeed - preset) < 0.005f
          FilterChip(
            selected = selected,
            onClick = { onSelectSpeed(preset) },
            label = { Text(PlaybackSpeedHelper.formatSpeed(preset)) }
          )
        }
      }

      Spacer(modifier = Modifier.height(18.dp))

      OutlinedButton(
        onClick = { onSelectSpeed(PlaybackSpeedHelper.DEFAULT_SPEED) },
        enabled = abs(snappedSpeed - PlaybackSpeedHelper.DEFAULT_SPEED) > 0.005f,
        modifier = Modifier.fillMaxWidth()
      ) {
        Icon(Icons.Rounded.RestartAlt, contentDescription = null)
        Spacer(modifier = Modifier.padding(horizontal = 4.dp))
        Text("Đặt lại 1.0x")
      }
    }
  }
}
