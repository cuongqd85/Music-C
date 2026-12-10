package com.cloudpulse.music.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.domain.lyrics.AudioFingerprintService
import com.cloudpulse.music.domain.lyrics.FingerprintConfig

@Composable
fun FingerprintConfigDialog(
  fingerprintService: AudioFingerprintService,
  onConfigChanged: () -> Unit,
  onShowMessage: (String) -> Unit,
  onDismiss: () -> Unit
) {
  val initial = remember { fingerprintService.getConfig() }
  var auddToken by rememberSaveable { mutableStateOf(initial.auddApiToken) }
  var acrHost by rememberSaveable { mutableStateOf(initial.acrHost) }
  var acrKey by rememberSaveable { mutableStateOf(initial.acrAccessKey) }
  var acrSecret by rememberSaveable { mutableStateOf(initial.acrAccessSecret) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.GraphicEq,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        Text("Nhận diện sóng âm (Shazam-style)")
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 460.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = "Nhận diện bài hát cực nhanh (1–2 giây, chính xác ~99%, tốn 0 token AI) bằng dấu vân tay sóng âm — rất chuẩn với nhạc Việt cũ, nhạc Hoa, nhạc live. Khi đã nạp, app tự ưu tiên chạy trước Gemini AI.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
          text = "1. AudD API (Đơn giản nhất — lấy tại dashboard.audd.io)",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
          value = auddToken,
          onValueChange = { auddToken = it },
          label = { Text("AudD API Token") },
          placeholder = { Text("Dán api_token (hoặc gõ \"test\" để thử)") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          modifier = Modifier.fillMaxWidth()
        )

        HorizontalDivider()

        Text(
          text = "2. ACRCloud API (Gói free tốt — console.acrcloud.com)",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
          value = acrHost,
          onValueChange = { acrHost = it },
          label = { Text("ACRCloud Host") },
          placeholder = { Text("identify-ap-southeast-1.acrcloud.com") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = acrKey,
          onValueChange = { acrKey = it },
          label = { Text("Access Key") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = acrSecret,
          onValueChange = { acrSecret = it },
          label = { Text("Access Secret") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          modifier = Modifier.fillMaxWidth()
        )

        if (initial.isConfigured) {
          OutlinedButton(
            onClick = {
              fingerprintService.clearConfig()
              auddToken = ""
              acrHost = ""
              acrKey = ""
              acrSecret = ""
              onConfigChanged()
              onShowMessage("Đã xóa cấu hình nhận diện sóng âm")
            },
            modifier = Modifier.fillMaxWidth()
          ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Xóa cấu hình Fingerprint")
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          fingerprintService.saveConfig(
            FingerprintConfig(
              auddApiToken = auddToken,
              acrHost = acrHost,
              acrAccessKey = acrKey,
              acrAccessSecret = acrSecret
            )
          )
          onConfigChanged()
          onShowMessage("Đã lưu mã hóa cấu hình nhận diện sóng âm (AES-256)")
          onDismiss()
        }
      ) {
        Text("Lưu cấu hình")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Đóng") }
    }
  )
}
