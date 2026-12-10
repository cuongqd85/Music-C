package com.cloudpulse.music.ui.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.cloud.FshareVipCredentials
import com.cloudpulse.music.cloud.MultiHostCloudProvider
import kotlinx.coroutines.launch

@Composable
fun FshareVipConfigDialog(
  existing: FshareVipCredentials?,
  onTestLogin: suspend (FshareVipCredentials) -> Result<String>,
  onSave: (FshareVipCredentials) -> Unit,
  onClear: () -> Unit,
  onDismiss: () -> Unit
) {
  val scope = rememberCoroutineScope()
  var email by remember(existing) { mutableStateOf(existing?.email.orEmpty()) }
  var password by remember(existing) { mutableStateOf(existing?.password.orEmpty()) }
  var appKey by remember(existing) {
    mutableStateOf(existing?.appKey ?: MultiHostCloudProvider.DEFAULT_FSHARE_APP_KEY)
  }
  var showAdvanced by remember { mutableStateOf(false) }
  var isTesting by remember { mutableStateOf(false) }
  var statusMessage by remember { mutableStateOf<String?>(null) }
  var isError by remember { mutableStateOf(false) }

  fun buildCreds(): FshareVipCredentials = FshareVipCredentials(
    email = email.trim(),
    password = password,
    appKey = appKey.trim().ifBlank { MultiHostCloudProvider.DEFAULT_FSHARE_APP_KEY }
  )

  AlertDialog(
    onDismissRequest = { if (!isTesting) onDismiss() },
    title = { Text("Tài khoản Fshare VIP") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = "Dùng API chính thức của Fshare để phát nhạc tốc độ cao từ file và thư mục fshare.vn. Mật khẩu được mã hóa AES-256-GCM trên thiết bị, không bao giờ đồng bộ lên máy chủ.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
          value = email,
          onValueChange = { email = it },
          label = { Text("Email tài khoản Fshare VIP") },
          singleLine = true,
          enabled = !isTesting,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text("Mật khẩu Fshare") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          enabled = !isTesting,
          modifier = Modifier.fillMaxWidth()
        )
        TextButton(
          onClick = { showAdvanced = !showAdvanced },
          enabled = !isTesting
        ) {
          Text(if (showAdvanced) "Ẩn tùy chọn nâng cao (App Key)" else "Tùy chọn nâng cao (App Key Fshare)")
        }
        if (showAdvanced) {
          OutlinedTextField(
            value = appKey,
            onValueChange = { appKey = it },
            label = { Text("Fshare App Key (mặc định có sẵn)") },
            singleLine = true,
            enabled = !isTesting,
            modifier = Modifier.fillMaxWidth()
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          OutlinedButton(
            onClick = {
              scope.launch {
                isTesting = true
                statusMessage = null
                isError = false
                onTestLogin(buildCreds())
                  .onSuccess { msg ->
                    statusMessage = "✓ $msg"
                    isError = false
                  }
                  .onFailure { err ->
                    statusMessage = err.localizedMessage ?: "Đăng nhập Fshare thất bại"
                    isError = true
                  }
                isTesting = false
              }
            },
            enabled = email.isNotBlank() && password.isNotBlank() && !isTesting,
            modifier = Modifier.weight(1f)
          ) {
            if (isTesting) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(Modifier.width(6.dp))
              Text("Đang kiểm tra...")
            } else {
              Text("Kiểm tra đăng nhập")
            }
          }
          if (existing != null) {
            TextButton(
              onClick = {
                onClear()
                onDismiss()
              },
              enabled = !isTesting
            ) {
              Text("Đăng xuất", color = MaterialTheme.colorScheme.error)
            }
          }
        }
        statusMessage?.let { msg ->
          Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(buildCreds())
          onDismiss()
        },
        enabled = email.isNotBlank() && password.isNotBlank() && !isTesting
      ) {
        Text("Lưu tài khoản")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !isTesting) {
        Text("Đóng")
      }
    }
  )
}
