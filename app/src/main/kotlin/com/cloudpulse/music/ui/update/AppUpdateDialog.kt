package com.cloudpulse.music.ui.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.update.AppReleaseInfo
import com.cloudpulse.music.update.AppUpdateState
import com.cloudpulse.music.update.UpdateVerificationHelper
import java.io.File

@Composable
fun AppUpdateDialog(
  state: AppUpdateState,
  onStartDownload: (AppReleaseInfo) -> Unit,
  onInstallApk: (AppReleaseInfo, File) -> Unit,
  onOpenInstallPermission: () -> Unit,
  onDismiss: () -> Unit
) {
  when (state) {
    is AppUpdateState.UpdateAvailable -> {
      val release = state.release
      AlertDialog(
        onDismissRequest = { if (!release.isMandatory) onDismiss() },
        title = {
          Text(
            text = "Có bản cập nhật mới v${release.versionName}",
            fontWeight = FontWeight.Bold
          )
        },
        text = {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 195.dp)
              .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Text(
              text = "Phiên bản: ${release.versionName} (Build ${release.versionCode})" +
                if (release.isMandatory) " • Bắt buộc" else "",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary
            )
            Text(
              text = "Thay đổi mới (Changelog):",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold
            )
            Text(
              text = release.changelog.ifBlank { "Cải thiện độ ổn định và hiệu năng." },
              style = MaterialTheme.typography.bodyMedium
            )
            Text(
              text = "Cài đè giữ nguyên 100% thư viện, playlist và cài đặt của bạn.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        },
        confirmButton = {
          DpadPrimaryDialogButton(
            text = "Tải & Cài đặt ngay",
            autoFocus = true,
            onClick = { onStartDownload(release) }
          )
        },
        dismissButton = {
          if (!release.isMandatory) {
            DpadSecondaryDialogButton(text = "Để sau", onClick = onDismiss)
          }
        }
      )
    }

    is AppUpdateState.Downloading -> {
      val release = state.release
      val progressText = UpdateVerificationHelper.formatDownloadProgress(
        progressPercent = state.progressPercent,
        downloadedBytes = state.downloadedBytes,
        totalBytes = state.totalBytes
      )

      AlertDialog(
        onDismissRequest = { /* Keep open while downloading */ },
        title = { Text("Đang tải v${release.versionName}") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.totalBytes > 0L) {
              LinearProgressIndicator(
                progress = { state.progressPercent / 100f },
                modifier = Modifier.fillMaxWidth()
              )
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(
              text = progressText,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Medium
            )
            Text(
              text = "Sau khi tải xong, ứng dụng sẽ kiểm tra mã toàn vẹn SHA-256 trước khi cài đặt.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        },
        confirmButton = {}
      )
    }

    is AppUpdateState.ReadyToInstall -> {
      AlertDialog(
        onDismissRequest = { if (!state.release.isMandatory) onDismiss() },
        title = { Text("Sẵn sàng cài đặt v${state.release.versionName}") },
        text = {
          Text("Gói cập nhật APK đã tải xong và vượt qua kiểm tra toàn vẹn SHA-256. Bấm nút bên dưới để tiến hành cài đặt.")
        },
        confirmButton = {
          DpadPrimaryDialogButton(
            text = "Cài đặt ngay",
            autoFocus = true,
            onClick = { onInstallApk(state.release, state.apkFile) }
          )
        },
        dismissButton = {
          if (!state.release.isMandatory) {
            TextButton(onClick = onDismiss) { Text("Đóng") }
          }
        }
      )
    }

    is AppUpdateState.InstallPermissionRequired -> {
      AlertDialog(
        onDismissRequest = { if (!state.release.isMandatory) onDismiss() },
        title = { Text("Cần cấp quyền cài đặt APK") },
        text = {
          Text(
            "Android yêu cầu bạn bật quyền \"Cài đặt ứng dụng không xác định\" cho Music-C để tự cập nhật. " +
              "Hãy bấm Mở Cài đặt, gạt bật công tắc, rồi quay lại bấm Cài đặt ngay."
          )
        },
        confirmButton = {
          DpadPrimaryDialogButton(
            text = "Mở Cài đặt",
            autoFocus = true,
            onClick = onOpenInstallPermission
          )
        },
        dismissButton = {
          TextButton(onClick = { onInstallApk(state.release, state.apkFile) }) {
            Text("Đã bật → Cài đặt")
          }
        }
      )
    }

    is AppUpdateState.Error -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lỗi cập nhật") },
        text = { Text(state.message) },
        confirmButton = {
          val retryRelease = state.release
          if (retryRelease != null) {
            DpadPrimaryDialogButton(
              text = "Thử lại",
              autoFocus = true,
              onClick = { onStartDownload(retryRelease) }
            )
          } else {
            DpadPrimaryDialogButton(
              text = "Đóng",
              autoFocus = true,
              onClick = onDismiss
            )
          }
        },
        dismissButton = {
          if (state.release != null) {
            TextButton(onClick = onDismiss) { Text("Đóng") }
          }
        }
      )
    }

    AppUpdateState.Idle,
    AppUpdateState.Checking,
    is AppUpdateState.UpToDate -> Unit
  }
}

@Composable
private fun DpadPrimaryDialogButton(
  text: String,
  autoFocus: Boolean,
  onClick: () -> Unit
) {
  val focusRequester = remember { FocusRequester() }
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()

  if (autoFocus) {
    LaunchedEffect(Unit) {
      runCatching { focusRequester.requestFocus() }
    }
  }

  Button(
    onClick = onClick,
    interactionSource = interactionSource,
    border = if (isFocused) BorderStroke(2.5.dp, Color.White) else null,
    modifier = Modifier.focusRequester(focusRequester)
  ) {
    Text(text)
  }
}

@Composable
private fun DpadSecondaryDialogButton(
  text: String,
  onClick: () -> Unit
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  TextButton(
    onClick = onClick,
    interactionSource = interactionSource,
    border = if (isFocused) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
  ) {
    Text(text, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium)
  }
}
