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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.playback.SleepTimerLogic
import com.cloudpulse.music.playback.SleepTimerMode
import com.cloudpulse.music.playback.SleepTimerState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerBottomSheet(
  state: SleepTimerState,
  onStartMinutes: (Int) -> Unit,
  onStartEndOfTrack: () -> Unit,
  onCancelTimer: () -> Unit,
  onDismiss: () -> Unit
) {
  var customMinutesInput by rememberSaveable { mutableStateOf("") }
  val parsedCustomMinutes = customMinutesInput.trim().toIntOrNull()

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.Bedtime,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = "Hẹn giờ tắt nhạc",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold
        )
      }

      if (state.isActive) {
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
          )
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = when {
                  state.isFadingOut -> "Đang giảm âm lượng êm ái..."
                  state.mode == SleepTimerMode.END_OF_TRACK -> "Tắt khi hết bài hiện tại"
                  else -> "Tự động tắt sau ${SleepTimerLogic.formatCountdown(state.remainingMs)}"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
              )
              Text(
                text = "Sẽ fade-out 3 giây trước khi tạm dừng",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
              )
            }
            OutlinedButton(onClick = {
              onCancelTimer()
              onDismiss()
            }) {
              Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Hủy")
            }
          }
        }
      }

      Text(
        text = "Chọn nhanh",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )

      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        SleepTimerLogic.PRESET_MINUTES.forEach { minutes ->
          FilterChip(
            selected = false,
            onClick = {
              onStartMinutes(minutes)
              onDismiss()
            },
            label = { Text("$minutes phút") }
          )
        }
      }

      FilledTonalButton(
        onClick = {
          onStartEndOfTrack()
          onDismiss()
        },
        modifier = Modifier.fillMaxWidth()
      ) {
        Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Hết bài hiện tại")
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedTextField(
          value = customMinutesInput,
          onValueChange = { input ->
            customMinutesInput = input.filter(Char::isDigit).take(3)
          },
          label = { Text("Số phút tùy chỉnh (1-720)") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.weight(1f)
        )
        Button(
          onClick = {
            parsedCustomMinutes?.takeIf { it in 1..720 }?.let { mins ->
              onStartMinutes(mins)
              onDismiss()
            }
          },
          enabled = parsedCustomMinutes != null && parsedCustomMinutes in 1..720
        ) {
          Text("Đặt")
        }
      }

      if (state.isActive) {
        OutlinedButton(
          onClick = {
            onCancelTimer()
            onDismiss()
          },
          modifier = Modifier.fillMaxWidth()
        ) {
          Text("Hủy hẹn giờ")
        }
      }

      Text(
        text = "Khi hết giờ, âm lượng sẽ giảm dần êm ái trong 3 giây, tạm dừng phát và tự khôi phục mức âm lượng ban đầu.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      Spacer(modifier = Modifier.height(4.dp))
    }
  }
}
